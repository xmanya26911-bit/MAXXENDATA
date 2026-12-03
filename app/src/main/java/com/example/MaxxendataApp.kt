package com.example

import android.app.Application
import com.example.crypto.BiometricKeystoreManager
import com.example.data.db.VaultDatabase
import com.example.data.repository.MediaImporter
import com.example.data.repository.VaultRepository
import com.example.data.repository.VaultSessionManager
import com.example.storage.EncryptedVaultPreferences
import com.example.storage.VaultStorageManager
import com.example.sync.SyncScheduler

class AppContainer(application: Application) {
    val prefs = EncryptedVaultPreferences(application)
    val storageManager = VaultStorageManager(application, prefs)
    val database = VaultDatabase.getInstance(application, storageManager)
    val sessionManager = VaultSessionManager()
    val biometricManager = BiometricKeystoreManager(application)
    val mediaImporter = MediaImporter(
        context = application,
        vaultDao = database.vaultDao(),
        storageManager = storageManager,
        prefs = prefs,
        sessionManager = sessionManager
    )
    val vaultRepository = VaultRepository(
        context = application,
        vaultDao = database.vaultDao(),
        storageManager = storageManager,
        prefs = prefs,
        sessionManager = sessionManager,
        biometricManager = biometricManager,
        mediaImporter = mediaImporter
    )
    val syncScheduler = SyncScheduler(application, prefs)
}

class MaxxendataApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.storageManager.ensureDirectories()
        container.storageManager.purgeStaging()
        container.syncScheduler.reschedulePeriodicSync()
    }
}
