package com.example.data.repository

import android.content.ContentResolver
import android.content.Context
import android.content.IntentSender
import android.graphics.BitmapFactory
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
import com.example.data.db.MediaItemEntity
import com.example.data.db.SyncLogEntity
import com.example.data.db.VaultDao
import com.example.data.network.GitHubLedgerClient
import com.example.data.network.GitHubLedgerConfig
import com.example.data.network.HfS3Config
import com.example.data.network.HuggingFaceS3Client
import com.example.data.network.LedgerMediaRecord
import com.example.data.network.PcVaultClient
import com.example.data.network.VaultLedgerDocument
import com.example.storage.EncryptedVaultPreferences
import com.example.storage.StorageBreakdown
import com.example.storage.VaultSettingsSnapshot
import com.example.storage.VaultStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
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
    private val gitHubClient: GitHubLedgerClient = GitHubLedgerClient()
) {

    private val syncMutex = Mutex()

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
                                    // Lightweight progress update
                                    kotlinx.coroutines.runBlocking {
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
                                kotlinx.coroutines.runBlocking {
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

                // 3. GitHub Ledger Sync (`manifest.enc`)
                if (settings.isGithubConfigured) {
                    if (sessionManager.isUnlocked.value) {
                        rebuildLocalEncryptedManifestCache()
                    }
                    val manifestFile = storageManager.manifestCacheFile()
                    val pendingLedger = vaultDao.getPendingGithubLedgerSync()
                    if (manifestFile.exists() && (pendingLedger.isNotEmpty() || pcUploaded > 0 || hfUploaded > 0)) {
                        _syncStatusMessage.value = "Updating GitHub manifest.enc ledger..."
                        val ghCfg = GitHubLedgerConfig(
                            owner = settings.githubOwner,
                            repo = settings.githubRepo,
                            branch = settings.githubBranch,
                            manifestPath = settings.githubManifestPath,
                            pat = settings.githubPat
                        )
                        val pushRes = gitHubClient.pushEncryptedManifest(ghCfg, manifestFile.readBytes())
                        if (pushRes.isSuccess) {
                            vaultDao.markAllGithubLedgerSynced()
                            prefs.lastLedgerSyncAt = System.currentTimeMillis()
                            ledgerUpdated = true
                            vaultDao.insertLog(
                                SyncLogEntity(target = "GITHUB", message = "Pushed encrypted manifest.enc to ${ghCfg.owner}/${ghCfg.repo}")
                            )
                        } else {
                            val err = pushRes.exceptionOrNull()?.message ?: "GitHub push failed"
                            vaultDao.insertLog(
                                SyncLogEntity(target = "GITHUB", message = err, isError = true)
                            )
                        }
                    }
                }

                vaultDao.trimOldLogs()
                val summaryMsg = buildString {
                    append("PC: $pcUploaded up, $pcDedupSkipped dedup")
                    if (shouldRunHf) append(" • HF: $hfUploaded up")
                    if (ledgerUpdated) append(" • GitHub OK")
                }
                _syncStatusMessage.value = summaryMsg
                Result.success(
                    HybridSyncSummary(
                        pcChecked = pcChecked,
                        pcDedupSkipped = pcDedupSkipped,
                        pcUploaded = pcUploaded,
                        hfUploaded = hfUploaded,
                        hfSkipped = hfSkipped,
                        ledgerUpdated = ledgerUpdated,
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

    suspend fun getOrFetchDecryptedThumbnail(item: MediaItemEntity): ImageBitmap? =
        withContext(Dispatchers.IO) {
            sessionManager.getCachedThumbnail(item.uuid)?.let { return@withContext it }
            val masterKey = sessionManager.getMasterKeyCopy() ?: return@withContext null
            try {
                val thumbFile = storageManager.thumbFile(item.uuid)
                if (!thumbFile.exists()) {
                    val settings = prefs.snapshot()
                    if (item.hfSynced && settings.isHfConfigured) {
                        val hfCfg = HfS3Config(
                            endpoint = settings.hfEndpoint,
                            bucket = settings.hfBucket,
                            prefix = settings.hfPrefix,
                            region = settings.hfRegion,
                            accessKey = settings.hfAccessKey,
                            secretKey = settings.hfSecretKey
                        )
                        hfClient.getObjectToFile(hfCfg, hfCfg.thumbKey(item.dedupId), thumbFile)
                    } else if (item.pcSynced && settings.isPcConfigured) {
                        pcClient.downloadObject(
                            settings.pcServerUrl,
                            settings.pcAuthToken,
                            "api/thumbs/${item.dedupId}",
                            thumbFile
                        )
                    }
                }
                if (!thumbFile.exists()) return@withContext null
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
                if (blobFile.exists()) return@runCatching blobFile

                val settings = prefs.snapshot()
                var downloaded = false
                if (item.hfSynced && settings.isHfConfigured) {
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
                if (!downloaded && item.pcSynced && settings.isPcConfigured) {
                    if (pcClient.downloadObject(
                            settings.pcServerUrl,
                            settings.pcAuthToken,
                            "api/blobs/${item.dedupId}",
                            blobFile
                        ).isSuccess
                    ) {
                        downloaded = true
                    }
                }
                check(downloaded && blobFile.exists()) {
                    "Blob unavailable locally and remote download failed"
                }
                val sha = VaultCrypto.computeStreamingSha256(blobFile)
                vaultDao.markLocalRestored(item.uuid, blobFile.length(), sha)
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
            val ext = item.originalFilename.substringAfterLast('.', "mp4")
                .takeIf { it.length in 2..5 } ?: "mp4"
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
            // Strict 3-target confirmation guard
            vaultDao.getSafeFreeUpEligible().filter {
                it.pcSynced && it.hfSynced && it.githubLedgerSynced && !it.localOriginalDeleted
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
                it.pcSynced && it.hfSynced && it.githubLedgerSynced && !it.localOriginalDeleted && !it.sourceUri.isNullOrBlank()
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
                        message = "Safely removed $safDeleted verified camera copies (confirmed on PC D:\\ + HF + GitHub)"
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
}
