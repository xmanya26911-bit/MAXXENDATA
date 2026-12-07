package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.crypto.VaultCrypto
import com.example.data.ai.MediaMetadataExtractor
import com.example.data.ai.OfflinePlaceResolver
import com.example.data.db.MediaItemEntity
import com.example.data.db.SyncLogEntity
import com.example.data.db.VaultDao
import com.example.storage.EncryptedVaultPreferences
import com.example.storage.VaultStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

sealed class ImportResult {
    data class Imported(val item: MediaItemEntity) : ImportResult()
    data class DuplicateSkipped(val existingUuid: String, val filename: String) : ImportResult()
    data class Failed(val reason: String) : ImportResult()
}

class MediaImporter(
    private val context: Context,
    private val vaultDao: VaultDao,
    private val storageManager: VaultStorageManager,
    private val prefs: EncryptedVaultPreferences,
    private val sessionManager: VaultSessionManager
) {

    suspend fun importUri(
        uri: Uri,
        filenameOverride: String? = null,
        mimeTypeOverride: String? = null,
        captureTimestampOverride: Long? = null,
        keepSourceUri: Boolean = true
    ): ImportResult = withContext(Dispatchers.IO) {
        val masterKey = sessionManager.getMasterKeyCopy()
            ?: return@withContext ImportResult.Failed("Vault is locked")

        try {
            val resolver = context.contentResolver
            var displayName = filenameOverride
            var sizeBytes = 0L
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (displayName == null && nameIdx >= 0) {
                        displayName = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }

            var resolvedMime = (mimeTypeOverride ?: resolver.getType(uri)).orEmpty()
            val nameExt = displayName?.substringAfterLast('.', "")?.lowercase().orEmpty()
            if (resolvedMime.isBlank() || resolvedMime == "application/octet-stream") {
                resolvedMime = when (nameExt) {
                    "mp4", "m4v" -> "video/mp4"
                    "mov" -> "video/quicktime"
                    "webm" -> "video/webm"
                    "mkv" -> "video/x-matroska"
                    "3gp" -> "video/3gpp"
                    "jpg", "jpeg" -> "image/jpeg"
                    "png" -> "image/png"
                    "webp" -> "image/webp"
                    "heic", "heif" -> "image/heic"
                    else -> "application/octet-stream"
                }
            }
            var isVideo = resolvedMime.startsWith("video/")

            var finalName = displayName?.takeIf { it.isNotBlank() }
                ?: "media_${System.currentTimeMillis()}.${if (isVideo) "mp4" else "jpg"}"

            val mediaStoreTs = captureTimestampOverride ?: queryCaptureTimestamp(uri)

            // 1. Streaming HMAC-SHA256(masterKey, plaintextBytes) without OOM
            val dedupId = resolver.openInputStream(uri)?.use { stream ->
                VaultCrypto.computeStreamingDedupId(stream, masterKey)
            } ?: return@withContext ImportResult.Failed("Cannot open media stream")

            // 2. Deduplicate locally before encrypting
            val existing = vaultDao.getByDedupId(dedupId)
            if (existing != null) {
                return@withContext ImportResult.DuplicateSkipped(existing.uuid, finalName)
            }

            val uuid = UUID.randomUUID().toString()
            val blobFile = storageManager.blobFile(uuid)
            val thumbFile = storageManager.thumbFile(uuid)

            // 3. Stream encrypt full media to /storages/blobs/<uuid>.mxd
            val encResult = resolver.openInputStream(uri)?.use { stream ->
                VaultCrypto.encryptStreamToMxd(stream, blobFile, masterKey)
            } ?: return@withContext ImportResult.Failed("Failed to read source bytes")

            // Sniff actual MXD1 header if MIME was unknown/generic so videos never enter DB as images
            if (resolvedMime == "application/octet-stream" || !resolvedMime.startsWith("image/") && !resolvedMime.startsWith("video/")) {
                val sniffed = VaultCrypto.sniffMxdFileHeader(blobFile, masterKey)
                if (sniffed.mimeType != "application/octet-stream") {
                    resolvedMime = sniffed.mimeType
                    isVideo = sniffed.isVideo
                    if (!finalName.contains('.')) {
                        finalName = "$finalName.${sniffed.ext}"
                    }
                }
            }

            if (sizeBytes <= 0L) {
                sizeBytes = encResult.encryptedSizeBytes
            }

            // 4. Deep EXIF / video capture date + GPS + camera + thumbnail generation
            val extractedDetails = MediaMetadataExtractor.extractFromUri(context, uri, finalName, isVideo)
            val captureTimestamp = extractedDetails.captureTimestamp
                ?: mediaStoreTs
                ?: System.currentTimeMillis()

            val meta = extractMetadataAndThumb(uri, isVideo)
            var thumbEncryptedLen = 0L
            if (meta.thumbJpeg != null) {
                val encThumb = VaultCrypto.encryptBytesToMxd(meta.thumbJpeg, masterKey)
                thumbFile.parentFile?.mkdirs()
                thumbFile.writeBytes(encThumb)
                thumbEncryptedLen = encThumb.size.toLong()
            }

            val placeName = extractedDetails.placeName.ifBlank {
                OfflinePlaceResolver.resolveOfflinePlaceName(extractedDetails.latitude, extractedDetails.longitude)
            }

            val entity = MediaItemEntity(
                uuid = uuid,
                originalFilename = finalName,
                mimeType = resolvedMime,
                captureTimestamp = captureTimestamp,
                importedAt = System.currentTimeMillis(),
                originalSizeBytes = sizeBytes,
                encryptedSizeBytes = encResult.encryptedSizeBytes,
                thumbSizeBytes = thumbEncryptedLen,
                dedupId = dedupId,
                blobSha256 = encResult.blobSha256,
                sourceUri = if (keepSourceUri) uri.toString() else null,
                isVideo = isVideo,
                durationMs = if (meta.durationMs > 0L) meta.durationMs else extractedDetails.durationMs,
                width = if (meta.width > 0) meta.width else extractedDetails.width,
                height = if (meta.height > 0) meta.height else extractedDetails.height,
                localStored = true,
                pcSynced = false,
                hfSynced = false,
                githubLedgerSynced = false,
                latitude = extractedDetails.latitude,
                longitude = extractedDetails.longitude,
                placeName = placeName,
                cameraModel = extractedDetails.cameraModel,
                subSecTimeMs = extractedDetails.subSecTimeMs
            )

            vaultDao.upsertMedia(entity)
            if (!entity.isVideo) {
                recomputeBurstGroupsForRecentItems()
            }
            prefs.removeDeletedTombstone(dedupId)
            prefs.removePendingPcDeletions(listOf(dedupId))
            vaultDao.insertLog(
                SyncLogEntity(
                    target = "LOCAL",
                    message = "Encrypted $finalName (${entity.dedupId.take(10)}…) into /storages/blobs"
                )
            )
            ImportResult.Imported(entity)
        } catch (t: Throwable) {
            ImportResult.Failed(t.message ?: "Encryption import failed")
        } finally {
            VaultCrypto.secureZero(masterKey)
        }
    }

    suspend fun importLocalTempCapture(
        tempPlainFile: File,
        filename: String,
        mimeType: String
    ): ImportResult {
        return try {
            importUri(
                uri = Uri.fromFile(tempPlainFile),
                filenameOverride = filename,
                mimeTypeOverride = mimeType,
                captureTimestampOverride = System.currentTimeMillis(),
                keepSourceUri = false
            )
        } finally {
            VaultCrypto.secureWipeFile(tempPlainFile)
        }
    }

    suspend fun scanWatchedSafFolder(): Int = withContext(Dispatchers.IO) {
        val folderUriStr = prefs.watchedFolderUri
        if (folderUriStr.isBlank() || !sessionManager.isUnlocked.value) return@withContext 0
        val treeUri = Uri.parse(folderUriStr)
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext 0
        var importedCount = 0
        rootDoc.listFiles().forEach { doc ->
            if (!doc.isFile) return@forEach
            val mime = doc.type ?: return@forEach
            if (!mime.startsWith("image/") && !mime.startsWith("video/")) return@forEach
            val res = importUri(
                uri = doc.uri,
                filenameOverride = doc.name,
                mimeTypeOverride = mime,
                captureTimestampOverride = doc.lastModified().takeIf { it > 0L },
                keepSourceUri = true
            )
            if (res is ImportResult.Imported) importedCount++
        }
        importedCount
    }

    suspend fun recomputeBurstGroupsForRecentItems() {
        val all = vaultDao.getAllMediaOnce()
        val photos = all.filter { !it.isVideo }.sortedBy { it.captureTimestamp }
        val groupMap = mutableMapOf<String, String>()
        val run = mutableListOf<MediaItemEntity>()

        fun flush() {
            if (run.size >= 3) {
                val burstId = "burst_${run.first().captureTimestamp}_${run.first().dedupId.take(8)}"
                run.forEach { groupMap[it.uuid] = burstId }
            }
            run.clear()
        }

        for (p in photos) {
            if (run.isEmpty() || kotlin.math.abs(p.captureTimestamp - run.last().captureTimestamp) <= 2500L) {
                run.add(p)
            } else {
                flush()
                run.add(p)
            }
        }
        flush()

        val updates = photos.mapNotNull { item ->
            val nextBurst = groupMap[item.uuid].orEmpty()
            if (item.burstGroupId != nextBurst) item.copy(burstGroupId = nextBurst) else null
        }
        if (updates.isNotEmpty()) {
            vaultDao.upsertAll(updates)
        }
    }

    private fun queryCaptureTimestamp(uri: Uri): Long? {
        if (uri.scheme != "content") return null
        val projection = arrayOf(
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_ADDED
        )
        return runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val takenIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                val addedIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val taken = if (takenIdx >= 0) cursor.getLong(takenIdx) else 0L
                val addedSec = if (addedIdx >= 0) cursor.getLong(addedIdx) else 0L
                when {
                    taken > 0L -> taken
                    addedSec > 0L -> addedSec * 1000L
                    else -> null
                }
            }
        }.getOrNull()
    }

    private data class MediaMeta(
        val width: Int = 0,
        val height: Int = 0,
        val durationMs: Long = 0L,
        val thumbJpeg: ByteArray? = null
    )

    private fun extractMetadataAndThumb(uri: Uri, isVideo: Boolean): MediaMeta {
        return if (isVideo) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0
                val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                val thumbBytes = frame?.let { bmp ->
                    val scaled = scaleBitmap(bmp, 384)
                    val baos = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
                    if (scaled !== bmp) scaled.recycle()
                    bmp.recycle()
                    baos.toByteArray()
                }
                MediaMeta(width = w, height = h, durationMs = duration, thumbJpeg = thumbBytes)
            } catch (_: Throwable) {
                MediaMeta()
            } finally {
                runCatching { retriever.release() }
            }
        } else {
            try {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, boundsOpts)
                }
                val origW = boundsOpts.outWidth.coerceAtLeast(0)
                val origH = boundsOpts.outHeight.coerceAtLeast(0)
                val sampleSize = computeInSampleSize(origW, origH, 384, 384)
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val bmp = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                }
                val thumbBytes = bmp?.let {
                    val scaled = scaleBitmap(it, 384)
                    val baos = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
                    if (scaled !== it) scaled.recycle()
                    it.recycle()
                    baos.toByteArray()
                }
                MediaMeta(width = origW, height = origH, thumbJpeg = thumbBytes)
            } catch (_: Throwable) {
                MediaMeta()
            }
        }
    }

    private fun scaleBitmap(src: Bitmap, maxDim: Int): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= maxDim && h <= maxDim) return src
        val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
        return Bitmap.createScaledBitmap(
            src,
            (w * ratio).toInt().coerceAtLeast(1),
            (h * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun computeInSampleSize(width: Int, height: Int, reqW: Int, reqH: Int): Int {
        var inSampleSize = 1
        if (height > reqH || width > reqW) {
            val halfH = height / 2
            val halfW = width / 2
            while (halfH / inSampleSize >= reqH && halfW / inSampleSize >= reqW) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }
}
