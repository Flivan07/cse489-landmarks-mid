package com.farhan.smartlandmarks.data.remote

import com.google.gson.annotations.SerializedName

data class LandmarkDto(
    val id: Int,
    val title: String,
    val lat: Double,
    val lon: Double,
    val image: String?,
    @SerializedName("is_active") val isActive: Int = 1,
    @SerializedName("visit_count") val visitCount: Int = 0,
    @SerializedName("avg_distance") val avgDistance: Double = 0.0,
    val score: Double = 0.0
)

data class VisitRequest(
    @SerializedName("landmark_id") val landmarkId: Int,
    @SerializedName("user_lat") val userLat: Double,
    @SerializedName("user_lon") val userLon: Double
)

data class VisitJobResponse(
    @SerializedName("job_id") val jobId: Int,
    val status: String
)

data class JobStatusResponse(
    @SerializedName("job_id") val jobId: Int,
    val status: String,
    val distance: Double? = null,
    val error: String? = null
)

data class CreateResponse(val id: String)

data class StatusResponse(val status: String)