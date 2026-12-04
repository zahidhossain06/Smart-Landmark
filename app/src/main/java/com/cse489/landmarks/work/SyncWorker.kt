package com.cse489.landmarks.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cse489.landmarks.App
import kotlinx.coroutines.delay
import java.io.IOException

/**
 * ONE worker for both background jobs the exam asks for:
 *  1. drain the offline visit queue (QUEUED -> server -> PENDING)
 *  2. poll get_job_status until each PENDING job is DONE
 * WorkManager survives app restarts, only runs with a network (see Constraints) and
 * re-runs with exponential back-off when we return Result.retry().
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = (applicationContext as App).repository
        return try {
            repo.sendQueuedVisits()

            // The server needs a few seconds: poll a handful of times here (suspending, so no thread is blocked)...
            var pending = repo.pollPendingVisits()
            var attempts = 0
            while (pending > 0 && attempts < 5) {
                delay(3_000)
                pending = repo.pollPendingVisits()
                attempts++
            }

            // ...and refresh scores/visit counts that the finished visits changed (best effort).
            runCatching { repo.refreshLandmarks() }

            // Still waiting on the server? Ask WorkManager to run us again later with back-off.
            if (pending > 0) Result.retry() else Result.success()
        } catch (e: IOException) {
            Result.retry() // offline or timeout: the queue stays in Room, we try again when connected
        }
    }
}
