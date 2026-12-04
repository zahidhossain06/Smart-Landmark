package com.cse489.landmarks.data

import com.cse489.landmarks.BuildConfig
import com.google.gson.JsonArray
import com.google.gson.annotations.SerializedName
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

// ---------- JSON shapes (DTOs). Every field is nullable/defaulted so a changed
// ---------- server response can never crash Gson parsing ("must not crash if data changes").

data class LandmarkDto(
    val id: Int = 0,
    val title: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val image: String? = null,
    @SerializedName("visit_count") val visitCount: Int? = null,
    @SerializedName("avg_distance") val avgDistance: Double? = null,
    val score: Double? = null
)

data class VisitRequest(
    @SerializedName("landmark_id") val landmarkId: Int,
    @SerializedName("user_lat") val userLat: Double,
    @SerializedName("user_lon") val userLon: Double
)

data class VisitResponse(
    @SerializedName("job_id") val jobId: Int? = null,
    val status: String? = null
)

data class JobStatusResponse(
    @SerializedName("job_id") val jobId: Int? = null,
    val status: String? = null,
    val distance: Double? = null,
    val error: String? = null
)

data class CreateResponse(val id: String? = null)

/**
 * The server is ONE script (api.php) routed by the "action" query parameter,
 * so every method posts to "api.php" and only the action changes.
 * Returning Response<T> (instead of T) lets us look at the HTTP status code (403/404/...).
 */
interface ApiService {
    @GET("api.php")
    suspend fun getLandmarks(
        @Query("action") action: String = "get_landmarks",
        @Query("key") key: String = BuildConfig.API_KEY
    ): Response<JsonArray> // raw array: each row is parsed separately so ONE broken row cannot break the whole list

    @POST("api.php")
    suspend fun visitLandmark(
        @Body body: VisitRequest,
        @Query("action") action: String = "visit_landmark",
        @Query("key") key: String = BuildConfig.API_KEY
    ): Response<VisitResponse>

    @GET("api.php")
    suspend fun getJobStatus(
        @Query("job_id") jobId: Int,
        @Query("action") action: String = "get_job_status",
        @Query("key") key: String = BuildConfig.API_KEY
    ): Response<JobStatusResponse>

    // multipart/form-data, NOT raw JSON, because PHP only fills $_FILES for multipart.
    // The body is built by hand in Repository.buildForm (curl's exact layout) and passed through as-is.
    @POST("api.php")
    suspend fun createLandmark(
        @Body body: okhttp3.RequestBody,
        @Query("action") action: String = "create_landmark",
        @Query("key") key: String = BuildConfig.API_KEY
    ): Response<CreateResponse>

    @FormUrlEncoded
    @POST("api.php")
    suspend fun deleteLandmark(
        @Field("id") id: Int,
        @Query("action") action: String = "delete_landmark",
        @Query("key") key: String = BuildConfig.API_KEY
    ): Response<Map<String, String>>

    @FormUrlEncoded
    @POST("api.php")
    suspend fun restoreLandmark(
        @Field("id") id: Int,
        @Query("action") action: String = "restore_landmark",
        @Query("key") key: String = BuildConfig.API_KEY
    ): Response<Map<String, String>>
}

object Network {
    val BASE_URL: String = BuildConfig.BASE_URL

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    val api: ApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(ApiService::class.java)
    }

    /** The server returns image paths like "uploads/123.jpg" relative to BASE_URL. */
    fun imageUrl(path: String?): String? =
        if (path.isNullOrBlank()) null
        else if (path.startsWith("http")) path
        else BASE_URL + path.trimStart('/')
}
