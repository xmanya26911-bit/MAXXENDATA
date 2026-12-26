package com.example.data.repository

import android.content.ContentResolver
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.documentfile.provider.DocumentFile
import com.example.crypto.BiometricKeystoreManager
import com.example.crypto.KdfParams
import com.example.crypto.VaultCrypto
import com.example.data.ai.AiDirectorEdl
import com.example.data.ai.AiEndpointSettings
import com.example.data.ai.MediaMetadataExtractor
import com.example.data.ai.NemotronAiClient
import com.example.data.ai.OfflinePlaceResolver
import com.example.data.db.MediaItemEntity
import com.example.data.db.SyncLogEntity
import com.example.data.db.VaultDao
import com.example.data.network.CompanionAiSyncUpdate
import com.example.data.network.CompanionTimelineItem
import com.example.data.network.GitHubLedgerClient
import com.example.data.network.GitHubLedgerConfig
import com.example.data.network.HfS3Config
import com.example.data.network.HuggingFaceS3Client
import com.example.data.network.LedgerMediaRecord
import com.example.data.network.PcVaultClient
import com.example.data.network.VaultLedgerDocument
import com.example.storage.EncryptedVaultPreferences
import com.example.storage.StorageBreakdown
import com.example.storage.VaultCustomizationConfig
import com.example.storage.VaultSettingsSnapshot
import com.example.storage.VaultStorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher

data class HybridSyncSummary(
    val pcChecked: Int = 0,
    val pcDedupSkipped: Int = 0,
    val pcUploaded: Int = 0,
    val hfUploaded: Int = 0,
    val hfSkipped: Int = 0,
    val ledgerUpdated: Boolean = false,
    val fallbackTriggered: Boolean = false,
    val message: String = ""
)

data class DeleteEverywhereResult(
    val deletedLocalCount: Int,
    val pcDeleted: Boolean,
    val pcQueuedOffline: Boolean,
    val hfDeletedCount: Int,
    val hfErrors: List<String>,
    val message: String
)

class VaultRepository(
    private val context: Context,
    val vaultDao: VaultDao,
    val storageManager: VaultStorageManager,
    val prefs: EncryptedVaultPreferences,
    val sessionManager: VaultSessionManager,
    val biometricManager: BiometricKeystoreManager,
    val mediaImporter: MediaImporter,
    private val pcClient: PcVaultClient = PcVaultClient(),
    private val hfClient: HuggingFaceS3Client = HuggingFaceS3Client(),
    private val gitHubClient: GitHubLedgerClient = GitHubLedgerClient(),
    private val aiClient: NemotronAiClient = NemotronAiClient()
) {

    private val syncMutex = Mutex()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightThumbs = ConcurrentHashMap<String, Deferred<ImageBitmap?>>()

    // Circuit breaker: avoid stalling 3-5s per thumbnail when PC server is unreachable
    @Volatile
    private var pcDownUntilMs: Long = 0L

    private fun isPcCircuitOpen(): Boolean = System.currentTimeMillis() < pcDownUntilMs
    private fun markPcReachable() { pcDownUntilMs = 0L }
    private fun markPcUnreachable() { pcDownUntilMs = System.currentTimeMillis() + 60_000L }

    fun resetPcCircuitBreaker() { pcDownUntilMs = 0L }

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncStatusMessage = MutableStateFlow("Idle")
    val syncStatusMessage: StateFlow<String> = _syncStatusMessage.asStateFlow()

    val allMedia: Flow<List<MediaItemEntity>> = vaultDao.observeAllMedia()
    val recentLogs: Flow<List<SyncLogEntity>> = vaultDao.observeRecentLogs()

    fun observeMedia(uuid: String): Flow<MediaItemEntity?> = vaultDao.observeMediaByUuid(uuid)

    suspend fun unlockWithPassphrase(
        passphrase: CharArray,
        isNewVaultSetup: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.Default) {
        runCatching {
            val kdfParams = prefs.getKdfParams()
            val derivedKey = VaultCrypto.deriveMasterKey(passphrase, kdfParams)
            passphrase.fill('\u0000')
            try {
                val verifier = VaultCrypto.computeKeyVerifier(derivedKey)
                if (prefs.isVaultInitialized && !isNewVaultSetup) {
                    val expected = prefs.keyVerifier
                    val matches = MessageDigest.isEqual(
                        verifier.toByteArray(Charsets.UTF_8),
                        expected.toByteArray(Charsets.UTF_8)
                    )
                    if (!matches) {
                        error("Invalid Master Passphrase for this vault's salt/KDF parameters.")
                    }
                } else {
                    prefs.keyVerifier = verifier
                }
                storageManager.ensureDirectories()
                storageManager.purgeStaging()
                sessionManager.unlock(derivedKey)
                rebuildLocalEncryptedManifestCache()
            } finally {
                VaultCrypto.secureZero(derivedKey)
            }
        }
    }

    fun unlockWithBiometricCipher(cipher: Cipher): Result<Unit> {
        return runCatching {
            val (encryptedKey, _) = prefs.getWrappedBiometricKey()
                ?: error("No biometric-wrapped session key enrolled")
            val unwrappedKey = cipher.doFinal(encryptedKey)
            try {
                storageManager.ensureDirectories()
                storageManager.purgeStaging()
                sessionManager.unlock(unwrappedKey)
            } finally {
                VaultCrypto.secureZero(unwrappedKey)
            }
        }
    }

    fun enrollBiometricSession(cipher: Cipher): Result<Unit> {
        return runCatching {
            val masterKey = sessionManager.getMasterKeyCopy()
                ?: error("Unlock vault with passphrase first")
            try {
                val encryptedKey = cipher.doFinal(masterKey)
                prefs.saveWrappedBiometricKey(encryptedKey, cipher.iv)
                prefs.biometricEnabled = true
            } finally {
                VaultCrypto.secureZero(masterKey)
            }
        }
    }

    fun lockVault() {
        for (deferred in inFlightThumbs.values) {
            deferred.cancel()
        }
        inFlightThumbs.clear()
        storageManager.purgeStaging()
        sessionManager.lock()
    }

    suspend fun rebuildLocalEncryptedManifestCache() = withContext(Dispatchers.IO) {
        val masterKey = sessionManager.getMasterKeyCopy() ?: return@withContext
        try {
            val items = vaultDao.getAllMediaOnce()
            val records = items.map { item ->
                LedgerMediaRecord(
                    uuid = item.uuid,
                    originalFilename = item.originalFilename,
                    mimeType = item.mimeType,
                    captureTimestamp = item.captureTimestamp,
                    importedAt = item.importedAt,
                    originalSizeBytes = item.originalSizeBytes,
                    encryptedSizeBytes = item.encryptedSizeBytes,
                    thumbSizeBytes = item.thumbSizeBytes,
                    dedupId = item.dedupId,
                    blobSha256 = item.blobSha256,
                    isVideo = item.isVideo,
                    durationMs = item.durationMs,
                    width = item.width,
                    height = item.height,
                    pcSynced = item.pcSynced,
                    hfSynced = item.hfSynced
                )
            }
            val jsonBytes = gitHubClient.encodeLedgerJson(VaultLedgerDocument(items = records))
            val encryptedManifest = VaultCrypto.encryptBytesToMxd(jsonBytes, masterKey)
            storageManager.manifestCacheFile().writeBytes(encryptedManifest)
        } finally {
            VaultCrypto.secureZero(masterKey)
        }
    }

    suspend fun runHybridSync(
        forceCloudFallback: Boolean = false,
        onProgress: (String, Int, Int) -> Unit = { _, _, _ -> }
    ): Result<HybridSyncSummary> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            _isSyncing.value = true
            _syncStatusMessage.value = "Scanning vault & watched folders..."
            try {
                if (sessionManager.isUnlocked.value && prefs.watchedFolderUri.isNotBlank()) {
                    val scanned = mediaImporter.scanWatchedSafFolder()
                    if (scanned > 0) {
                        vaultDao.insertLog(
                            SyncLogEntity(
                                target = "LOCAL",
                                message = "Folder watcher imported $scanned new encrypted items"
                            )
                        )
                    }
                }

                val settings = prefs.snapshot()
                flushPendingPcDeletions(settings)
                var pcDedupSkipped = 0
                var pcUploaded = 0
                var pcChecked = 0
                var hfUploaded = 0
                var hfSkipped = 0
                var ledgerUpdated = false
                var pcReachable = false

                // 1. Primary Target: Windows PC (D:\MAXXENDATA)
                if (settings.isPcConfigured) {
                    val pendingPc = vaultDao.getPendingPcSync()
                    pcChecked = pendingPc.size
                    if (pendingPc.isNotEmpty()) {
                        _syncStatusMessage.value = "Checking PC dedup (${pendingPc.size} items)..."
                        val dedupResult = pcClient.checkDedup(
                            baseUrl = settings.pcServerUrl,
                            authToken = settings.pcAuthToken,
                            dedupIds = pendingPc.map { it.dedupId }
                        )
                        if (dedupResult.isSuccess) {
                            pcReachable = true
                            prefs.lastPcReachableAt = System.currentTimeMillis()
                            prefs.lastPcFailedAt = 0L

                            val existingDedup = dedupResult.getOrThrow()
                            val toUpload = mutableListOf<MediaItemEntity>()
                            pendingPc.forEach { item ->
                                if (existingDedup.contains(item.dedupId)) {
                                    vaultDao.markPcSynced(item.uuid)
                                    pcDedupSkipped++
                                } else {
                                    toUpload.add(item)
                                }
                            }

                            if (pcDedupSkipped > 0) {
                                vaultDao.insertLog(
                                    SyncLogEntity(
                                        target = "PC",
                                        message = "Dedup skipped $pcDedupSkipped already-backed-up items on D:\\MAXXENDATA"
                                    )
                                )
                            }

                            toUpload.forEachIndexed { idx, item ->
                                _syncStatusMessage.value = "PC upload (${idx + 1}/${toUpload.size}): ${item.originalFilename}"
                                onProgress(_syncStatusMessage.value, idx, toUpload.size)
                                val mxdFile = storageManager.blobFile(item.uuid)
                                val thumbFile = storageManager.thumbFile(item.uuid)
                                val uploadRes = pcClient.uploadMxdResumable(
                                    baseUrl = settings.pcServerUrl,
                                    authToken = settings.pcAuthToken,
                                    item = item,
                                    mxdFile = mxdFile,
                                    thumbFile = thumbFile
                                ) { pct ->
                                    // Non-blocking progress update (avoids stalling IO threads)
                                    bgScope.launch {
                                        vaultDao.updateUploadProgress(item.uuid, pct)
                                    }
                                }
                                if (uploadRes.isSuccess) {
                                    vaultDao.markPcSynced(item.uuid)
                                    pcUploaded++
                                } else {
                                    val err = uploadRes.exceptionOrNull()?.message ?: "PC upload error"
                                    vaultDao.updateSyncError(item.uuid, err)
                                    vaultDao.insertLog(
                                        SyncLogEntity(target = "PC", message = "Upload failed for ${item.originalFilename}: $err", isError = true)
                                    )
                                }
                            }
                        } else {
                            val now = System.currentTimeMillis()
                            if (prefs.lastPcFailedAt == 0L) {
                                prefs.lastPcFailedAt = now
                            }
                            val err = dedupResult.exceptionOrNull()?.message ?: "PC unreachable"
                            vaultDao.insertLog(
                                SyncLogEntity(target = "PC", message = "PC unreachable: $err", isError = true)
                            )
                        }
                    } else {
                        // Ping health to keep reachability state current
                        if (pcClient.pingHealth(settings.pcServerUrl, settings.pcAuthToken).isSuccess) {
                            pcReachable = true
                            prefs.lastPcReachableAt = System.currentTimeMillis()
                            prefs.lastPcFailedAt = 0L
                        } else if (prefs.lastPcFailedAt == 0L) {
                            prefs.lastPcFailedAt = System.currentTimeMillis()
                        }
                    }
                }

                // 2. Fallback Cloud Target: Private Hugging Face Storage Bucket
                val offlineElapsedMs = if (prefs.lastPcFailedAt > 0L) {
                    System.currentTimeMillis() - prefs.lastPcFailedAt
                } else 0L
                val thresholdMs = settings.pcOfflineThresholdMinutes.toLong() * 60_000L
                val shouldRunHf = settings.isHfConfigured && (
                    settings.instantCloudBackup ||
                        forceCloudFallback ||
                        !settings.isPcConfigured ||
                        (!pcReachable && offlineElapsedMs >= thresholdMs)
                    )

                if (shouldRunHf) {
                    val hfCfg = HfS3Config(
                        endpoint = settings.hfEndpoint,
                        bucket = settings.hfBucket,
                        prefix = settings.hfPrefix,
                        region = settings.hfRegion,
                        accessKey = settings.hfAccessKey,
                        secretKey = settings.hfSecretKey
                    )
                    val pendingHf = vaultDao.getPendingHfSync()
                    pendingHf.forEachIndexed { idx, item ->
                        _syncStatusMessage.value = "HF Bucket (${idx + 1}/${pendingHf.size}): ${item.originalFilename}"
                        onProgress(_syncStatusMessage.value, idx, pendingHf.size)
                        val blobKey = hfCfg.blobKey(item.dedupId)
                        val headRes = hfClient.headObject(hfCfg, blobKey)
                        if (headRes.getOrNull() == true) {
                            vaultDao.markHfSynced(item.uuid)
                            hfSkipped++
                        } else {
                            val blobFile = storageManager.blobFile(item.uuid)
                            val putRes = hfClient.putObjectFile(hfCfg, blobKey, blobFile) { pct ->
                                bgScope.launch {
                                    vaultDao.updateUploadProgress(item.uuid, pct)
                                }
                            }
                            if (putRes.isSuccess) {
                                val thumbFile = storageManager.thumbFile(item.uuid)
                                if (thumbFile.exists()) {
                                    hfClient.putObjectFile(hfCfg, hfCfg.thumbKey(item.dedupId), thumbFile) {}
                                }
                                vaultDao.markHfSynced(item.uuid)
                                hfUploaded++
                            } else {
                                val err = putRes.exceptionOrNull()?.message ?: "HF upload error"
                                vaultDao.updateSyncError(item.uuid, err)
                                vaultDao.insertLog(
                                    SyncLogEntity(target = "HF", message = "HF upload failed for ${item.originalFilename}: $err", isError = true)
                                )
                            }
                        }
                    }
                    if (hfUploaded > 0 || hfSkipped > 0) {
                        vaultDao.insertLog(
                            SyncLogEntity(
                                target = "HF",
                                message = "HF Bucket synced $hfUploaded uploaded, $hfSkipped dedup-skipped"
                            )
                        )
                    }
                }

                vaultDao.trimOldLogs()
                val edgePushed = syncPhoneMetadataToEdgeInternal(settings)
                val pulledCount = syncRemoteTimelineToPhoneInternal().getOrDefault(0)
                syncCustomizationProfileInternal()
                val summaryMsg = buildString {
                    append("PC: $pcUploaded up, $pcDedupSkipped dedup")
                    if (shouldRunHf) append(" • HF: $hfUploaded up")
                    if (edgePushed > 0) append(" • Edge: $edgePushed meta")
                    if (pulledCount > 0) append(" • +$pulledCount pulled")
                }
                _syncStatusMessage.value = summaryMsg
                Result.success(
                    HybridSyncSummary(
                        pcChecked = pcChecked,
                        pcDedupSkipped = pcDedupSkipped,
                        pcUploaded = pcUploaded,
                        hfUploaded = hfUploaded,
                        hfSkipped = hfSkipped,
                        ledgerUpdated = false,
                        fallbackTriggered = shouldRunHf && !pcReachable,
                        message = summaryMsg
                    )
                )
            } catch (t: Throwable) {
                _syncStatusMessage.value = t.message ?: "Sync failed"
                Result.failure(t)
            } finally {
                _isSyncing.value = false
            }
        }
    }

    suspend fun restoreFromGithubLedger(): Result<Int> = withContext(Dispatchers.IO) {
        val masterKey = sessionManager.getMasterKeyCopy()
            ?: return@withContext Result.failure(IllegalStateException("Unlock vault with Master Passphrase first"))
        try {
            val settings = prefs.snapshot()
            require(settings.isGithubConfigured) { "Configure GitHub repo and PAT first" }

            val ghCfg = GitHubLedgerConfig(
                owner = settings.githubOwner,
                repo = settings.githubRepo,
                branch = settings.githubBranch,
                manifestPath = settings.githubManifestPath,
                pat = settings.githubPat
            )
            val (encryptedBytes, _) = gitHubClient.fetchEncryptedManifest(ghCfg).getOrThrow()
            val plainJsonBytes = VaultCrypto.decryptMxdToBytes(encryptedBytes, masterKey)
            val doc = gitHubClient.decodeLedgerJson(plainJsonBytes)
                ?: error("Corrupted manifest.enc ledger document")

            val restoredEntities = doc.items.map { rec ->
                val localExists = storageManager.blobFile(rec.uuid).exists()
                MediaItemEntity(
                    uuid = rec.uuid,
                    originalFilename = rec.originalFilename,
                    mimeType = rec.mimeType,
                    captureTimestamp = rec.captureTimestamp,
                    importedAt = rec.importedAt,
                    originalSizeBytes = rec.originalSizeBytes,
                    encryptedSizeBytes = rec.encryptedSizeBytes,
                    thumbSizeBytes = rec.thumbSizeBytes,
                    dedupId = rec.dedupId,
                    blobSha256 = rec.blobSha256,
                    sourceUri = null,
                    isVideo = rec.isVideo,
                    durationMs = rec.durationMs,
                    width = rec.width,
                    height = rec.height,
                    localStored = localExists,
                    pcSynced = rec.pcSynced,
                    hfSynced = rec.hfSynced,
                    githubLedgerSynced = true,
                    localOriginalDeleted = true
                )
            }
            vaultDao.upsertAll(restoredEntities)
            storageManager.manifestCacheFile().writeBytes(encryptedBytes)
            prefs.lastLedgerSyncAt = System.currentTimeMillis()
            vaultDao.insertLog(
                SyncLogEntity(
                    target = "GITHUB",
                    message = "Restored ${restoredEntities.size} items from GitHub manifest.enc"
                )
            )
            Result.success(restoredEntities.size)
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            VaultCrypto.secureZero(masterKey)
        }
    }

    suspend fun syncRemoteTimelineToPhone(): Result<Int> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            syncRemoteTimelineToPhoneInternal()
        }
    }

    private data class RemoteSyncCandidate(
        val item: com.example.data.network.CompanionTimelineItem,
        val authoritativeMetadata: Boolean
    )

    private fun isGenericPlaceholderFilename(name: String): Boolean =
        Regex("^(IMG|VID)_[0-9a-f]{12}\\..+$", RegexOption.IGNORE_CASE).matches(name.trim())

    private fun sniffedExtensionForMime(mimeType: String, isVideo: Boolean): String = when (mimeType.lowercase()) {
        "video/mp4" -> "mp4"
        "video/quicktime" -> "mov"
        "video/webm" -> "webm"
        "video/x-matroska" -> "mkv"
        "video/3gpp" -> "3gp"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/heic", "image/heif" -> "heic"
        "image/avif" -> "avif"
        "image/jpeg" -> "jpg"
        else -> if (isVideo) "mp4" else "jpg"
    }

    private suspend fun repairItemTypeIfNeeded(
        item: MediaItemEntity,
        sniffed: com.example.crypto.SniffedMediaInfo
    ): MediaItemEntity {
        if (sniffed.mimeType == "application/octet-stream") return item
        val needsTypeFix = item.isVideo != sniffed.isVideo ||
            item.mimeType == "application/octet-stream" ||
            (sniffed.isVideo && !item.mimeType.startsWith("video/"))
        if (!needsTypeFix) return item

        val nextName = if (isGenericPlaceholderFilename(item.originalFilename) || sniffed.isVideo != item.isVideo) {
            val base = item.originalFilename.substringBeforeLast('.')
            if (isGenericPlaceholderFilename(item.originalFilename)) {
                "${if (sniffed.isVideo) "VID" else "IMG"}_${item.dedupId.take(12)}.${sniffed.ext}"
            } else {
                "$base.${sniffed.ext}"
            }
        } else {
            item.originalFilename
        }

        val repaired = item.copy(
            isVideo = sniffed.isVideo,
            mimeType = sniffed.mimeType,
            originalFilename = nextName
        )
        vaultDao.upsertMedia(repaired)
        return repaired
    }

    private suspend fun flushPendingPcDeletions(settings: VaultSettingsSnapshot): Boolean {
        val pending = prefs.getPendingPcDeletions().toList()
        if (pending.isEmpty() || !settings.isPcConfigured) return false
        val res = pcClient.deleteCompanionMediaBatch(
            baseUrl = settings.pcServerUrl,
            authToken = settings.pcAuthToken,
            dedupIds = pending,
            alsoDeleteHf = settings.isHfConfigured
        )
        return if (res.isSuccess) {
            prefs.removePendingPcDeletions(pending)
            true
        } else {
            false
        }
    }

    /**
     * Deletes one or more items across ALL 3 vault layers:
     * 1. Phone Vault (/storages/blobs, /storages/thumbs, thumbnail cache, Room DB)
     * 2. Hugging Face S3 Bucket (blobs/<dedupId>.mxd & thumbs/<dedupId>.thumb.mxd)
     * 3. Windows PC Vault D:\MAXXENDATA (immediate if reachable, or queued until next PC sync)
     */
    suspend fun deleteMediaEverywhere(items: List<MediaItemEntity>): Result<DeleteEverywhereResult> =
        syncMutex.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    val requestedDedupIds = items
                        .map { it.dedupId.trim().lowercase() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                    val allMatchingEntities = buildList {
                        val seenUuids = mutableSetOf<String>()
                        items.forEach { entity ->
                            if (seenUuids.add(entity.uuid)) add(entity)
                        }
                        requestedDedupIds.forEach { dId ->
                            vaultDao.getAllByDedupId(dId).forEach { entity ->
                                if (seenUuids.add(entity.uuid)) add(entity)
                            }
                        }
                    }

                    // Record tombstones & offline PC queue BEFORE deleting files so a mid-flight failure never resurrects
                    prefs.addDeletedTombstones(requestedDedupIds)
                    prefs.addPendingPcDeletions(requestedDedupIds)

                    allMatchingEntities.forEach { entity ->
                        VaultCrypto.secureWipeFile(storageManager.blobFile(entity.uuid))
                        VaultCrypto.secureWipeFile(storageManager.thumbFile(entity.uuid))
                        if (!entity.dedupId.equals(entity.uuid, ignoreCase = true)) {
                            VaultCrypto.secureWipeFile(storageManager.blobFile(entity.dedupId))
                            VaultCrypto.secureWipeFile(storageManager.thumbFile(entity.dedupId))
                        }
                        sessionManager.removeCachedThumbnail(entity.uuid)
                        vaultDao.deleteByUuid(entity.uuid)
                    }
                    requestedDedupIds.forEach { vaultDao.deleteByDedupId(it) }

                    val settings = prefs.snapshot()
                    var hfDeletedCount = 0
                    val hfErrors = mutableListOf<String>()
                    if (settings.isHfConfigured && requestedDedupIds.isNotEmpty()) {
                        val hfCfg = HfS3Config(
                            endpoint = settings.hfEndpoint,
                            bucket = settings.hfBucket,
                            prefix = settings.hfPrefix,
                            region = settings.hfRegion,
                            accessKey = settings.hfAccessKey,
                            secretKey = settings.hfSecretKey
                        )
                        val deleteSemaphore = Semaphore(6)
                        val hfResults = coroutineScope {
                            requestedDedupIds.map { dId ->
                                async {
                                    deleteSemaphore.withPermit {
                                        dId to hfClient.deleteVaultMedia(hfCfg, dId)
                                    }
                                }
                            }.awaitAll()
                        }
                        hfResults.forEach { (dId, res) ->
                            if (res.isSuccess) {
                                hfDeletedCount++
                            } else {
                                hfErrors.add("${dId.take(12)}: ${res.exceptionOrNull()?.message ?: "HF delete failed"}")
                            }
                        }
                    }

                    val pcDeleted = flushPendingPcDeletions(settings)
                    if (settings.isEdgeConfigured && requestedDedupIds.isNotEmpty()) {
                        pcClient.deleteCompanionMediaBatch(
                            baseUrl = settings.edgeServerUrl,
                            authToken = settings.edgeAuthToken,
                            dedupIds = requestedDedupIds,
                            alsoDeleteHf = false
                        )
                    }
                    val pcQueuedOffline = settings.isPcConfigured && !pcDeleted
                    runCatching { rebuildLocalEncryptedManifestCache() }

                    val count = maxOf(allMatchingEntities.size, requestedDedupIds.size)
                    val summary = buildString {
                        append("Deleted $count item(s) from Phone")
                        if (pcDeleted) append(", PC D:\\")
                        else if (pcQueuedOffline) append(" (PC queued offline)")
                        if (settings.isHfConfigured) {
                            if (hfErrors.isEmpty()) append(" & HF Bucket")
                            else append(" • ${hfErrors.size} HF delete error(s)")
                        }
                    }
                    vaultDao.insertLog(
                        SyncLogEntity(
                            target = "DELETE",
                            message = summary,
                            isError = hfErrors.isNotEmpty()
                        )
                    )

                    DeleteEverywhereResult(
                        deletedLocalCount = count,
                        pcDeleted = pcDeleted,
                        pcQueuedOffline = pcQueuedOffline,
                        hfDeletedCount = hfDeletedCount,
                        hfErrors = hfErrors,
                        message = summary
                    )
                }
            }
        }

    private fun entityToCompanionItem(entity: MediaItemEntity): CompanionTimelineItem {
        val tags = entity.aiTagsList()
        val box = if (entity.subjectBoxJson.isNotBlank()) {
            runCatching {
                val arr = JSONArray(entity.subjectBoxJson)
                if (arr.length() == 4) List(4) { i -> arr.getDouble(i).toFloat() } else null
            }.getOrNull()
        } else null
        return CompanionTimelineItem(
            uuid = entity.uuid,
            originalFilename = entity.originalFilename,
            mimeType = entity.mimeType,
            captureTimestamp = entity.captureTimestamp,
            importedAt = entity.importedAt,
            originalSizeBytes = entity.originalSizeBytes,
            encryptedSizeBytes = entity.encryptedSizeBytes,
            thumbSizeBytes = entity.thumbSizeBytes,
            dedupId = entity.dedupId,
            blobSha256 = entity.blobSha256,
            isVideo = entity.isVideo,
            durationMs = entity.durationMs,
            width = entity.width,
            height = entity.height,
            pcSynced = entity.pcSynced,
            hfSynced = entity.hfSynced,
            latitude = entity.latitude,
            longitude = entity.longitude,
            placeName = entity.placeName,
            cameraModel = entity.cameraModel,
            subSecTimeMs = entity.subSecTimeMs,
            burstGroupId = entity.burstGroupId,
            aiTags = tags,
            aiCaption = entity.aiCaption,
            aiCategory = entity.aiCategory,
            aestheticScore = entity.aestheticScore,
            highlightStartMs = entity.highlightStartMs,
            highlightEndMs = entity.highlightEndMs,
            is3DCapable = entity.is3DCapable,
            subjectBox = box,
            aiIndexedAt = entity.aiIndexedAt
        )
    }

    @Volatile
    private var lastEdgeMetaSyncAt: Long = 0L

    private suspend fun syncPhoneMetadataToEdgeInternal(settings: VaultSettingsSnapshot): Int {
        if (!settings.isEdgeConfigured) return 0
        return runCatching {
            val since = lastEdgeMetaSyncAt
            val allLocal = vaultDao.getAllMediaOnce()
            val changed = if (since <= 0L) {
                allLocal
            } else {
                allLocal.filter {
                    it.importedAt >= since || (it.aiIndexedAt ?: 0L) >= since
                }
            }
            val now = System.currentTimeMillis()
            val pushed = if (changed.isNotEmpty()) {
                pcClient.pushCompanionItemsUpsert(
                    baseUrl = settings.edgeServerUrl,
                    authToken = settings.edgeAuthToken,
                    items = changed.map { entityToCompanionItem(it) }
                ).getOrDefault(0)
            } else 0
            lastEdgeMetaSyncAt = now
            pushed
        }.getOrDefault(0)
    }

    private suspend fun syncRemoteTimelineToPhoneInternal(): Result<Int> {
        return runCatching {
            val settings = prefs.snapshot()
            flushPendingPcDeletions(settings)
            var sourceLabel = ""

            var pcPayload: com.example.data.network.CompanionTimelineResponse? = null
            // Tier 1: Windows PC (LAN / Tailscale) — skip instantly if circuit breaker is open
            if (settings.isPcConfigured && !isPcCircuitOpen()) {
                if (settings.aiApiKey.isBlank()) {
                    pcClient.fetchAiConfig(settings.pcServerUrl, settings.pcAuthToken).getOrNull()?.let { remoteAi ->
                        prefs.aiEnabled = remoteAi.aiEnabled
                        if (remoteAi.aiApiBaseUrl.isNotBlank()) prefs.aiApiBaseUrl = remoteAi.aiApiBaseUrl
                        if (remoteAi.aiModel.isNotBlank()) prefs.aiModel = remoteAi.aiModel
                        if (remoteAi.aiApiKey.isNotBlank()) prefs.aiApiKey = remoteAi.aiApiKey
                    }
                }
                pcPayload = pcClient.fetchCompanionTimelinePayload(settings.pcServerUrl, settings.pcAuthToken).getOrNull()
                if (pcPayload != null) {
                    markPcReachable()
                    sourceLabel = "PC D:\\"
                } else {
                    markPcUnreachable()
                }
            }
            // Tier 2: Cloudflare Edge D1 (permanent free global edge fallback)
            if (pcPayload == null && settings.isEdgeConfigured) {
                pcPayload = pcClient.fetchCompanionTimelinePayload(settings.edgeServerUrl, settings.edgeAuthToken).getOrNull()
                if (pcPayload != null) {
                    sourceLabel = "Cloudflare Edge"
                }
            }
            // Tier 3: Render Backup server (kept warm every 5 min by Cloudflare Cron)
            if (pcPayload == null && settings.isRenderConfigured) {
                val token = settings.edgeAuthToken.ifBlank { settings.pcAuthToken }
                pcPayload = pcClient.fetchCompanionTimelinePayload(settings.renderBackupUrl, token).getOrNull()
                if (pcPayload != null) {
                    sourceLabel = "Render Backup"
                }
            }
            val pcItems = pcPayload?.items

            val tombstones = (prefs.getDeletedTombstones() +
                (pcPayload?.deletedDedupIds?.map { it.trim().lowercase() }.orEmpty())).toSet()
            if (!pcPayload?.deletedDedupIds.isNullOrEmpty()) {
                prefs.addDeletedTombstones(pcPayload!!.deletedDedupIds)
            }

            val pcDedupSet = pcItems?.map { it.dedupId.trim().lowercase() }?.toSet()
            val existingItems = vaultDao.getAllMediaOnce()
            var removedCount = 0
            for (local in existingItems) {
                val cleanDedup = local.dedupId.trim().lowercase()
                val tombstoned = cleanDedup in tombstones
                // If PC replied cleanly with its full active timeline (or tombstones) and an item previously
                // known to live on PC (pcSynced == true) is no longer there, mirror the deletion on Phone.
                val missingFromAuthoritativePc = pcDedupSet != null &&
                    (pcDedupSet.isNotEmpty() || tombstones.isNotEmpty()) &&
                    local.pcSynced &&
                    cleanDedup !in pcDedupSet
                if (tombstoned || missingFromAuthoritativePc) {
                    VaultCrypto.secureWipeFile(storageManager.blobFile(local.uuid))
                    VaultCrypto.secureWipeFile(storageManager.thumbFile(local.uuid))
                    sessionManager.removeCachedThumbnail(local.uuid)
                    vaultDao.deleteByUuid(local.uuid)
                    removedCount++
                }
            }

            val survivingExisting = if (removedCount > 0) vaultDao.getAllMediaOnce() else existingItems
            val existingByDedup = survivingExisting.associateBy { it.dedupId.lowercase() }

            val remoteList: List<RemoteSyncCandidate> = if (!pcItems.isNullOrEmpty() || (pcItems != null && tombstones.isNotEmpty())) {
                if (sourceLabel.isBlank()) sourceLabel = "PC D:\\"
                pcItems
                    .filter { it.dedupId.trim().lowercase() !in tombstones }
                    .map { RemoteSyncCandidate(item = it, authoritativeMetadata = true) }
            } else if (settings.isHfConfigured) {
                sourceLabel = "HF Bucket"
                val hfCfg = HfS3Config(
                    endpoint = settings.hfEndpoint,
                    bucket = settings.hfBucket,
                    prefix = settings.hfPrefix,
                    region = settings.hfRegion,
                    accessKey = settings.hfAccessKey,
                    secretKey = settings.hfSecretKey
                )
                val hfEntries = hfClient.listVaultEntries(hfCfg).getOrThrow()
                    .filter { it.dedupId.trim().lowercase() !in tombstones }
                val masterKey = sessionManager.getMasterKeyCopy()
                try {
                    val peekSemaphore = Semaphore(10)
                    coroutineScope {
                        hfEntries.map { entry ->
                            async {
                                val key = entry.dedupId.trim().lowercase()
                                val existing = existingByDedup[key]
                                val needsPeek = existing == null ||
                                    (!existing.isVideo && isGenericPlaceholderFilename(existing.originalFilename)) ||
                                    existing.mimeType == "application/octet-stream"

                                var sniffed: com.example.crypto.SniffedMediaInfo? = null
                                if (needsPeek && masterKey != null) {
                                    peekSemaphore.withPermit {
                                        val prefixBytes = hfClient
                                            .peekObjectPrefix(hfCfg, hfCfg.blobKey(entry.dedupId), 96)
                                            .getOrNull()
                                        if (prefixBytes != null) {
                                            val candidate = VaultCrypto.peekMxdHeaderFromBytes(prefixBytes, masterKey)
                                            if (candidate.mimeType != "application/octet-stream") {
                                                sniffed = candidate
                                            }
                                        }
                                    }
                                }

                                val isVideo = sniffed?.isVideo ?: existing?.isVideo ?: false
                                val ext = sniffed?.ext ?: if (isVideo) "mp4" else "jpg"
                                val mimeType = sniffed?.mimeType ?: if (isVideo) "video/mp4" else "image/jpeg"
                                val prefixTag = if (isVideo) "VID" else "IMG"

                                RemoteSyncCandidate(
                                    item = com.example.data.network.CompanionTimelineItem(
                                        uuid = entry.dedupId,
                                        originalFilename = "${prefixTag}_${entry.dedupId.take(12)}.$ext",
                                        mimeType = mimeType,
                                        captureTimestamp = entry.lastModifiedMs,
                                        importedAt = entry.lastModifiedMs,
                                        originalSizeBytes = (entry.blobSize - 32L).coerceAtLeast(0L),
                                        encryptedSizeBytes = entry.blobSize,
                                        thumbSizeBytes = 0L,
                                        dedupId = entry.dedupId,
                                        blobSha256 = "",
                                        isVideo = isVideo,
                                        durationMs = 0L,
                                        width = 0,
                                        height = 0,
                                        pcSynced = false,
                                        hfSynced = true
                                    ),
                                    authoritativeMetadata = sniffed != null
                                )
                            }
                        }.awaitAll()
                    }
                } finally {
                    VaultCrypto.secureZero(masterKey)
                }
            } else {
                emptyList()
            }

            if (remoteList.isEmpty()) {
                if (removedCount > 0) {
                    vaultDao.insertLog(
                        SyncLogEntity(
                            target = if (sourceLabel == "HF Bucket") "HF" else "PC",
                            message = "Removed $removedCount item(s) deleted from vault"
                        )
                    )
                }
                return@runCatching removedCount
            }

            val toUpsert = mutableListOf<MediaItemEntity>()
            var addedCount = 0
            var repairedCount = 0

            for (candidate in remoteList) {
                val remote = candidate.item
                val key = remote.dedupId.trim().lowercase()
                if (key.isEmpty()) continue
                val existing = existingByDedup[key]
                if (existing != null) {
                    val merged = mergeRemoteTimelineEntity(existing, remote, candidate.authoritativeMetadata)
                    if (merged != null) {
                        if (merged.isVideo != existing.isVideo || merged.mimeType != existing.mimeType) {
                            repairedCount++
                        }
                        toUpsert.add(merged)
                    }
                } else {
                    val localExists = storageManager.blobFile(remote.uuid).exists()
                    toUpsert.add(
                        MediaItemEntity(
                            uuid = remote.uuid,
                            originalFilename = remote.originalFilename,
                            mimeType = remote.mimeType,
                            captureTimestamp = remote.captureTimestamp,
                            importedAt = remote.importedAt,
                            originalSizeBytes = remote.originalSizeBytes,
                            encryptedSizeBytes = remote.encryptedSizeBytes,
                            thumbSizeBytes = remote.thumbSizeBytes,
                            dedupId = key,
                            blobSha256 = remote.blobSha256,
                            sourceUri = null,
                            isVideo = remote.isVideo,
                            durationMs = remote.durationMs,
                            width = remote.width,
                            height = remote.height,
                            localStored = localExists,
                            pcSynced = remote.pcSynced,
                            hfSynced = remote.hfSynced,
                            githubLedgerSynced = false,
                            localOriginalDeleted = false,
                            latitude = remote.latitude,
                            longitude = remote.longitude,
                            placeName = remote.placeName,
                            cameraModel = remote.cameraModel,
                            subSecTimeMs = remote.subSecTimeMs,
                            burstGroupId = remote.burstGroupId,
                            aiTagsJson = JSONArray(remote.aiTags).toString(),
                            aiCaption = remote.aiCaption,
                            aiCategory = remote.aiCategory,
                            aestheticScore = remote.aestheticScore,
                            highlightStartMs = remote.highlightStartMs,
                            highlightEndMs = remote.highlightEndMs,
                            is3DCapable = remote.is3DCapable,
                            subjectBoxJson = remote.subjectBox?.let { JSONArray(it).toString() }.orEmpty(),
                            aiIndexedAt = remote.aiIndexedAt
                        )
                    )
                    addedCount++
                }
            }

            if (toUpsert.isNotEmpty()) {
                vaultDao.upsertAll(toUpsert)
            }
            if (addedCount > 0 || repairedCount > 0 || removedCount > 0) {
                vaultDao.insertLog(
                    SyncLogEntity(
                        target = if (sourceLabel == "HF Bucket") "HF" else "PC",
                        message = buildString {
                            val parts = mutableListOf<String>()
                            if (addedCount > 0) parts.add("Indexed $addedCount existing item(s) onto phone timeline from $sourceLabel")
                            if (repairedCount > 0) parts.add("Repaired media type for $repairedCount item(s)")
                            if (removedCount > 0) parts.add("Removed $removedCount deleted item(s)")
                            append(parts.joinToString(" • "))
                        }
                    )
                )
            }
            addedCount + repairedCount + removedCount
        }
    }

    suspend fun getOrFetchDecryptedThumbnail(item: MediaItemEntity): ImageBitmap? {
        sessionManager.getCachedThumbnail(item.uuid)?.let { return it }
        // Coalesce concurrent requests for the same tile so we never download/decrypt twice
        val existing = inFlightThumbs[item.uuid]
        if (existing != null && existing.isActive) {
            return existing.await()
        }
        val deferred = bgScope.async {
            try {
                loadDecryptedThumbnailInternal(item)
            } finally {
                inFlightThumbs.remove(item.uuid)
            }
        }
        val prev = inFlightThumbs.putIfAbsent(item.uuid, deferred)
        if (prev != null && prev.isActive) {
            deferred.cancel()
            return prev.await()
        }
        return deferred.await()
    }

    private suspend fun loadDecryptedThumbnailInternal(item: MediaItemEntity): ImageBitmap? =
        withContext(Dispatchers.IO) {
            sessionManager.getCachedThumbnail(item.uuid)?.let { return@withContext it }
            val masterKey = sessionManager.getMasterKeyCopy() ?: return@withContext null
            try {
                val thumbFile = storageManager.thumbFile(item.uuid)
                if (!thumbFile.exists() || thumbFile.length() == 0L) {
                    val settings = prefs.snapshot()
                    var fetched = false
                    if (item.pcSynced && settings.isPcConfigured && !isPcCircuitOpen()) {
                        val res = pcClient.downloadObject(
                            settings.pcServerUrl,
                            settings.pcAuthToken,
                            "api/thumbs/${item.dedupId}",
                            thumbFile
                        )
                        if (res.isSuccess && thumbFile.exists() && thumbFile.length() > 0L) {
                            markPcReachable()
                            fetched = true
                        } else if (res.isFailure) {
                            markPcUnreachable()
                        }
                    }
                    // Tier 2: Cloudflare Edge Cache (warm HTTP/2 encrypted thumb cache — way faster than direct HF S3)
                    if (!fetched && item.hfSynced && settings.isEdgeConfigured) {
                        val res = pcClient.downloadObject(
                            settings.edgeServerUrl,
                            settings.edgeAuthToken,
                            "api/thumbs/${item.dedupId}",
                            thumbFile
                        )
                        if (res.isSuccess && thumbFile.exists() && thumbFile.length() > 0L) {
                            fetched = true
                        }
                    }
                    if (!fetched && item.hfSynced && settings.isHfConfigured) {
                        val hfCfg = HfS3Config(
                            endpoint = settings.hfEndpoint,
                            bucket = settings.hfBucket,
                            prefix = settings.hfPrefix,
                            region = settings.hfRegion,
                            accessKey = settings.hfAccessKey,
                            secretKey = settings.hfSecretKey
                        )
                        hfClient.getObjectToFile(hfCfg, hfCfg.thumbKey(item.dedupId), thumbFile)
                    }
                }
                if (!thumbFile.exists() || thumbFile.length() == 0L) return@withContext null
                val encBytes = thumbFile.readBytes()
                val plainJpeg = VaultCrypto.decryptMxdToBytes(encBytes, masterKey)
                val bmp = BitmapFactory.decodeByteArray(plainJpeg, 0, plainJpeg.size)
                    ?: return@withContext null
                val imageBmp = bmp.asImageBitmap()
                sessionManager.putCachedThumbnail(item.uuid, imageBmp)
                imageBmp
            } catch (_: Throwable) {
                null
            } finally {
                VaultCrypto.secureZero(masterKey)
            }
        }

    suspend fun ensureBlobAvailableLocally(item: MediaItemEntity): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val blobFile = storageManager.blobFile(item.uuid)
                if (!blobFile.exists()) {
                    val settings = prefs.snapshot()
                    var downloaded = false
                    if (item.pcSynced && settings.isPcConfigured && !isPcCircuitOpen()) {
                        val res = pcClient.downloadObject(
                            settings.pcServerUrl,
                            settings.pcAuthToken,
                            "api/blobs/${item.dedupId}",
                            blobFile
                        )
                        if (res.isSuccess) {
                            markPcReachable()
                            downloaded = true
                        } else {
                            markPcUnreachable()
                        }
                    }
                    // Tier 2: Cloudflare Edge streaming proxy (warm HTTP/2)
                    if (!downloaded && item.hfSynced && settings.isEdgeConfigured) {
                        val res = pcClient.downloadObject(
                            settings.edgeServerUrl,
                            settings.edgeAuthToken,
                            "api/blobs/${item.dedupId}",
                            blobFile
                        )
                        if (res.isSuccess && blobFile.exists() && blobFile.length() > 0L) {
                            downloaded = true
                        }
                    }
                    if (!downloaded && item.hfSynced && settings.isHfConfigured) {
                        val hfCfg = HfS3Config(
                            endpoint = settings.hfEndpoint,
                            bucket = settings.hfBucket,
                            prefix = settings.hfPrefix,
                            region = settings.hfRegion,
                            accessKey = settings.hfAccessKey,
                            secretKey = settings.hfSecretKey
                        )
                        if (hfClient.getObjectToFile(hfCfg, hfCfg.blobKey(item.dedupId), blobFile).isSuccess) {
                            downloaded = true
                        }
                    }
                    check(downloaded && blobFile.exists()) {
                        "Blob unavailable locally and remote download failed"
                    }
                    val sha = VaultCrypto.computeStreamingSha256(blobFile)
                    vaultDao.markLocalRestored(item.uuid, blobFile.length(), sha)
                }

                // Auto-heal misclassified container types once the encrypted MXD1 file is on disk
                val masterKey = sessionManager.getMasterKeyCopy()
                if (masterKey != null) {
                    try {
                        val sniffed = VaultCrypto.sniffMxdFileHeader(blobFile, masterKey)
                        val latest = vaultDao.getByUuid(item.uuid) ?: item
                        repairItemTypeIfNeeded(latest, sniffed)
                    } finally {
                        VaultCrypto.secureZero(masterKey)
                    }
                }
                blobFile
            }
        }

    suspend fun decryptImageForViewer(item: MediaItemEntity): Result<ImageBitmap> =
        withContext(Dispatchers.IO) {
            val masterKey = sessionManager.getMasterKeyCopy()
                ?: return@withContext Result.failure(IllegalStateException("Vault locked"))
            val tempFile = storageManager.stagingFile("view_${item.uuid}.img")
            try {
                val blobFile = ensureBlobAvailableLocally(item).getOrThrow()
                VaultCrypto.decryptMxdFileToFile(blobFile, tempFile, masterKey)

                val sniffed = VaultCrypto.sniffDecryptedFileHeader(tempFile)
                if (sniffed.isVideo) {
                    val latest = vaultDao.getByUuid(item.uuid) ?: item
                    repairItemTypeIfNeeded(latest, sniffed)
                    return@withContext Result.failure(IllegalStateException("Detected video stream — switching to video player…"))
                }

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 2560 || bounds.outHeight / sample > 2560) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = BitmapFactory.decodeFile(tempFile.absolutePath, opts)
                    ?: error("Unable to decode decrypted image")
                Result.success(bmp.asImageBitmap())
            } catch (t: Throwable) {
                Result.failure(t)
            } finally {
                VaultCrypto.secureZero(masterKey)
                VaultCrypto.secureWipeFile(tempFile)
            }
        }

    suspend fun prepareDecryptedVideoTempFile(item: MediaItemEntity): Result<File> =
        withContext(Dispatchers.IO) {
            val masterKey = sessionManager.getMasterKeyCopy()
                ?: return@withContext Result.failure(IllegalStateException("Vault locked"))
            val rawExt = item.originalFilename.substringAfterLast('.', "").lowercase()
            val ext = if (rawExt in setOf("mp4", "m4v", "mov", "webm", "mkv", "3gp")) {
                rawExt
            } else {
                sniffedExtensionForMime(item.mimeType, isVideo = true)
            }
            val tempFile = storageManager.stagingFile("stream_${item.uuid}.$ext")
            try {
                val blobFile = ensureBlobAvailableLocally(item).getOrThrow()
                VaultCrypto.decryptMxdFileToFile(blobFile, tempFile, masterKey)
                Result.success(tempFile)
            } catch (t: Throwable) {
                VaultCrypto.secureWipeFile(tempFile)
                Result.failure(t)
            } finally {
                VaultCrypto.secureZero(masterKey)
            }
        }

    fun wipeStagingFile(file: File?) {
        VaultCrypto.secureWipeFile(file)
    }

    suspend fun getSafeFreeUpEligibleItems(): List<MediaItemEntity> =
        withContext(Dispatchers.IO) {
            // Strict remote-copy confirmation guard (PC + HF Bucket)
            vaultDao.getSafeFreeUpEligible().filter {
                it.pcSynced && it.hfSynced && !it.localOriginalDeleted
            }
        }

    data class FreeUpPreparation(
        val deletedSafCount: Int,
        val freedBytes: Long,
        val pendingMediaStoreDeleteIntent: IntentSender?,
        val pendingMediaStoreUuids: List<String>
    )

    suspend fun executeSafeFreeUpSpace(items: List<MediaItemEntity>): FreeUpPreparation =
        withContext(Dispatchers.IO) {
            val strictlyVerified = items.filter {
                it.pcSynced && it.hfSynced && !it.localOriginalDeleted && !it.sourceUri.isNullOrBlank()
            }
            var safDeleted = 0
            var freedBytes = 0L
            val mediaStoreUris = mutableListOf<Uri>()
            val mediaStoreUuids = mutableListOf<String>()

            strictlyVerified.forEach { item ->
                val uri = Uri.parse(item.sourceUri!!)
                if (DocumentsContract.isDocumentUri(context, uri)) {
                    val deleted = runCatching {
                        DocumentFile.fromSingleUri(context, uri)?.delete() == true
                    }.getOrDefault(false)
                    if (deleted) {
                        vaultDao.markOriginalDeleted(item.uuid)
                        safDeleted++
                        freedBytes += item.originalSizeBytes
                    }
                } else if (uri.authority == MediaStore.AUTHORITY) {
                    mediaStoreUris.add(uri)
                    mediaStoreUuids.add(item.uuid)
                }
            }

            if (safDeleted > 0) {
                vaultDao.insertLog(
                    SyncLogEntity(
                        target = "FREEUP",
                        message = "Safely removed $safDeleted verified camera copies (confirmed on PC D:\\ + HF Bucket)"
                    )
                )
            }

            val intentSender = if (mediaStoreUris.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                MediaStore.createDeleteRequest(context.contentResolver, mediaStoreUris).intentSender
            } else null

            FreeUpPreparation(
                deletedSafCount = safDeleted,
                freedBytes = freedBytes,
                pendingMediaStoreDeleteIntent = intentSender,
                pendingMediaStoreUuids = mediaStoreUuids
            )
        }

    suspend fun confirmMediaStoreOriginalsDeleted(uuids: List<String>) {
        withContext(Dispatchers.IO) {
            uuids.forEach { vaultDao.markOriginalDeleted(it) }
            if (uuids.isNotEmpty()) {
                vaultDao.insertLog(
                    SyncLogEntity(
                        target = "FREEUP",
                        message = "Safely freed ${uuids.size} Photo Picker originals verified across all 3 remote targets"
                    )
                )
            }
        }
    }

    suspend fun testPcConnection(): Result<String> {
        val url = prefs.pcServerUrl
        if (url.isBlank()) return Result.failure(IllegalArgumentException("PC Server URL is empty"))
        return pcClient.pingHealth(url, prefs.pcAuthToken)
    }

    suspend fun testEdgeConnection(): Result<String> {
        val url = prefs.edgeServerUrl
        if (url.isBlank()) return Result.failure(IllegalArgumentException("Edge URL is empty"))
        return pcClient.pingHealth(url, prefs.edgeAuthToken).map {
            "Connected to Cloudflare Edge D1 ($url)"
        }
    }

    suspend fun testHfConnection(): Result<String> {
        val s = prefs.snapshot()
        if (!s.isHfConfigured) return Result.failure(IllegalArgumentException("HF Bucket & keys required"))
        return hfClient.testConnection(
            HfS3Config(s.hfEndpoint, s.hfBucket, s.hfPrefix, s.hfRegion, s.hfAccessKey, s.hfSecretKey)
        )
    }

    suspend fun testGithubConnection(): Result<String> {
        val s = prefs.snapshot()
        if (!s.isGithubConfigured) return Result.failure(IllegalArgumentException("GitHub owner/repo/PAT required"))
        return gitHubClient.testConnection(
            GitHubLedgerConfig(s.githubOwner, s.githubRepo, s.githubBranch, s.githubManifestPath, s.githubPat)
        )
    }

    suspend fun syncCustomizationProfile(): Result<VaultCustomizationConfig> = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching { syncCustomizationProfileInternal() ?: prefs.getCustomizationConfig() }
        }
    }

    private suspend fun syncCustomizationProfileInternal(): VaultCustomizationConfig? {
        val settings = prefs.snapshot()
        if (!settings.isPcConfigured) return null
        val local = prefs.getCustomizationConfig()
        val remote = pcClient.fetchCustomizationProfile(settings.pcServerUrl, settings.pcAuthToken).getOrNull()
            ?: return local

        return if (remote.bundleJson.isNotBlank() && remote.updatedAt > local.updatedAt) {
            val parsed = prefs.parseCustomizationJson(remote.bundleJson)
            if (parsed != null) {
                prefs.saveCustomizationConfig(parsed.copy(updatedAt = remote.updatedAt))
            } else {
                local
            }
        } else if (local.updatedAt > remote.updatedAt) {
            pcClient.pushCustomizationProfile(
                baseUrl = settings.pcServerUrl,
                authToken = settings.pcAuthToken,
                updatedAt = local.updatedAt,
                bundleJson = prefs.exportFullBundleJson()
            )
            local
        } else {
            local
        }
    }

    fun getStorageBreakdown(): StorageBreakdown = storageManager.getStorageBreakdown()

    fun getSettingsSnapshot(): VaultSettingsSnapshot = prefs.snapshot()

    fun updateKdfParams(params: KdfParams) {
        prefs.kdfAlgorithm = params.algorithm
        prefs.saltHex = params.saltHex
        prefs.pbkdf2Iterations = params.pbkdf2Iterations
        prefs.argon2MemoryKiB = params.argon2MemoryKiB
        prefs.argon2Iterations = params.argon2Iterations
        prefs.argon2Parallelism = params.argon2Parallelism
    }

    fun getAiEndpointSettings(): AiEndpointSettings = AiEndpointSettings(
        enabled = prefs.aiEnabled,
        baseUrl = prefs.aiApiBaseUrl,
        apiKey = prefs.aiApiKey,
        model = prefs.aiModel
    )

    fun saveAiSettings(enabled: Boolean, baseUrl: String, model: String, apiKey: String) {
        prefs.aiEnabled = enabled
        prefs.aiApiBaseUrl = baseUrl
        prefs.aiModel = model
        if (apiKey.isNotBlank()) prefs.aiApiKey = apiKey
    }

    suspend fun testAiConnection(): Result<String> = aiClient.testConnection(getAiEndpointSettings())

    suspend fun expandAiSearch(query: String): List<String> {
        val known = vaultDao.getAllMediaOnce()
            .flatMap { it.aiTagsList() + listOf(it.aiCategory, it.placeName) }
            .filter { it.isNotBlank() }
            .distinct()
        return aiClient.expandNaturalSearch(getAiEndpointSettings(), query, known)
    }

    suspend fun directHighlightReel(
        items: List<MediaItemEntity>,
        titleHint: String = "",
        prompt: String = "",
        preferredTrackId: String? = null
    ): AiDirectorEdl = aiClient.directHighlightReel(
        cfg = getAiEndpointSettings(),
        items = items,
        titleHint = titleHint,
        prompt = prompt,
        preferredTrackId = preferredTrackId
    )

    /**
     * Decrypts already-stored local blobs once to heal missing EXIF shoot timestamps,
     * GPS -> offline city names, camera models, dimensions, video duration, and burst groups.
     */
    suspend fun backfillMetadataFromVault(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val masterKey = sessionManager.getMasterKeyCopy() ?: return@withContext (0 to 0)
        val updates = mutableListOf<MediaItemEntity>()
        val pcUpdates = mutableListOf<CompanionAiSyncUpdate>()
        var scanned = 0
        try {
            val all = vaultDao.getAllMediaOnce()
            for (item in all) {
                val needsMeta = item.placeName.isBlank() ||
                    item.cameraModel.isBlank() ||
                    item.width == 0 ||
                    item.height == 0 ||
                    (item.isVideo && item.durationMs == 0L) ||
                    kotlin.math.abs(item.captureTimestamp - item.importedAt) < 120_000L
                if (!needsMeta) continue
                val blobFile = storageManager.blobFile(item.uuid)
                if (!blobFile.exists()) continue

                scanned++
                val ext = if (item.isVideo) "mp4" else "jpg"
                val tmpFile = File(storageManager.stagingDir(), "meta_${item.uuid}.$ext").apply {
                    parentFile?.mkdirs()
                }
                try {
                    VaultCrypto.decryptMxdFileToFile(blobFile, tmpFile, masterKey)
                    val details = MediaMetadataExtractor.extractFromPlainFile(
                        tmpFile,
                        item.originalFilename,
                        item.isVideo
                    )
                    val nextTs = if (details.captureTimestamp != null && details.captureTimestamp < item.importedAt) {
                        details.captureTimestamp
                    } else item.captureTimestamp
                    val nextLat = details.latitude ?: item.latitude
                    val nextLon = details.longitude ?: item.longitude
                    val nextPlace = details.placeName.ifBlank {
                        item.placeName.ifBlank { OfflinePlaceResolver.resolveOfflinePlaceName(nextLat, nextLon) }
                    }
                    val nextCam = details.cameraModel.ifBlank { item.cameraModel }
                    val nextW = if (details.width > 0) details.width else item.width
                    val nextH = if (details.height > 0) details.height else item.height
                    val nextDur = if (details.durationMs > 0L) details.durationMs else item.durationMs
                    val nextSub = if (details.subSecTimeMs > 0) details.subSecTimeMs else item.subSecTimeMs

                    val updated = item.copy(
                        captureTimestamp = nextTs,
                        latitude = nextLat,
                        longitude = nextLon,
                        placeName = nextPlace,
                        cameraModel = nextCam,
                        width = nextW,
                        height = nextH,
                        durationMs = nextDur,
                        subSecTimeMs = nextSub
                    )
                    if (updated != item) {
                        updates.add(updated)
                        pcUpdates.add(
                            CompanionAiSyncUpdate(
                                dedupId = item.dedupId,
                                captureTimestamp = nextTs,
                                latitude = nextLat,
                                longitude = nextLon,
                                placeName = nextPlace,
                                cameraModel = nextCam
                            )
                        )
                    }
                } catch (_: Throwable) {
                    // ignore single item failure
                } finally {
                    VaultCrypto.secureWipeFile(tmpFile)
                }
            }
            if (updates.isNotEmpty()) vaultDao.upsertAll(updates)
            mediaImporter.recomputeBurstGroupsForRecentItems()
            val settings = prefs.snapshot()
            if (settings.isPcConfigured && pcUpdates.isNotEmpty()) {
                pcClient.pushAiUpdates(settings.pcServerUrl, settings.pcAuthToken, pcUpdates)
            }
            scanned to updates.size
        } finally {
            VaultCrypto.secureZero(masterKey)
        }
    }

    private fun decodeScaledJpeg(rawBytes: ByteArray, maxDim: Int = 384): ByteArray? {
        val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
        val ratio = maxDim.toFloat() / maxOf(bmp.width, bmp.height).coerceAtLeast(1)
        val scaled = if (ratio < 1f) {
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * ratio).toInt().coerceAtLeast(1),
                (bmp.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else bmp
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        if (scaled !== bmp) scaled.recycle()
        bmp.recycle()
        return baos.toByteArray()
    }

    private fun extractFramesForAi(item: MediaItemEntity, masterKey: ByteArray): List<Pair<Long, ByteArray>> {
        val thumbFile = storageManager.thumbFile(item.uuid)
        val blobFile = storageManager.blobFile(item.uuid)
        if (item.isVideo && blobFile.exists()) {
            val tmpVid = File(storageManager.stagingDir(), "ai_vid_${item.uuid}.mp4").apply {
                parentFile?.mkdirs()
            }
            val retriever = MediaMetadataRetriever()
            try {
                VaultCrypto.decryptMxdFileToFile(blobFile, tmpVid, masterKey)
                retriever.setDataSource(tmpVid.absolutePath)
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: item.durationMs.takeIf { it > 0L } ?: 8000L
                val fractions = if (durMs <= 3000L) listOf(0.2, 0.7) else listOf(0.12, 0.38, 0.62, 0.85)
                val frames = mutableListOf<Pair<Long, ByteArray>>()
                for (f in fractions) {
                    val tsUs = (durMs * f * 1000.0).toLong()
                    val frameBmp = retriever.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
                    val ratio = 384f / maxOf(frameBmp.width, frameBmp.height).coerceAtLeast(1)
                    val scaled = if (ratio < 1f) {
                        Bitmap.createScaledBitmap(
                            frameBmp,
                            (frameBmp.width * ratio).toInt().coerceAtLeast(1),
                            (frameBmp.height * ratio).toInt().coerceAtLeast(1),
                            true
                        )
                    } else frameBmp
                    val baos = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 78, baos)
                    if (scaled !== frameBmp) scaled.recycle()
                    frameBmp.recycle()
                    frames.add((tsUs / 1000L) to baos.toByteArray())
                }
                if (frames.isNotEmpty()) return frames
            } catch (_: Throwable) {
                // fallback to thumb below
            } finally {
                runCatching { retriever.release() }
                VaultCrypto.secureWipeFile(tmpVid)
            }
        }

        val srcFile = if (thumbFile.exists()) thumbFile else blobFile
        if (!srcFile.exists()) return emptyList()
        return runCatching {
            val plain = VaultCrypto.decryptMxdToBytes(srcFile.readBytes(), masterKey)
            val jpeg = decodeScaledJpeg(plain, 384) ?: return emptyList()
            listOf(0L to jpeg)
        }.getOrElse { emptyList() }
    }

    suspend fun indexSingleItemWithNemotron(uuid: String): Result<MediaItemEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val item = vaultDao.getByUuid(uuid) ?: error("Media item not found")
            val masterKey = sessionManager.getMasterKeyCopy() ?: error("Vault is locked")
            try {
                if (!storageManager.thumbFile(uuid).exists() && !storageManager.blobFile(uuid).exists()) {
                    ensureBlobAvailableLocally(item)
                }
                val frames = extractFramesForAi(item, masterKey)
                val analysis = aiClient.analyzeFrames(getAiEndpointSettings(), frames, item).getOrThrow()
                val now = System.currentTimeMillis()
                val mergedTags = (item.aiTagsList() + analysis.tags).distinct().take(12)
                val updated = item.copy(
                    aiTagsJson = JSONArray(mergedTags).toString(),
                    aiCaption = analysis.caption,
                    aiCategory = analysis.category,
                    aestheticScore = analysis.aestheticScore,
                    highlightStartMs = analysis.highlightStartMs,
                    highlightEndMs = analysis.highlightEndMs,
                    is3DCapable = analysis.is3DCapable,
                    subjectBoxJson = analysis.subjectBox?.let { JSONArray(it).toString() }.orEmpty(),
                    aiIndexedAt = now
                )
                vaultDao.upsertMedia(updated)
                val settings = prefs.snapshot()
                if (settings.isPcConfigured) {
                    pcClient.pushAiUpdates(
                        settings.pcServerUrl,
                        settings.pcAuthToken,
                        listOf(
                            CompanionAiSyncUpdate(
                                dedupId = updated.dedupId,
                                aiTags = mergedTags,
                                aiCaption = updated.aiCaption,
                                aiCategory = updated.aiCategory,
                                aestheticScore = updated.aestheticScore,
                                highlightStartMs = updated.highlightStartMs,
                                highlightEndMs = updated.highlightEndMs,
                                is3DCapable = updated.is3DCapable,
                                subjectBox = analysis.subjectBox,
                                aiIndexedAt = now
                            )
                        )
                    )
                }
                updated
            } finally {
                VaultCrypto.secureZero(masterKey)
            }
        }
    }

    suspend fun indexBatchWithNemotron(limit: Int = 10): Triple<Int, Int, List<String>> = withContext(Dispatchers.IO) {
        val unindexed = vaultDao.getAllMediaOnce().filter { it.aiIndexedAt == null }
        val targets = unindexed.take(limit)
        var indexed = 0
        val errors = mutableListOf<String>()
        for (item in targets) {
            val res = indexSingleItemWithNemotron(item.uuid)
            if (res.isSuccess) indexed++
            else errors.add("${item.originalFilename}: ${res.exceptionOrNull()?.message ?: "Failed"}")
        }
        val remaining = (unindexed.size - indexed).coerceAtLeast(0)
        Triple(indexed, remaining, errors)
    }

    companion object {
        private val GENERIC_PLACEHOLDER_REGEX = Regex("^(IMG|VID)_[0-9a-f]{12}\\..+$", RegexOption.IGNORE_CASE)

        internal fun isGenericPlaceholderName(name: String): Boolean =
            GENERIC_PLACEHOLDER_REGEX.matches(name.trim())

        internal fun mergeRemoteTimelineEntity(
            existing: MediaItemEntity,
            remote: com.example.data.network.CompanionTimelineItem,
            authoritativeMetadata: Boolean
        ): MediaItemEntity? {
            val nextPc = existing.pcSynced || remote.pcSynced
            val nextHf = existing.hfSynced || remote.hfSynced

            val remoteHasBetterType = authoritativeMetadata && (
                existing.isVideo != remote.isVideo ||
                    (existing.mimeType == "image/jpeg" && remote.mimeType != "image/jpeg") ||
                    existing.mimeType == "application/octet-stream"
                )
            val remoteHasBetterName = authoritativeMetadata &&
                !isGenericPlaceholderName(remote.originalFilename) &&
                isGenericPlaceholderName(existing.originalFilename)
            val filenameFixedForType = authoritativeMetadata &&
                existing.isVideo != remote.isVideo &&
                isGenericPlaceholderName(existing.originalFilename)

            val nextIsVideo = if (remoteHasBetterType) remote.isVideo else existing.isVideo
            val nextMime = if (remoteHasBetterType) remote.mimeType else existing.mimeType
            val nextFilename = when {
                remoteHasBetterName || filenameFixedForType -> remote.originalFilename
                remoteHasBetterType && isGenericPlaceholderName(existing.originalFilename) -> remote.originalFilename
                else -> existing.originalFilename
            }
            val nextBlobSha = if (existing.blobSha256.isBlank() && remote.blobSha256.isNotBlank()) {
                remote.blobSha256
            } else {
                existing.blobSha256
            }
            val nextOrigSize = if (existing.originalSizeBytes <= 0L && remote.originalSizeBytes > 0L) {
                remote.originalSizeBytes
            } else {
                existing.originalSizeBytes
            }
            val nextEncSize = if (existing.encryptedSizeBytes <= 0L && remote.encryptedSizeBytes > 0L) {
                remote.encryptedSizeBytes
            } else {
                existing.encryptedSizeBytes
            }
            val nextDuration = if (existing.durationMs == 0L && remote.durationMs > 0L) {
                remote.durationMs
            } else {
                existing.durationMs
            }
            val nextWidth = if (existing.width == 0 && remote.width > 0) remote.width else existing.width
            val nextHeight = if (existing.height == 0 && remote.height > 0) remote.height else existing.height
            val nextLat = existing.latitude ?: remote.latitude
            val nextLon = existing.longitude ?: remote.longitude
            val nextPlace = existing.placeName.ifBlank { remote.placeName }
            val nextCam = existing.cameraModel.ifBlank { remote.cameraModel }
            val nextBurst = remote.burstGroupId.ifBlank { existing.burstGroupId }
            val nextTagsJson = if (existing.aiTagsJson == "[]" && remote.aiTags.isNotEmpty()) {
                JSONArray(remote.aiTags).toString()
            } else existing.aiTagsJson
            val nextCaption = existing.aiCaption.ifBlank { remote.aiCaption }
            val nextCategory = existing.aiCategory.ifBlank { remote.aiCategory }
            val nextScore = if (existing.aiIndexedAt == null && remote.aiIndexedAt != null) {
                remote.aestheticScore
            } else existing.aestheticScore
            val nextHlStart = if (existing.highlightEndMs == 0L && remote.highlightEndMs > 0L) remote.highlightStartMs else existing.highlightStartMs
            val nextHlEnd = if (existing.highlightEndMs == 0L && remote.highlightEndMs > 0L) remote.highlightEndMs else existing.highlightEndMs
            val next3D = existing.is3DCapable || remote.is3DCapable
            val nextBoxJson = if (existing.subjectBoxJson.isBlank() && !remote.subjectBox.isNullOrEmpty()) {
                JSONArray(remote.subjectBox).toString()
            } else existing.subjectBoxJson
            val nextIndexedAt = existing.aiIndexedAt ?: remote.aiIndexedAt
            val nextCapTs = if (authoritativeMetadata && remote.captureTimestamp > 0L && remote.captureTimestamp < existing.captureTimestamp) {
                remote.captureTimestamp
            } else existing.captureTimestamp

            val changed = nextPc != existing.pcSynced ||
                nextHf != existing.hfSynced ||
                nextIsVideo != existing.isVideo ||
                nextMime != existing.mimeType ||
                nextFilename != existing.originalFilename ||
                nextBlobSha != existing.blobSha256 ||
                nextOrigSize != existing.originalSizeBytes ||
                nextEncSize != existing.encryptedSizeBytes ||
                nextDuration != existing.durationMs ||
                nextWidth != existing.width ||
                nextHeight != existing.height ||
                nextPlace != existing.placeName ||
                nextCam != existing.cameraModel ||
                nextBurst != existing.burstGroupId ||
                nextCaption != existing.aiCaption ||
                nextCategory != existing.aiCategory ||
                nextTagsJson != existing.aiTagsJson ||
                next3D != existing.is3DCapable ||
                nextIndexedAt != existing.aiIndexedAt ||
                nextCapTs != existing.captureTimestamp

            if (!changed) return null

            return existing.copy(
                originalFilename = nextFilename,
                mimeType = nextMime,
                captureTimestamp = nextCapTs,
                isVideo = nextIsVideo,
                originalSizeBytes = nextOrigSize,
                encryptedSizeBytes = nextEncSize,
                blobSha256 = nextBlobSha,
                durationMs = nextDuration,
                width = nextWidth,
                height = nextHeight,
                pcSynced = nextPc,
                hfSynced = nextHf,
                latitude = nextLat,
                longitude = nextLon,
                placeName = nextPlace,
                cameraModel = nextCam,
                burstGroupId = nextBurst,
                aiTagsJson = nextTagsJson,
                aiCaption = nextCaption,
                aiCategory = nextCategory,
                aestheticScore = nextScore,
                highlightStartMs = nextHlStart,
                highlightEndMs = nextHlEnd,
                is3DCapable = next3D,
                subjectBoxJson = nextBoxJson,
                aiIndexedAt = nextIndexedAt
            )
        }
    }
}
