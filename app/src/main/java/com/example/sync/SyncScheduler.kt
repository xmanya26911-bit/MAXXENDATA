package com.example.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.storage.EncryptedVaultPreferences
import java.util.concurrent.TimeUnit

class SyncScheduler(
    private val context: Context,
    private val prefs: EncryptedVaultPreferences
) {
    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    fun reschedulePeriodicSync() {
        if (!prefs.autoSyncEnabled) {
            workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
            return
        }
        val constraints = buildConstraints()
        val request = PeriodicWorkRequestBuilder<VaultSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun triggerImmediateSync(forceCloudFallback: Boolean = false) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<VaultSyncWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(VaultSyncWorker.KEY_FORCE_CLOUD_FALLBACK to forceCloudFallback))
            .build()
        workManager.enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun buildConstraints(): Constraints {
        return Constraints.Builder()
            .setRequiredNetworkType(
                if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            )
            .setRequiresCharging(prefs.requireCharging)
            .build()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "maxxendata_periodic_hybrid_sync"
        private const val IMMEDIATE_WORK_NAME = "maxxendata_immediate_hybrid_sync"
    }
}
