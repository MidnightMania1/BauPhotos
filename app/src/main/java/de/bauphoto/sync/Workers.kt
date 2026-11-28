package de.bauphoto.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import de.bauphoto.container
import java.util.concurrent.TimeUnit

class SiteSyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = try {
        applicationContext.container.siteRepo.sync()
        Result.success()
    } catch (_: Exception) {
        Result.retry()
    }
}

class UploadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val allowVideos = inputData.getBoolean(KEY_ALLOW_VIDEOS, true)
        val done = applicationContext.container.uploader.runOnce(allowVideos)
        return if (done) Result.success() else Result.retry()
    }

    companion object { const val KEY_ALLOW_VIDEOS = "allowVideos" }
}

object Work {
    private const val UPLOAD = "upload"
    private const val UPLOAD_VIDEOS = "upload-videos"
    private const val SYNC = "sync"

    private fun constraints(type: NetworkType) = Constraints.Builder().setRequiredNetworkType(type).build()

    private fun upload(ctx: Context, name: String, network: NetworkType, allowVideos: Boolean) {
        val req = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(constraints(network))
            .setInputData(workDataOf(UploadWorker.KEY_ALLOW_VIDEOS to allowVideos))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // APPEND_OR_REPLACE: a capture during a running upload still gets its own follow-up run.
        WorkManager.getInstance(ctx).enqueueUniqueWork(name, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    /** Photos on any network; videos on any network or only on Wi-Fi (unmetered). */
    fun enqueueUpload(ctx: Context, wifiOnlyVideos: Boolean) {
        if (wifiOnlyVideos) {
            upload(ctx, UPLOAD, NetworkType.CONNECTED, allowVideos = false)
            upload(ctx, UPLOAD_VIDEOS, NetworkType.UNMETERED, allowVideos = true)
        } else {
            upload(ctx, UPLOAD, NetworkType.CONNECTED, allowVideos = true)
        }
    }

    fun enqueueSync(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<SiteSyncWorker>().setConstraints(constraints(NetworkType.CONNECTED)).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(SYNC, ExistingWorkPolicy.REPLACE, req)
    }
}
