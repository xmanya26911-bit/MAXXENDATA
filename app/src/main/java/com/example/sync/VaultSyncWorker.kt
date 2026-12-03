package com.example.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.MaxxendataApp
import com.example.R

class VaultSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as MaxxendataApp
        val repo = app.container.vaultRepository
        val forceFallback = inputData.getBoolean(KEY_FORCE_CLOUD_FALLBACK, false)

        ensureChannel()
        runCatching {
            setForeground(createForegroundInfo("Checking PC D:\\ & Cloud targets...", 0, 0))
        }

        val syncResult = repo.runHybridSync(forceCloudFallback = forceFallback) { msg, done, total ->
            runCatching {
                setForegroundAsync(createForegroundInfo(msg, done, total))
            }
        }

        return if (syncResult.isSuccess) Result.success() else Result.retry()
    }

    private fun createForegroundInfo(message: String, done: Int, total: Int): ForegroundInfo {
        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("MAXXENDATA Hybrid Vault Sync")
            .setContentText(message)
            .setOngoing(true)
            .setOnlyAlertOnce(true)

        if (total > 0) {
            builder.setProgress(total, done, false)
        } else {
            builder.setProgress(0, 0, true)
        }

        val notification = builder.build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Vault Hybrid Backup",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Encrypted chunked backup to Windows PC and Hugging Face Bucket"
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val KEY_FORCE_CLOUD_FALLBACK = "force_cloud_fallback"
        private const val CHANNEL_ID = "maxxendata_sync_channel"
        private const val NOTIFICATION_ID = 48001
    }
}
