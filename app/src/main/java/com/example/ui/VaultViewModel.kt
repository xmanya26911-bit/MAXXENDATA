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
import com.example.data.ai.AiDirectorEdl
import com.example.data.ai.HighlightReelExporter
import com.example.data.ai.MemoriesClusteringEngine
import com.example.data.ai.MemoryCluster
import com.example.data.db.MediaItemEntity
import com.example.data.db.SyncLogEntity
import com.example.data.repository.ImportResult
import com.example.data.repository.VaultRepository
import com.example.ota.OtaCheckResult
import com.example.ota.OtaReleaseInfo
import com.example.ota.OtaUpdaterClient
import com.example.storage.SavedCustomizationProfile
import com.example.storage.StorageBreakdown
import com.example.storage.VaultCustomizationConfig
import com.example.storage.VaultSettingsSnapshot
import com.example.storage.VaultThemeConfig
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _aiExpandedTerms = MutableStateFlow<List<String>?>(null)
    val aiExpandedTerms: StateFlow<List<String>?> = _aiExpandedTerms.asStateFlow()

    val memories: StateFlow<List<MemoryCluster>> = allMedia
        .map { MemoriesClusteringEngine.buildMemories(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredMedia: StateFlow<List<MediaItemEntity>> = combine(
        allMedia,
        _timelineFilter,
        _searchQuery,
        _aiExpandedTerms
    ) { items, filter, query, expanded ->
        val byKind = when (filter) {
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
        val cleanQuery = query.trim().lowercase()
        if (cleanQuery.isEmpty()) return@combine byKind

        val fmt = SimpleDateFormat("yyyy-MM-dd MMMM yyyy", Locale.US)
        val useExpanded = !expanded.isNullOrEmpty()
        byKind.filter { item ->
            val haystack = buildString {
                append(item.originalFilename).append(' ')
                append(item.placeName).append(' ')
                append(item.cameraModel).append(' ')
                append(item.aiCategory).append(' ')
                append(item.aiCaption).append(' ')
                append(item.aiTagsJson).append(' ')
                append(fmt.format(Date(item.captureTimestamp))).append(' ')
                if (item.isVideo) append("video mp4 clip ") else append("photo image ")
                if (item.is3DCapable) append("3d cinematic depth ")
                if (item.burstGroupId.isNotBlank()) append("burst animation ")
            }.lowercase()

            if (useExpanded) {
                expanded!!.any { term -> haystack.contains(term) }
            } else {
                cleanQuery.split(Regex("\\s+")).all { term -> haystack.contains(term) }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val reelExporter = HighlightReelExporter(
        context = application,
        storageManager = repo.storageManager,
        sessionManager = repo.sessionManager,
        mediaImporter = repo.mediaImporter
    )

    private val _activeStoryEdl = MutableStateFlow<AiDirectorEdl?>(null)
    val activeStoryEdl: StateFlow<AiDirectorEdl?> = _activeStoryEdl.asStateFlow()

    private val _isAiIndexing = MutableStateFlow(false)
    val isAiIndexing: StateFlow<Boolean> = _isAiIndexing.asStateFlow()

    private val _isBackfillingMeta = MutableStateFlow(false)
    val isBackfillingMeta: StateFlow<Boolean> = _isBackfillingMeta.asStateFlow()

    private val _isExportingReel = MutableStateFlow(false)
    val isExportingReel: StateFlow<Boolean> = _isExportingReel.asStateFlow()

    private val _reelExportProgress = MutableStateFlow(0f)
    val reelExportProgress: StateFlow<Float> = _reelExportProgress.asStateFlow()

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

    private val _isDeleting = MutableStateFlow(false)
    val isDeleting: StateFlow<Boolean> = _isDeleting.asStateFlow()

    private val _lockError = MutableStateFlow<String?>(null)
    val lockError: StateFlow<String?> = _lockError.asStateFlow()

    private val _isUnlocking = MutableStateFlow(false)
    val isUnlocking: StateFlow<Boolean> = _isUnlocking.asStateFlow()

    private val otaClient = OtaUpdaterClient()
    private val _otaState = MutableStateFlow(OtaUiState())
    val otaState: StateFlow<OtaUiState> = _otaState.asStateFlow()

    private val _themeConfig = MutableStateFlow(prefs.getThemeConfig())
    val themeConfig: StateFlow<VaultThemeConfig> = _themeConfig.asStateFlow()

    private val _customization = MutableStateFlow(prefs.getCustomizationConfig())
    val customization: StateFlow<VaultCustomizationConfig> = _customization.asStateFlow()

    private val _activeProfileId = MutableStateFlow(prefs.activeProfileId)
    val activeProfileId: StateFlow<String> = _activeProfileId.asStateFlow()

    private val _savedProfiles = MutableStateFlow(
        VaultCustomizationConfig.builtInPresets() + prefs.getUserProfiles()
    )
    val savedProfiles: StateFlow<List<SavedCustomizationProfile>> = _savedProfiles.asStateFlow()

    private val undoStack = ArrayDeque<VaultCustomizationConfig>()
    private val redoStack = ArrayDeque<VaultCustomizationConfig>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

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
                    repo.syncCustomizationProfile().onSuccess { remoteCfg ->
                        _customization.value = remoteCfg
                        _themeConfig.value = remoteCfg.toLegacyThemeConfig()
                        refreshProfilesList()
                    }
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
            val syncedCfg = prefs.getCustomizationConfig()
            _customization.value = syncedCfg
            _themeConfig.value = syncedCfg.toLegacyThemeConfig()
            refreshProfilesList()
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

    fun deleteMediaItemsEverywhere(
        items: List<MediaItemEntity>,
        onComplete: (Boolean) -> Unit = {}
    ) {
        if (items.isEmpty() || _isDeleting.value) return
        viewModelScope.launch {
            _isDeleting.value = true
            val res = repo.deleteMediaEverywhere(items)
            _isDeleting.value = false
            refreshStorageAndFreeUp()
            res.fold(
                onSuccess = { summary ->
                    _statusBanner.value = summary.message
                    onComplete(true)
                },
                onFailure = { err ->
                    _statusBanner.value = "Delete failed: ${err.message}"
                    onComplete(false)
                }
            )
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

    fun updateEdgeConfig(edgeUrl: String, edgeToken: String, renderBackupUrl: String) {
        prefs.edgeServerUrl = edgeUrl
        if (edgeToken.isNotBlank()) prefs.edgeAuthToken = edgeToken
        prefs.renderBackupUrl = renderBackupUrl
        refreshSettingsAndStorage()
        _statusBanner.value = "Saved Cloudflare Edge D1 & Render Backup settings"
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

    fun testEdgeConnection() {
        viewModelScope.launch {
            val res = repo.testEdgeConnection()
            _statusBanner.value = res.fold(
                onSuccess = { it },
                onFailure = { "Edge D1 test failed: ${it.message}" }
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

    suspend fun loadFullBitmapOrThumbnail(item: MediaItemEntity): ImageBitmap? {
        if (!item.isVideo) {
            val full = repo.decryptImageForViewer(item).getOrNull()
            if (full != null) return full
        }
        return repo.getOrFetchDecryptedThumbnail(item)
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
        if (_aiExpandedTerms.value != null) {
            _aiExpandedTerms.value = null
        }
    }

    fun expandSearchWithAi() {
        val q = _searchQuery.value.trim()
        if (q.isEmpty()) return
        viewModelScope.launch {
            _isAiIndexing.value = true
            val terms = repo.expandAiSearch(q)
            _aiExpandedTerms.value = terms
            _isAiIndexing.value = false
            _statusBanner.value = "AI Search matching: ${terms.take(6).joinToString(", ")}"
        }
    }

    fun backfillMetadata() {
        if (_isBackfillingMeta.value) return
        viewModelScope.launch {
            _isBackfillingMeta.value = true
            val (scanned, updated) = repo.backfillMetadataFromVault()
            _isBackfillingMeta.value = false
            _statusBanner.value = "Metadata backfill scanned $scanned item(s), healed $updated"
        }
    }

    fun runAiIndexBatch(limit: Int = 10) {
        if (_isAiIndexing.value) return
        viewModelScope.launch {
            _isAiIndexing.value = true
            val (indexed, remaining, errors) = repo.indexBatchWithNemotron(limit)
            _isAiIndexing.value = false
            _statusBanner.value = if (errors.isNotEmpty()) {
                "Nemotron indexed $indexed • $remaining left • ${errors.first()}"
            } else {
                "Nemotron indexed $indexed item(s) • $remaining left"
            }
        }
    }

    fun indexSingleItem(uuid: String) {
        if (_isAiIndexing.value) return
        viewModelScope.launch {
            _isAiIndexing.value = true
            val res = repo.indexSingleItemWithNemotron(uuid)
            _isAiIndexing.value = false
            _statusBanner.value = res.fold(
                onSuccess = { "AI tagged ${it.aiCategory}: ${it.aiCaption}" },
                onFailure = { "AI tagging failed: ${it.message}" }
            )
        }
    }

    fun openMemoryStory(cluster: MemoryCluster) {
        viewModelScope.launch {
            _isAiIndexing.value = true
            val edl = repo.directHighlightReel(
                items = cluster.items,
                titleHint = cluster.title,
                preferredTrackId = cluster.suggestedTrackId
            )
            _isAiIndexing.value = false
            _activeStoryEdl.value = edl
        }
    }

    fun buildPromptHighlightReel(prompt: String) {
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            _isAiIndexing.value = true
            val candidates = allMedia.value.ifEmpty { repo.vaultDao.getAllMediaOnce() }
            val edl = repo.directHighlightReel(
                items = candidates,
                prompt = clean
            )
            _isAiIndexing.value = false
            _activeStoryEdl.value = edl
        }
    }

    fun buildReelFromSelection(items: List<MediaItemEntity>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            _isAiIndexing.value = true
            val edl = repo.directHighlightReel(
                items = items,
                titleHint = "Custom Highlight (${items.size})"
            )
            _isAiIndexing.value = false
            _activeStoryEdl.value = edl
        }
    }

    fun closeStoryPlayer() {
        _activeStoryEdl.value = null
    }

    fun exportEdlToVaultMp4(edl: AiDirectorEdl) {
        if (_isExportingReel.value) return
        viewModelScope.launch {
            _isExportingReel.value = true
            _reelExportProgress.value = 0.02f
            val byDedup = allMedia.value.associateBy { it.dedupId }
            val res = reelExporter.exportEdlToVaultMp4(
                edl = edl,
                itemsByDedup = byDedup,
                ensureLocal = { repo.ensureBlobAvailableLocally(it) },
                onProgress = { _reelExportProgress.value = it }
            )
            _isExportingReel.value = false
            _reelExportProgress.value = 0f
            res.fold(
                onSuccess = { saved ->
                    _activeStoryEdl.value = null
                    refreshStorageAndFreeUp()
                    _statusBanner.value = "Saved encrypted Highlight MP4: ${saved.originalFilename}"
                    if (prefs.autoSyncEnabled) syncScheduler.triggerImmediateSync()
                },
                onFailure = { err ->
                    _statusBanner.value = "Reel MP4 export failed: ${err.message}"
                }
            )
        }
    }

    fun updateAiConfig(enabled: Boolean, baseUrl: String, model: String, apiKey: String) {
        repo.saveAiSettings(enabled, baseUrl, model, apiKey)
        refreshSettingsAndStorage()
        _statusBanner.value = "Saved Nemotron Omni AI settings"
    }

    fun testAiConnection() {
        viewModelScope.launch {
            val res = repo.testAiConnection()
            _statusBanner.value = res.fold(
                onSuccess = { it },
                onFailure = { "Nemotron test failed: ${it.message}" }
            )
        }
    }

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

    fun getCurrentCustomizationJson(): String = prefs.serializeCustomizationJson(_customization.value)

    fun getStudioBootstrapJson(): String {
        val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        val adapter = moshi.adapter(StudioBootstrapPayload::class.java)
        return adapter.toJson(
            StudioBootstrapPayload(
                activeConfig = _customization.value,
                activeProfileId = _activeProfileId.value,
                savedProfiles = _savedProfiles.value,
                canUndo = _canUndo.value,
                canRedo = _canRedo.value
            )
        )
    }

    private fun pushUndoSnapshot(prev: VaultCustomizationConfig) {
        if (undoStack.lastOrNull() == prev) return
        if (undoStack.size >= 30) undoStack.removeFirst()
        undoStack.addLast(prev)
        redoStack.clear()
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = false
    }

    private fun refreshProfilesList() {
        _savedProfiles.value = VaultCustomizationConfig.builtInPresets() + prefs.getUserProfiles()
    }

    fun previewCustomizationJson(rawJson: String) {
        val parsed = prefs.parseCustomizationJson(rawJson) ?: return
        val current = _customization.value
        if (parsed == current) return
        pushUndoSnapshot(current)
        _customization.value = parsed
        _themeConfig.value = parsed.toLegacyThemeConfig()
    }

    fun updateCustomization(
        persist: Boolean = true,
        transform: (VaultCustomizationConfig) -> VaultCustomizationConfig
    ) {
        val current = _customization.value
        val next = transform(current).normalized()
        if (next == current) return
        pushUndoSnapshot(current)
        if (persist) {
            val saved = prefs.saveCustomizationConfig(next.copy(updatedAt = System.currentTimeMillis()))
            _customization.value = saved
            _themeConfig.value = saved.toLegacyThemeConfig()
            syncProfileInBackground()
        } else {
            _customization.value = next
            _themeConfig.value = next.toLegacyThemeConfig()
        }
    }

    fun saveCustomizationJson(rawJson: String) {
        val parsed = prefs.parseCustomizationJson(rawJson) ?: return
        val saved = prefs.saveCustomizationConfig(parsed.copy(updatedAt = System.currentTimeMillis()))
        _customization.value = saved
        _themeConfig.value = saved.toLegacyThemeConfig()
        refreshSettingsAndStorage()
        syncProfileInBackground()
        _statusBanner.value = "Saved monochrome appearance (${saved.appearanceMode})"
    }

    fun undoCustomization(): Boolean {
        if (undoStack.isEmpty()) return false
        val previous = undoStack.removeLast()
        redoStack.addLast(_customization.value)
        _customization.value = previous
        _themeConfig.value = previous.toLegacyThemeConfig()
        prefs.saveCustomizationConfig(previous.copy(updatedAt = System.currentTimeMillis()))
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
        syncProfileInBackground()
        return true
    }

    fun redoCustomization(): Boolean {
        if (redoStack.isEmpty()) return false
        val next = redoStack.removeLast()
        undoStack.addLast(_customization.value)
        _customization.value = next
        _themeConfig.value = next.toLegacyThemeConfig()
        prefs.saveCustomizationConfig(next.copy(updatedAt = System.currentTimeMillis()))
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
        syncProfileInBackground()
        return true
    }

    fun selectProfile(profileId: String) {
        val found = _savedProfiles.value.firstOrNull { it.id == profileId } ?: return
        pushUndoSnapshot(_customization.value)
        prefs.activeProfileId = found.id
        _activeProfileId.value = found.id
        val saved = prefs.saveCustomizationConfig(found.config.copy(updatedAt = System.currentTimeMillis()))
        _customization.value = saved
        _themeConfig.value = saved.toLegacyThemeConfig()
        syncProfileInBackground()
        _statusBanner.value = "Switched profile: ${found.name}"
    }

    fun saveAsNewProfile(name: String): SavedCustomizationProfile? {
        val cleanName = name.trim().take(40)
        if (cleanName.isBlank()) return null
        val id = "user_${System.currentTimeMillis()}"
        val profile = SavedCustomizationProfile(
            id = id,
            name = cleanName,
            updatedAt = System.currentTimeMillis(),
            isBuiltIn = false,
            config = _customization.value.normalized()
        )
        val updated = prefs.getUserProfiles() + profile
        prefs.saveUserProfiles(updated)
        prefs.activeProfileId = id
        _activeProfileId.value = id
        refreshProfilesList()
        syncProfileInBackground()
        _statusBanner.value = "Saved profile '$cleanName'"
        return profile
    }

    fun renameProfile(profileId: String, newName: String) {
        val clean = newName.trim().take(40)
        if (clean.isBlank()) return
        val updated = prefs.getUserProfiles().map {
            if (it.id == profileId) it.copy(name = clean, updatedAt = System.currentTimeMillis()) else it
        }
        prefs.saveUserProfiles(updated)
        refreshProfilesList()
        syncProfileInBackground()
        _statusBanner.value = "Renamed profile to '$clean'"
    }

    fun duplicateProfile(profileId: String) {
        val source = _savedProfiles.value.firstOrNull { it.id == profileId } ?: return
        val newId = "user_${System.currentTimeMillis()}"
        val copy = SavedCustomizationProfile(
            id = newId,
            name = "${source.name} Copy".take(40),
            updatedAt = System.currentTimeMillis(),
            isBuiltIn = false,
            config = source.config.normalized()
        )
        prefs.saveUserProfiles(prefs.getUserProfiles() + copy)
        refreshProfilesList()
        syncProfileInBackground()
        _statusBanner.value = "Duplicated '${source.name}'"
    }

    fun deleteProfile(profileId: String) {
        val updated = prefs.getUserProfiles().filterNot { it.id == profileId }
        prefs.saveUserProfiles(updated)
        if (_activeProfileId.value == profileId) {
            prefs.activeProfileId = "preset_obsidian_glass"
            _activeProfileId.value = "preset_obsidian_glass"
        }
        refreshProfilesList()
        syncProfileInBackground()
        _statusBanner.value = "Deleted profile"
    }

    fun exportCustomizationBundleJson(): String = prefs.exportFullBundleJson()

    fun importCustomizationBundleJson(rawJson: String): Result<VaultCustomizationConfig> {
        val parsed = prefs.parseCustomizationJson(rawJson)
            ?: return Result.failure(IllegalArgumentException("Invalid customization JSON"))
        pushUndoSnapshot(_customization.value)
        val saved = prefs.saveCustomizationConfig(parsed.copy(updatedAt = System.currentTimeMillis()))
        _customization.value = saved
        _themeConfig.value = saved.toLegacyThemeConfig()
        refreshProfilesList()
        syncProfileInBackground()
        _statusBanner.value = "Imported customization JSON (${saved.primaryHex})"
        return Result.success(saved)
    }

    fun resetCategory(category: String) {
        val def = VaultCustomizationConfig()
        updateCustomization(persist = true) { cur ->
            when (category.lowercase()) {
                "colors" -> cur.copy(
                    appearanceMode = def.appearanceMode,
                    primaryHex = def.primaryHex,
                    secondaryHex = def.secondaryHex,
                    accentHex = def.accentHex,
                    backgroundHex = def.backgroundHex,
                    surfaceHex = def.surfaceHex,
                    textPrimaryHex = def.textPrimaryHex,
                    textSecondaryHex = def.textSecondaryHex,
                    borderHex = def.borderHex,
                    gradientEnabled = def.gradientEnabled,
                    gradientAngleDeg = def.gradientAngleDeg,
                    glassIntensity = def.glassIntensity,
                    surfaceOpacity = def.surfaceOpacity,
                    blurIntensity = def.blurIntensity
                )
                "layout" -> cur.copy(
                    navPosition = def.navPosition,
                    navShowLabels = def.navShowLabels,
                    navOrder = def.navOrder,
                    headerStyle = def.headerStyle,
                    timelineLayoutMode = def.timelineLayoutMode,
                    timelineGridColumns = def.timelineGridColumns,
                    timelineItemSpacingDp = def.timelineItemSpacingDp,
                    screenPaddingDp = def.screenPaddingDp,
                    contentDensity = def.contentDensity,
                    backupWidgetOrder = def.backupWidgetOrder,
                    settingsSectionOrder = def.settingsSectionOrder,
                    hiddenWidgets = def.hiddenWidgets
                )
                "typography" -> cur.copy(
                    fontFamily = def.fontFamily,
                    fontScale = def.fontScale,
                    fontWeightShift = def.fontWeightShift,
                    lineHeightScale = def.lineHeightScale,
                    letterSpacingSp = def.letterSpacingSp,
                    headingUppercase = def.headingUppercase,
                    buttonFontWeight = def.buttonFontWeight
                )
                "components" -> cur.copy(
                    cornerRadiusDp = def.cornerRadiusDp,
                    buttonRadiusDp = def.buttonRadiusDp,
                    buttonHeightDp = def.buttonHeightDp,
                    cardElevationDp = def.cardElevationDp,
                    borderWidthDp = def.borderWidthDp,
                    componentScale = def.componentScale,
                    iconStyle = def.iconStyle,
                    badgeStyle = def.badgeStyle,
                    inputStyle = def.inputStyle,
                    progressStyle = def.progressStyle
                )
                "animations" -> cur.copy(
                    animationSpeed = def.animationSpeed,
                    pageTransition = def.pageTransition,
                    pressScaleEffect = def.pressScaleEffect,
                    motionIntensity = def.motionIntensity,
                    reducedMotion = def.reducedMotion
                )
                "accessibility" -> cur.copy(
                    highContrastMode = def.highContrastMode,
                    largeTouchTargets = def.largeTouchTargets,
                    hapticFeedback = def.hapticFeedback,
                    showStatusBanners = def.showStatusBanners
                )
                else -> def
            }
        }
        _statusBanner.value = "Reset $category settings to defaults"
    }

    private fun syncProfileInBackground() {
        viewModelScope.launch {
            repo.syncCustomizationProfile()
        }
    }

    fun previewThemeJson(rawJson: String) = previewCustomizationJson(rawJson)

    fun saveThemeJson(rawJson: String) = saveCustomizationJson(rawJson)

    fun resetThemeToDefault() {
        pushUndoSnapshot(_customization.value)
        val saved = prefs.saveCustomizationConfig(VaultCustomizationConfig(updatedAt = System.currentTimeMillis()))
        _customization.value = saved
        _themeConfig.value = saved.toLegacyThemeConfig()
        prefs.activeProfileId = "preset_obsidian_glass"
        _activeProfileId.value = "preset_obsidian_glass"
        refreshSettingsAndStorage()
        syncProfileInBackground()
        _statusBanner.value = "Restored default Obsidian Liquid Glass profile"
    }

    fun discardUnsavedThemePreview() {
        val persisted = prefs.getCustomizationConfig()
        _customization.value = persisted
        _themeConfig.value = persisted.toLegacyThemeConfig()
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

@JsonClass(generateAdapter = true)
data class StudioBootstrapPayload(
    val activeConfig: VaultCustomizationConfig,
    val activeProfileId: String,
    val savedProfiles: List<SavedCustomizationProfile>,
    val canUndo: Boolean,
    val canRedo: Boolean
)
