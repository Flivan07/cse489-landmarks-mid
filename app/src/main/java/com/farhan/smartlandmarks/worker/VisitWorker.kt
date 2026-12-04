package com.farhan.smartlandmarks.worker

import android.content.Context
import androidx.work.*
import com.farhan.smartlandmarks.data.local.AppDatabase
import com.farhan.smartlandmarks.data.remote.RetrofitClient
import com.farhan.smartlandmarks.data.remote.VisitRequest
import com.farhan.smartlandmarks.data.repository.LandmarkRepository
import kotlinx.coroutines.delay
import retrofit2.HttpException
import java.util.concurrent.TimeUnit

class VisitWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val dao = AppDatabase.get(applicationContext).visitDao()
        val api = RetrofitClient.api
        return try {
            // 1) Send every queued visit (this is the offline queue being drained)
            for (v in dao.getQueued()) {
                try {
                    val r = api.visitLandmark(VisitRequest(v.landmarkId, v.userLat, v.userLon))
                    dao.update(v.copy(jobId = r.jobId, status = "PENDING"))
                } catch (e: HttpException) {
                    if (e.code() in 400..499) {
                        dao.update(v.copy(status = "FAILED", message = "Server rejected visit (${e.code()})"))
                    } else throw e
                }
            }

            // 2) Poll job status until all pending jobs resolve (max ~30 s per run, then retry)
            var anyDone = false
            var attempts = 0
            while (attempts < 10) {
                val pending = dao.getPending()
                if (pending.isEmpty()) break
                for (v in pending) {
                    val id = v.jobId ?: continue
                    try {
                        val s = api.getJobStatus(id)
                        when (s.status) {
                            "done" -> {
                                dao.update(v.copy(status = "DONE", distance = s.distance))
                                anyDone = true
                            }
                            "failed" -> dao.update(v.copy(status = "FAILED", message = s.error ?: "Job failed"))
                        }
                    } catch (e: HttpException) {
                        if (e.code() == 404) dao.update(v.copy(status = "FAILED", message = "Job not found"))
                        else throw e
                    }
                }
                if (dao.getPending().isEmpty()) break
                attempts++
                delay(3000)
            }

            // 3) Refresh scores in the cache after visits finished
            if (anyDone) LandmarkRepository(applicationContext).refresh()

            if (dao.getPending().isNotEmpty()) Result.retry() else Result.success()
        } catch (e: Exception) {
            // network error etc. -> retry with backoff (give up after 5 attempts)
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val NAME = "visit_sync"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<VisitWorker>()
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}