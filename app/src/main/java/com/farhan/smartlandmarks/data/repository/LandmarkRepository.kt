package com.farhan.smartlandmarks.data.repository

import android.content.Context
import com.farhan.smartlandmarks.data.local.AppDatabase
import com.farhan.smartlandmarks.data.local.LandmarkEntity
import com.farhan.smartlandmarks.data.local.VisitEntity
import com.farhan.smartlandmarks.data.remote.RetrofitClient
import com.farhan.smartlandmarks.worker.VisitWorker
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

class LandmarkRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = AppDatabase.get(appContext)
    private val api = RetrofitClient.api

    val landmarks = db.landmarkDao().observeAll()
    val visits = db.visitDao().observeAll()

    suspend fun refresh(): Result<Unit> = try {
        val list = api.getLandmarks().mapNotNull {
            val lat = it.lat ?: return@mapNotNull null
            val lon = it.lon ?: return@mapNotNull null
            if ((it.isActive ?: 1) != 1) return@mapNotNull null
            LandmarkEntity(
                id = it.id,
                title = it.title?.takeIf { t -> t.isNotBlank() } ?: "Untitled",
                lat = lat,
                lon = lon,
                image = it.image,
                visitCount = it.visitCount ?: 0,
                avgDistance = it.avgDistance ?: 0.0,
                score = it.score ?: 0.0
            )
        }
        db.landmarkDao().replaceAll(list)
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    // Always goes through the queue, online or offline. The worker does the rest.
    suspend fun queueVisit(lm: LandmarkEntity, lat: Double, lon: Double) {
        db.visitDao().insert(
            VisitEntity(
                landmarkId = lm.id, landmarkTitle = lm.title,
                userLat = lat, userLon = lon,
                createdAt = System.currentTimeMillis(), status = "QUEUED"
            )
        )
        VisitWorker.enqueue(appContext)
    }

    suspend fun createLandmark(title: String, lat: Double, lon: Double, image: File?): Result<Unit> = try {
        val text = "text/plain".toMediaType()
        val part = image?.let {
            MultipartBody.Part.createFormData("image", it.name, it.asRequestBody("image/jpeg".toMediaType()))
        }
        api.createLandmark(
            title.toRequestBody(text),
            lat.toString().toRequestBody(text),
            lon.toString().toRequestBody(text),
            part
        )
        refresh()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun deleteLandmark(id: Int): Result<Unit> = try {
        api.deleteLandmark(id)
        refresh()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun restoreLandmark(id: Int): Result<Unit> = try {
        api.restoreLandmark(id)
        refresh()
        Result.success(Unit)
    } catch (e: Exception) {
        Result.failure(e)
    }
}