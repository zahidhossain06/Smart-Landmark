package com.cse489.landmarks.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.cse489.landmarks.work.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Thrown for problems we want to show the user in a dialog (bad key, server error, ...). */
class ApiException(message: String) : Exception(message)

/**
 * Single source of truth: the UI only ever reads Room. This class writes to Room
 * after talking to the network, so the same screens work online and offline.
 */
class Repository(private val context: Context, private val db: AppDatabase) {
    private val api = Network.api
    private val landmarkDao = db.landmarks()
    private val visitDao = db.visits()

    val landmarks = landmarkDao.observeActive()
    val deletedLandmarks = landmarkDao.observeDeleted()
    val visits = visitDao.observeRecent()

    /** Turns any non-2xx answer into a readable ApiException. */
    private fun <T> Response<T>.bodyOrThrow(): T {
        if (isSuccessful) return body() ?: throw ApiException("Empty response from server")
        throw ApiException(
            when (code()) {
                // the faculty server answers a bad key with JSON; an HTML 403 comes from its web server instead
                403 -> if (errorBody()?.string()?.contains("invalid_or_expired_key") == true)
                    "Invalid or expired API key. Check api.key in local.properties."
                else "The server refused the request (HTTP 403, not a key problem). Try again in a minute."
                404 -> "Not found on the server (it may have been deleted)."
                400 -> "The server rejected the request (missing fields)."
                else -> "Server error (HTTP ${code()})."
            }
        )
    }

    // ---------------- Landmarks ----------------

    /** Download the list and mirror it into Room. IOException = offline; caller keeps showing the cache. */
    suspend fun refreshLandmarks() {
        val gson = com.google.gson.Gson()
        // Parse row by row; rows with wrong types (partial/broken data posted by someone) are skipped, not fatal.
        val remote = api.getLandmarks().bodyOrThrow().mapNotNull { el ->
            runCatching { gson.fromJson(el, LandmarkDto::class.java) }.getOrNull()
        }.filter { it.id != 0 }
        val keepDeleted = landmarkDao.deletedIds().toSet()
        val rows = remote.map {
            LandmarkEntity(
                id = it.id,
                title = it.title ?: "Untitled",
                lat = it.lat ?: 0.0,
                lon = it.lon ?: 0.0,
                image = it.image,
                visitCount = it.visitCount ?: 0,
                avgDistance = it.avgDistance,
                score = it.score ?: 0.0,
                deleted = false
            )
        }
        val serverIds = rows.map { it.id }.toSet()
        db.withTransaction {
            // rows the server no longer lists and that we did not delete ourselves were removed elsewhere
            val gone = landmarkDao.allIds().filter { it !in serverIds && it !in keepDeleted }
            if (gone.isNotEmpty()) landmarkDao.deleteByIds(gone)
            landmarkDao.upsertAll(rows)
        }
    }

    suspend fun deleteLandmark(id: Int) {
        api.deleteLandmark(id).bodyOrThrow()
        landmarkDao.setDeleted(id, true)
    }

    suspend fun restoreLandmark(id: Int) {
        api.restoreLandmark(id).bodyOrThrow()
        landmarkDao.setDeleted(id, false)
        runCatching { refreshLandmarks() } // pull fresh score; offline is fine
    }

    /** Upload as multipart/form-data. The image is shrunk to JPEG so it stays under the 2 MB server limit. */
    suspend fun createLandmark(title: String, lat: Double, lon: Double, imageUri: Uri?) {
        val image = imageUri?.let {
            try {
                withContext(Dispatchers.IO) { compressImage(it) }
            } catch (e: Exception) { // an unreadable picture is NOT a network problem
                throw ApiException("Could not read the selected image: ${e.message}")
            }
        }
        api.createLandmark(buildForm(title, lat.toString(), lon.toString(), image)).bodyOrThrow()
        refreshLandmarks()
    }

    /**
     * Writes the multipart/form-data body by hand, in exactly the layout curl uses
     * (only Content-Disposition, plus Content-Type for the file).
     * OkHttp's own builder adds extra per-part headers (Content-Length, and with @Part also
     * Content-Transfer-Encoding); the faculty server's firewall answered those requests with an
     * HTML 403 and then blocked our network, while the curl layout was accepted (HTTP 200).
     */
    private fun buildForm(title: String, lat: String, lon: String, image: ByteArray?): okhttp3.RequestBody {
        val boundary = "----LandmarkForm" + System.currentTimeMillis()
        val out = ByteArrayOutputStream()
        fun field(name: String, value: String) = out.write(
            "--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray()
        )
        field("title", title)
        field("lat", lat)
        field("lon", lon)
        if (image != null) {
            out.write(
                ("--$boundary\r\nContent-Disposition: form-data; name=\"image\"; filename=\"photo.jpg\"\r\n" +
                    "Content-Type: image/jpeg\r\n\r\n").toByteArray()
            )
            out.write(image)
            out.write("\r\n".toByteArray())
        }
        out.write("--$boundary--\r\n".toByteArray())
        return out.toByteArray().toRequestBody("multipart/form-data; boundary=$boundary".toMediaType())
    }

    private fun compressImage(uri: Uri): ByteArray {
        val resolver = context.contentResolver
        // 1st pass: read only the size, to pick a down-sampling factor
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
        // 2nd pass: decode the smaller bitmap
        val bmp = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IOException("Cannot read the selected image")
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return out.toByteArray()
    }

    // ---------------- Visits (offline queue + async jobs) ----------------

    /** Save the visit locally first (works offline), then ask WorkManager to deliver it. */
    suspend fun queueVisit(landmark: LandmarkEntity, lat: Double, lon: Double) {
        visitDao.insert(
            VisitEntity(
                landmarkId = landmark.id,
                landmarkTitle = landmark.title,
                userLat = lat,
                userLon = lon,
                createdAt = System.currentTimeMillis()
            )
        )
        scheduleSync()
    }

    /** One unique chain of work; APPEND_OR_REPLACE so a second visit never cancels a running upload. */
    fun scheduleSync() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("visit-sync", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /** Step 1 of the worker: send every QUEUED visit. IOException = still offline, so retry later. */
    suspend fun sendQueuedVisits() {
        for (v in visitDao.byStatus(VisitStatus.QUEUED)) {
            val res = api.visitLandmark(VisitRequest(v.landmarkId, v.userLat, v.userLon))
            when {
                res.isSuccessful && res.body()?.jobId != null ->
                    visitDao.update(v.copy(status = VisitStatus.PENDING, jobId = res.body()!!.jobId))
                res.code() in 500..599 -> throw IOException("Server busy (${res.code()})") // retry later
                else -> visitDao.update(v.copy(status = VisitStatus.FAILED, error = errorFor(res.code())))
            }
        }
    }

    /** Step 2 of the worker: ask for each PENDING job. Returns how many are still pending. */
    suspend fun pollPendingVisits(): Int {
        var stillPending = 0
        for (v in visitDao.byStatus(VisitStatus.PENDING)) {
            val jobId = v.jobId ?: continue
            val res = api.getJobStatus(jobId)
            val body = res.body()
            when {
                res.isSuccessful && body?.status == "done" ->
                    visitDao.update(v.copy(status = VisitStatus.DONE, distance = body.distance))
                res.isSuccessful && body?.status == "pending" -> stillPending++
                res.code() in 500..599 -> throw IOException("Server busy (${res.code()})")
                res.isSuccessful -> // any other status word, e.g. "failed"
                    visitDao.update(v.copy(status = VisitStatus.FAILED, error = body?.error ?: "Server could not process the visit"))
                else -> visitDao.update(v.copy(status = VisitStatus.FAILED, error = errorFor(res.code())))
            }
        }
        return stillPending
    }

    suspend fun hasQueued() = visitDao.byStatus(VisitStatus.QUEUED).isNotEmpty()
    suspend fun hasPending() = visitDao.byStatus(VisitStatus.PENDING).isNotEmpty()

    private fun errorFor(code: Int) = when (code) {
        403 -> "Invalid or expired API key"
        404 -> "Landmark or job no longer exists"
        400 -> "Server rejected the request"
        else -> "HTTP $code"
    }
}
