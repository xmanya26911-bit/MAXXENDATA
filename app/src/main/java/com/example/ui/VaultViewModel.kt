package com.example.ui

import android.app.Application
import android.content.IntentSender
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.MaxxendataApp
import com.example.crypto.KdfAlgorithm
import com.example.crypto.KdfParams
import com.example.data.db.MediaItemEntity
import com.example.data.db.SyncLogEntity
import com.example.data.repository.ImportResult
import com.example.data.repository.VaultRepository
import com.example.ota.OtaCheckResult
import com.example.ota.OtaReleaseInfo
import com.example.ota.OtaUpdaterClient
import com.example.storage.StorageBreakdown
import com.example.storage.VaultSettingsSnapshot
import com.example.storage.VaultThemeConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.crypto.Cipher

enum class TimelineFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    PROTECTED("3/3 Shield"),
    PENDING("Pending")
}

data class FreeUpDialogState(
    val eligibleItems: List<MediaItemEntity> = emptyList(),
    val pendingMediaStoreIntent: IntentSender? = null,
    val pendingMediaStoreUuids: List<String> = emptyList()
)

data class OtaUiState(
    val checking: Boolean = false,
    val availableRelease: OtaReleaseInfo? = null,
    val downloading: Boolean = false,
    val downloadProgress: Int = 0,
    val dismissed: Boolean = false,
    val error: String? = null
)

class VaultViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as MaxxendataApp
    val repo: VaultRepository = app.container.vaultRepository
    private val prefs = app.container.prefs
    private val syncScheduler = app.container.syncScheduler

    val isUnlocked: StateFlow<Boolean> = app.container.sessionManager.isUnlocked
    val isSyncing: StateFlow<Boolean> = repo.isSyncing
    val syncStatusMessage: StateFlow<String> = repo.syncStatusMessage

    val allMedia: StateFlow<List<MediaItemEntity>> = repo.allMedia
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentLogs: StateFlow<List<SyncLogEntity>> = repo.recentLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _timelineFilter = MutableStateFlow(TimelineFilter.ALL)
    val timelineFilter: StateFlow<TimelineFilter> = _timelineFilter.asStateFlow()

    val filteredMedia: StateFlow<List<MediaItemEntity>> = combine(allMedia, _timelineFilter) { items, filter ->
        when (filter) {
            TimelineFilter.ALL -> items
            TimelineFilter.PHOTOS -> items.filter { !it.isVideo }
            TimelineFilter.VIDEOS -> items.filter { it.isVideo }
            TimelineFilter.PROTECTED -> items.filter {
                it.localStored && it.pcSynced && it.hfSynced
            }
            TimelineFilter.PENDING -> items.filter {
                !it.pcSynced || !it.hfSynced
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _settings = MutableStateFlow(repo.getSettingsSnapshot())
    val settings: StateFlow<VaultSettingsSnapshot> = _settings.asStateFlow()

    private val _storageBreakdown = MutableStateFlow(repo.getStorageBreakdown())
    val storageBreakdown: StateFlow<StorageBreakdown> = _storageBreakdown.asStateFlow()

    private val _freeUpEligible = MutableStateFlow<List<MediaItemEntity>>(emptyList())
    val freeUpEligible: StateFlow<List<MediaItemEntity>> = _freeUpEligible.asStateFlow()

    private val _pendingMediaStoreDelete = MutableStateFlow<Pair<IntentSender, List<String>>?>(null)
    val pendingMediaStoreDelete: StateFlow<Pair<IntentSender, List<String>>?> = _pendingMediaStoreDelete.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _lockError = MutableStateFlow<String?>(null)
    val lockError: StateFlow<String?> = _lockError.asStateFlow()

    private val _isUnlocking = MutableStateFlow(false)
    val isUnlocking: StateFlow<Boolean> = _isUnlocking.asStateFlow()

    private val otaClient = OtaUpdaterClient()
    private val _otaState = MutableStateFlow(OtaUiState())
    val otaState: StateFlow<OtaUiState> = _otaState.asStateFlow()

    private val _themeConfig = MutableStateFlow(prefs.getThemeConfig())
    val themeConfig: StateFlow<VaultThemeConfig> = _themeConfig.asStateFlow()

    init {
        viewModelScope.launch {
            allMedia.collect {
                refreshStorageAndFreeUp()
            }
        }
        if (prefs.autoCheckUpdates && prefs.otaServerUrl.isNotBlank()) {
            checkForAppUpdate(silent = true)
        }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun clearLockError() {
        _lockError.value = null
    }

    fun setTimelineFilter(filter: TimelineFilter) {
        _timelineFilter.value = filter
    }

    fun refreshSettingsAndStorage() {
        _settings.value = repo.getSettingsSnapshot()
        refreshStorageAndFreeUp()
    }

    private fun refreshStorageAndFreeUp() {
        viewModelScope.launch {
            _storageBreakdown.value = repo.getStorageBreakdown()
            _freeUpEligible.value = repo.getSafeFreeUpEligibleItems()
        }
    }

    fun unlockWithPassphrase(passphrase: String, isNewSetup: Boolean = false) {
        if (passphrase.isBlank()) {
            _lockError.value = "Enter your Master Passphrase"
            return
        }
        viewModelScope.launch {
            _isUnlocking.value = true
            _lockError.value = null
            val res = repo.unlockWithPassphrase(passphrase.toCharArray(), isNewSetup)
            _isUnlocking.value = false
            if (res.isSuccess) {
                refreshSettingsAndStorage()
                if (prefs.watchedFolderUri.isNotBlank()) {
                    repo.mediaImporter.scanWatchedSafFolder()
                }
                viewModelScope.launch {
                    val pulled = repo.syncRemoteTimelineToPhone().getOrDefault(0)
                    if (pulled > 0) {
                        refreshStorageAndFreeUp()
                        _statusBanner.value = "Loaded $pulled item(s) onto timeline"
                    }
                }
            } else {
                _lockError.value = res.exceptionOrNull()?.message ?: "Unlock failed"
            }
        }
    }

    fun unlockWithBiometricCipher(cipher: Cipher) {
        val res = repo.unlockWithBiometricCipher(cipher)
        if (res.isSuccess) {
            _lockError.value = null
            refreshSettingsAndStorage()
        } else {
            _lockError.value = res.exceptionOrNull()?.message ?: "Biometric unwrap failed"
        }
    }

    fun enrollBiometric(cipher: Cipher) {
        val res = repo.enrollBiometricSession(cipher)
        if (res.isSuccess) {
            refreshSettingsAndStorage()
            _statusBanner.value = "Biometric Keystore unlock enabled"
        } else {
            _statusBanner.value = res.exceptionOrNull()?.message ?: "Biometric enrollment failed"
        }
    }

    fun disableBiometric() {
        prefs.biometricEnabled = false
        prefs.clearWrappedBiometricKey()
        repo.biometricManager.clearKey()
        refreshSettingsAndStorage()
        _statusBanner.value = "Biometric unlock disabled"
    }

    fun isBiometricHardwareReady(): Boolean = repo.biometricManager.isBiometricAvailable()

    fun createBiometricEncryptCipher(): Cipher? = runCatching {
        repo.biometricManager.createEncryptCipher()
    }.getOrNull()

    fun createBiometricDecryptCipher(): Cipher? {
        val wrapped = prefs.getWrappedBiometricKey() ?: return null
        return runCatching {
            repo.biometricManager.createDecryptCipher(wrapped.second)
        }.getOrNull()
    }

    fun lockVault() {
        repo.lockVault()
    }

    fun importMediaUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var imported = 0
            var skipped = 0
            var failed = 0
            uris.forEach { uri ->
                when (repo.mediaImporter.importUri(uri)) {
                    is ImportResult.Imported -> imported++
                    is ImportResult.DuplicateSkipped -> skipped++
                    is ImportResult.Failed -> failed++
                }
            }
            repo.rebuildLocalEncryptedManifestCache()
            refreshStorageAndFreeUp()
            _statusBanner.value = buildString {
                append("Encrypted $imported item(s) to /storages")
                if (skipped > 0) append(" • $skipped dedup skipped")
                if (failed > 0) append(" • $failed failed")
            }
            if (imported > 0 && prefs.autoSyncEnabled) {
                syncScheduler.triggerImmediateSync()
            }
        }
    }

    fun importCapturedFile(tempFile: File, filename: String, mimeType: String) {
        viewModelScope.launch {
            when (val res = repo.mediaImporter.importLocalTempCapture(tempFile, filename, mimeType)) {
                is ImportResult.Imported -> {
                    repo.rebuildLocalEncryptedManifestCache()
                    refreshStorageAndFreeUp()
                    _statusBanner.value = "Encrypted ${res.item.originalFilename} into /storages"
                    if (prefs.autoSyncEnabled) syncScheduler.triggerImmediateSync()
                }
                is ImportResult.DuplicateSkipped -> {
                    _statusBanner.value = "Duplicate skipped (${res.filename})"
                }
                is ImportResult.Failed -> {
                    _statusBanner.value = "Capture import failed: ${res.reason}"
                }
            }
        }
    }

    fun scanWatchedFolderNow() {
        viewModelScope.launch {
            val count = repo.mediaImporter.scanWatchedSafFolder()
            if (count > 0) {
                repo.rebuildLocalEncryptedManifestCache()
                refreshStorageAndFreeUp()
            }
            _statusBanner.value = if (count > 0) {
                "Watched folder imported $count new encrypted item(s)"
            } else {
                "Watched folder up to date (all items already vaulted)"
            }
        }
    }

    fun triggerSyncNow(forceCloudFallback: Boolean = false) {
        viewModelScope.launch {
            syncScheduler.triggerImmediateSync(forceCloudFallback)
            val res = repo.runHybridSync(forceCloudFallback = forceCloudFallback)
            refreshStorageAndFreeUp()
            _statusBanner.value = res.fold(
                onSuccess = { it.message.ifBlank { "Hybrid sync completed" } },
                onFailure = { it.message ?: "Hybrid sync failed" }
            )
        }
    }

    fun syncRemoteTimeline() {
        viewModelScope.launch {
            val res = repo.syncRemoteTimelineToPhone()
            refreshStorageAndFreeUp()
            _statusBanner.value = res.fold(
                onSuccess = { count ->
                    if (count > 0) "Pulled $count photo(s)/video(s) onto phone timeline"
                    else "Timeline is already up to date"
                },
                onFailure = { "Pull failed: ${it.message}" }
            )
        }
    }

    fun restoreFromGithubLedger() {
        viewModelScope.launch {
            val res = repo.restoreFromGithubLedger()
            refreshStorageAndFreeUp()
            _statusBanner.value = res.fold(
                onSuccess = { count -> "Restored $count item(s) from GitHub manifest.enc" },
                onFailure = { it.message ?: "GitHub restore failed" }
            )
        }
    }

    fun purgeStaging() {
        viewModelScope.launch {
            val count = repo.storageManager.purgeStaging()
            refreshStorageAndFreeUp()
            _statusBanner.value = "Wiped $count ephemeral staging file(s)"
        }
    }

    fun executeSafeFreeUpSpace() {
        viewModelScope.launch {
            val eligible = repo.getSafeFreeUpEligibleItems()
            if (eligible.isEmpty()) {
                _statusBanner.value = "No items verified across PC + HF Bucket yet"
                return@launch
            }
            val prep = repo.executeSafeFreeUpSpace(eligible)
            if (prep.pendingMediaStoreDeleteIntent != null) {
                _pendingMediaStoreDelete.value =
                    prep.pendingMediaStoreDeleteIntent to prep.pendingMediaStoreUuids
            } else if (prep.deletedSafCount > 0) {
                _statusBanner.value = "Safely deleted ${prep.deletedSafCount} verified original camera copies"
            }
            refreshStorageAndFreeUp()
        }
    }

    fun onMediaStoreDeleteResult(granted: Boolean) {
        val pending = _pendingMediaStoreDelete.value
        _pendingMediaStoreDelete.value = null
        if (granted && pending != null) {
            viewModelScope.launch {
                repo.confirmMediaStoreOriginalsDeleted(pending.second)
                refreshStorageAndFreeUp()
                _statusBanner.value = "Freed ${pending.second.size} verified original copies"
            }
        }
    }

    fun applyPairingJson(rawJson: String): Boolean {
        val res = prefs.applyPairingJson(rawJson)
        refreshSettingsAndStorage()
        return if (res.isSuccess) {
            _statusBanner.value = "Paired PC Vault, Salt & HF Bucket credentials"
            if (repo.sessionManager.isUnlocked.value) {
                viewModelScope.launch {
                    val pulled = repo.syncRemoteTimelineToPhone().getOrDefault(0)
                    if (pulled > 0) {
                        refreshStorageAndFreeUp()
                        _statusBanner.value = "Paired & pulled $pulled item(s) from vault"
                    }
                }
            }
            true
        } else {
            _statusBanner.value = "Invalid pairing QR/JSON: ${res.exceptionOrNull()?.message}"
            false
        }
    }

    fun updateKdfSettings(
        algorithm: KdfAlgorithm,
        saltHex: String,
        pbkdf2Iterations: Int,
        argon2MemoryKiB: Int,
        argon2Iterations: Int
    ) {
        val cleanSalt = saltHex.trim().lowercase()
        if (cleanSalt.length < 16 || cleanSalt.length % 2 != 0 || !cleanSalt.matches(Regex("[0-9a-f]+"))) {
            _statusBanner.value = "Salt must be even-length hex (at least 16 hex chars)"
            return
        }
        repo.updateKdfSettings(
            KdfParams(
                algorithm = algorithm,
                saltHex = cleanSalt,
                pbkdf2Iterations = pbkdf2Iterations,
                argon2MemoryKiB = argon2MemoryKiB,
                argon2Iterations = argon2Iterations,
                argon2Parallelism = 1
            )
        )
        refreshSettingsAndStorage()
        _statusBanner.value = "Updated KDF & shared vault salt"
    }

    fun updatePcConfig(url: String, token: String, offlineThresholdMin: Int) {
        prefs.pcServerUrl = url
        prefs.pcAuthToken = token
        prefs.pcOfflineThresholdMinutes = offlineThresholdMin.coerceIn(1, 1440)
        refreshSettingsAndStorage()
        _statusBanner.value = "Saved Windows PC Vault configuration"
    }

    fun updateHfConfig(
        endpoint: String,
        bucket: String,
        prefix: String,
        region: String,
        accessKey: String,
        secretKey: String,
        instantCloud: Boolean
    ) {
        prefs.hfEndpoint = endpoint.ifBlank { "https://s3.hf.co" }
        prefs.hfBucket = bucket
        prefs.hfPrefix = prefix
        prefs.hfRegion = region.ifBlank { "us-east-1" }
        prefs.hfAccessKey = accessKey
        prefs.hfSecretKey = secretKey
        prefs.instantCloudBackup = instantCloud
        refreshSettingsAndStorage()
        _statusBanner.value = "Saved Hugging Face S3 Bucket credentials in EncryptedSharedPreferences"
    }

    fun updateGithubConfig(
        owner: String,
        repoName: String,
        branch: String,
        manifestPath: String,
        pat: String
    ) {
        prefs.githubOwner = owner
        prefs.githubRepo = repoName
        prefs.githubBranch = branch.ifBlank { "main" }
        prefs.githubManifestPath = manifestPath.ifBlank { "manifest.enc" }
        prefs.githubPat = pat
        refreshSettingsAndStorage()
        _statusBanner.value = "Saved GitHub Ledger configuration"
    }

    fun updateSyncPolicies(
        autoSync: Boolean,
        wifiOnly: Boolean,
        requireCharging: Boolean,
        useExternalStorage: Boolean
    ) {
        prefs.autoSyncEnabled = autoSync
        prefs.wifiOnly = wifiOnly
        prefs.requireCharging = requireCharging
        prefs.useExternalAppStorage = useExternalStorage
        repo.storageManager.ensureDirectories()
        syncScheduler.reschedulePeriodicSync()
        refreshSettingsAndStorage()
    }

    fun setWatchedFolderUri(uri: Uri?) {
        prefs.watchedFolderUri = uri?.toString().orEmpty()
        refreshSettingsAndStorage()
        _statusBanner.value = if (uri != null) {
            "Camera/DCIM SAF folder watcher enabled"
        } else {
            "Folder watcher disabled"
        }
    }

    fun testPcConnection() {
        viewModelScope.launch {
            val res = repo.testPcConnection()
            _statusBanner.value = res.fold(
                onSuccess = { it },
                onFailure = { "PC test failed: ${it.message}" }
            )
        }
    }

    fun testHfConnection() {
        viewModelScope.launch {
            val res = repo.testHfConnection()
            _statusBanner.value = res.fold(
                onSuccess = { it },
                onFailure = { "HF S3 test failed: ${it.message}" }
            )
        }
    }

    fun testGithubConnection() {
        viewModelScope.launch {
            val res = repo.testGithubConnection()
            _statusBanner.value = res.fold(
                onSuccess = { it },
                onFailure = { "GitHub test failed: ${it.message}" }
            )
        }
    }

    suspend fun loadThumbnail(item: MediaItemEntity): ImageBitmap? =
        repo.getOrFetchDecryptedThumbnail(item)

    fun downloadItemLocally(item: MediaItemEntity) {
        viewModelScope.launch {
            val res = repo.ensureBlobAvailableLocally(item)
            refreshStorageAndFreeUp()
            _statusBanner.value = res.fold(
                onSuccess = { "Downloaded & verified ${item.originalFilename} into /storages" },
                onFailure = { "Download failed: ${it.message}" }
            )
        }
    }

    fun updateOtaConfig(url: String, accessKey: String, autoCheck: Boolean) {
        prefs.otaServerUrl = url
        prefs.otaAccessKey = accessKey
        prefs.autoCheckUpdates = autoCheck
        refreshSettingsAndStorage()
        _statusBanner.value = "Saved Vercel OTA update configuration"
    }

    fun checkForAppUpdate(silent: Boolean = false) {
        val url = prefs.otaServerUrl
        if (url.isBlank()) {
            if (!silent) _statusBanner.value = "Enter your Vercel OTA URL first"
            return
        }
        viewModelScope.launch {
            _otaState.value = _otaState.value.copy(checking = true, error = null)
            val res = otaClient.checkForUpdate(url, prefs.otaAccessKey)
            res.fold(
                onSuccess = { result ->
                    when (result) {
                        is OtaCheckResult.UpdateAvailable -> {
                            _otaState.value = OtaUiState(
                                checking = false,
                                availableRelease = result.release,
                                dismissed = false
                            )
                        }
                        is OtaCheckResult.UpToDate -> {
                            _otaState.value = OtaUiState(checking = false)
                            if (!silent) {
                                _statusBanner.value = "MAXXENDATA v${result.currentVersionName} (${result.currentVersionCode}) is up to date"
                            }
                        }
                    }
                },
                onFailure = { err ->
                    _otaState.value = _otaState.value.copy(checking = false, error = err.message)
                    if (!silent) {
                        _statusBanner.value = err.message ?: "OTA check failed"
                    }
                }
            )
        }
    }

    fun downloadAndInstallUpdate() {
        val release = _otaState.value.availableRelease ?: return
        if (!otaClient.canInstallPackages(app)) {
            _statusBanner.value = "Allow 'Install unknown apps' for MAXXENDATA, then tap Update again"
            app.startActivity(otaClient.createUnknownSourcesPermissionIntent(app))
            return
        }
        viewModelScope.launch {
            _otaState.value = _otaState.value.copy(downloading = true, downloadProgress = 0, error = null)
            val res = otaClient.downloadAndVerifyApk(app, release, prefs.otaAccessKey) { pct ->
                _otaState.value = _otaState.value.copy(downloadProgress = pct)
            }
            res.fold(
                onSuccess = { apkFile ->
                    _otaState.value = _otaState.value.copy(downloading = false, downloadProgress = 100)
                    app.startActivity(otaClient.createInstallApkIntent(app, apkFile))
                },
                onFailure = { err ->
                    _otaState.value = _otaState.value.copy(downloading = false, error = err.message)
                    _statusBanner.value = err.message ?: "APK update download failed"
                }
            )
        }
    }

    fun dismissUpdateDialog() {
        _otaState.value = _otaState.value.copy(dismissed = true)
    }

    fun getCurrentThemeJson(): String = prefs.serializeThemeJson(_themeConfig.value)

    fun previewThemeJson(rawJson: String) {
        val parsed = prefs.parseThemeJson(rawJson) ?: return
        _themeConfig.value = parsed
    }

    fun saveThemeJson(rawJson: String) {
        val parsed = prefs.parseThemeJson(rawJson) ?: return
        val saved = prefs.saveThemeConfig(parsed)
        _themeConfig.value = saved
        refreshSettingsAndStorage()
        _statusBanner.value = "Applied Liquid Glass theme (${saved.primaryHex})"
    }

    fun resetThemeToDefault() {
        val saved = prefs.saveThemeConfig(VaultThemeConfig())
        _themeConfig.value = saved
        refreshSettingsAndStorage()
        _statusBanner.value = "Restored default Obsidian Cyan theme"
    }

    fun discardUnsavedThemePreview() {
        _themeConfig.value = prefs.getThemeConfig()
    }

    private fun VaultRepository.updateKdfSettings(params: KdfParams) {
        this.updateKdfParams(params)
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
            return VaultViewModel(application) as T
        }
    }
}
