package com.farhan.smartlandmarks.data.remote

import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.http.*
import okhttp3.ResponseBody

interface ApiService {

    @GET("api.php?action=get_landmarks")
    suspend fun getLandmarks(): List<LandmarkDto>

    @POST("api.php?action=visit_landmark")
    suspend fun visitLandmark(@Body body: VisitRequest): VisitJobResponse

    @GET("api.php?action=get_job_status")
    suspend fun getJobStatus(@Query("job_id") jobId: Int): JobStatusResponse

    @Multipart
    @POST("api.php?action=create_landmark")
    suspend fun createLandmark(
        @Part("title") title: RequestBody,
        @Part("lat") lat: RequestBody,
        @Part("lon") lon: RequestBody,
        @Part image: MultipartBody.Part?
    ): ResponseBody

    @FormUrlEncoded
    @POST("api.php?action=delete_landmark")
    suspend fun deleteLandmark(@Field("id") id: Int): ResponseBody

    @FormUrlEncoded
    @POST("api.php?action=restore_landmark")
    suspend fun restoreLandmark(@Field("id") id: Int): ResponseBody
}