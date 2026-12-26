package com.example.data.network

import com.example.data.db.MediaItemEntity
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.RandomAccessFile
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class CheckDedupRequest(
    val dedupIds: List<String>
)

@JsonClass(generateAdapter = true)
data class CheckDedupResponse(
    val existing: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class UploadStatusResponse(
    val uploadedChunks: Int = 0,
    val completed: Boolean = false
)

@JsonClass(generateAdapter = true)
data class CompanionTimelineItem(
    val uuid: String,
    val originalFilename: String,
    val mimeType: String,
    val captureTimestamp: Long,
    val importedAt: Long,
    val originalSizeBytes: Long,
    val encryptedSizeBytes: Long,
    val thumbSizeBytes: Long = 0L,
    val dedupId: String,
    val blobSha256: String = "",
    val isVideo: Boolean = false,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val pcSynced: Boolean = true,
    val hfSynced: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val placeName: String = "",
    val cameraModel: String = "",
    val subSecTimeMs: Int = 0,
    val burstGroupId: String = "",
    val aiTags: List<String> = emptyList(),
    val aiCaption: String = "",
    val aiCategory: String = "",
    val aestheticScore: Float = 0.5f,
    val highlightStartMs: Long = 0L,
    val highlightEndMs: Long = 0L,
    val is3DCapable: Boolean = false,
    val subjectBox: List<Float>? = null,
    val aiIndexedAt: Long? = null
)

@JsonClass(generateAdapter = true)
data class CompanionAiConfigPayload(
    val aiEnabled: Boolean = true,
    val aiApiBaseUrl: String = "",
    val aiModel: String = "",
    val aiApiKey: String = ""
)

@JsonClass(generateAdapter = true)
data class CompanionAiSyncUpdate(
    val dedupId: String,
    val captureTimestamp: Long? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val placeName: String? = null,
    val cameraModel: String? = null,
    val aiTags: List<String>? = null,
    val aiCaption: String? = null,
    val aiCategory: String? = null,
    val aestheticScore: Float? = null,
    val highlightStartMs: Long? = null,
    val highlightEndMs: Long? = null,
    val is3DCapable: Boolean? = null,
    val subjectBox: List<Float>? = null,
    val aiIndexedAt: Long? = null
)

@JsonClass(generateAdapter = true)
data class CompanionAiSyncRequest(
    val updates: List<CompanionAiSyncUpdate>
)

@JsonClass(generateAdapter = true)
data class CompanionTimelineResponse(
    val items: List<CompanionTimelineItem> = emptyList(),
    val deletedDedupIds: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class CompanionItemsUpsertRequest(
    val items: List<CompanionTimelineItem>
)

@JsonClass(generateAdapter = true)
data class CompanionItemsUpsertResponse(
    val ok: Boolean = true,
    val applied: Int = 0,
    val updatedAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class CompanionDeleteBatchRequest(
    val dedupIds: List<String>,
    val alsoDeleteHf: Boolean = true
)

@JsonClass(generateAdapter = true)
data class CompanionDeleteBatchResponse(
    val ok: Boolean = true,
    val deletedCount: Int = 0,
    val hfDeletedCount: Int = 0,
    val deletedDedupIds: List<String> = emptyList(),
    val hfErrors: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class CompanionProfilePayload(
    val updatedAt: Long = 0L,
    val bundleJson: String = ""
)

/**
 * Primary sync target client for Windows PC Vault (`D:\MAXXENDATA`) over LAN or Tailscale.
 * Supports:
 * - POST /api/check-dedup
 * - GET  /api/upload/status
 * - POST /api/upload/chunk (resumable 2 MB chunks)
 * - POST /api/upload/thumb
 * - GET  /api/blobs/{dedupId}
 */
class PcVaultClient {

    companion object {
        const val CHUNK_SIZE_BYTES = 2 * 1024 * 1024 // 2 MB resumable chunks
    }

    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val dedupReqAdapter = moshi.adapter(CheckDedupRequest::class.java)
    private val dedupRespAdapter = moshi.adapter(CheckDedupResponse::class.java)
    private val statusRespAdapter = moshi.adapter(UploadStatusResponse::class.java)
    private val timelineRespAdapter = moshi.adapter(CompanionTimelineResponse::class.java)
    private val upsertReqAdapter = moshi.adapter(CompanionItemsUpsertRequest::class.java)
    private val upsertRespAdapter = moshi.adapter(CompanionItemsUpsertResponse::class.java)
    private val deleteReqAdapter = moshi.adapter(CompanionDeleteBatchRequest::class.java)
    private val deleteRespAdapter = moshi.adapter(CompanionDeleteBatchResponse::class.java)
    private val profileAdapter = moshi.adapter(CompanionProfilePayload::class.java)
    private val aiConfigAdapter = moshi.adapter(CompanionAiConfigPayload::class.java)
    private val aiSyncReqAdapter = moshi.adapter(CompanionAiSyncRequest::class.java)

    private val sharedPool = ConnectionPool(8, 5, TimeUnit.MINUTES)

    private val discoveryClient = OkHttpClient.Builder()
        .connectionPool(sharedPool)
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val transferClient = OkHttpClient.Builder()
        .connectionPool(sharedPool)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val timelineCacheByUrl = java.util.concurrent.ConcurrentHashMap<String, Pair<String, CompanionTimelineResponse>>()
    private val profileCacheByUrl = java.util.concurrent.ConcurrentHashMap<String, Pair<String, CompanionProfilePayload>>()

    private fun normalizeBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    private fun Request.Builder.withAuth(token: String): Request.Builder {
        if (token.isNotBlank()) {
            header("Authorization", "Bearer $token")
        }
        return this
    }

    suspend fun pingHealth(baseUrl: String, authToken: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${normalizeBaseUrl(baseUrl)}/api/health"
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .withAuth(authToken)
                    .build()
                discoveryClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("PC server returned HTTP ${resp.code}")
                    }
                    "Connected (${resp.code}) to D:\\MAXXENDATA"
                }
            }
        }

    suspend fun checkDedup(
        baseUrl: String,
        authToken: String,
        dedupIds: List<String>
    ): Result<Set<String>> = withContext(Dispatchers.IO) {
        runCatching {
            if (dedupIds.isEmpty()) return@runCatching emptySet()
            val url = "${normalizeBaseUrl(baseUrl)}/api/check-dedup"
            val json = dedupReqAdapter.toJson(CheckDedupRequest(dedupIds))
            val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder()
                .url(url)
                .post(body)
                .withAuth(authToken)
                .build()
            discoveryClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("PC check-dedup failed: HTTP ${resp.code}")
                }
                val raw = resp.body?.string().orEmpty()
                val parsed = if (raw.isNotBlank()) dedupRespAdapter.fromJson(raw) else null
                parsed?.existing?.toSet() ?: emptySet()
            }
        }
    }

    suspend fun uploadMxdResumable(
        baseUrl: String,
        authToken: String,
        item: MediaItemEntity,
        mxdFile: File,
        thumbFile: File?,
        onProgress: (Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(mxdFile.exists()) { "Encrypted blob missing for ${item.uuid}" }
            val normalized = normalizeBaseUrl(baseUrl)
            val totalSize = mxdFile.length()
            val totalChunks = ((totalSize + CHUNK_SIZE_BYTES - 1) / CHUNK_SIZE_BYTES).toInt().coerceAtLeast(1)

            // Query resumable chunk offset
            var startChunk = 0
            runCatching {
                val statusReq = Request.Builder()
                    .url("$normalized/api/upload/status?dedupId=${item.dedupId}&uuid=${item.uuid}")
                    .get()
                    .withAuth(authToken)
                    .build()
                discoveryClient.newCall(statusReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val parsed = resp.body?.string()?.takeIf { it.isNotBlank() }
                            ?.let { statusRespAdapter.fromJson(it) }
                        if (parsed != null) {
                            if (parsed.completed) {
                                onProgress(100)
                                return@runCatching
                            }
                            startChunk = parsed.uploadedChunks.coerceIn(0, totalChunks)
                        }
                    }
                }
            }

            val chunkBuffer = ByteArray(CHUNK_SIZE_BYTES)
            RandomAccessFile(mxdFile, "r").use { raf ->
                for (chunkIndex in startChunk until totalChunks) {
                    val offset = chunkIndex.toLong() * CHUNK_SIZE_BYTES
                    raf.seek(offset)
                    val toRead = minOf(CHUNK_SIZE_BYTES.toLong(), totalSize - offset).toInt()
                    var totalRead = 0
                    while (totalRead < toRead) {
                        val r = raf.read(chunkBuffer, totalRead, toRead - totalRead)
                        if (r == -1) break
                        totalRead += r
                    }
                    val body = chunkBuffer.toRequestBody(
                        "application/octet-stream".toMediaType(),
                        0,
                        totalRead
                    )
                    val req = Request.Builder()
                        .url("$normalized/api/upload/chunk")
                        .post(body)
                        .withAuth(authToken)
                        .header("X-Upload-Uuid", item.uuid)
                        .header("X-Dedup-Id", item.dedupId)
                        .header("X-Blob-Sha256", item.blobSha256)
                        .header("X-Chunk-Index", chunkIndex.toString())
                        .header("X-Total-Chunks", totalChunks.toString())
                        .header("X-Chunk-Offset", offset.toString())
                        .header("X-File-Size", totalSize.toString())
                        .header("X-Original-Filename", URLEncoder.encode(item.originalFilename, "UTF-8").replace("+", "%20"))
                        .header("X-Mime-Type", item.mimeType)
                        .header("X-Capture-Timestamp", item.captureTimestamp.toString())
                        .apply {
                            item.latitude?.let { header("X-Latitude", it.toString()) }
                            item.longitude?.let { header("X-Longitude", it.toString()) }
                            if (item.placeName.isNotBlank()) {
                                header("X-Place-Name", URLEncoder.encode(item.placeName, "UTF-8").replace("+", "%20"))
                            }
                            if (item.cameraModel.isNotBlank()) {
                                header("X-Camera-Model", URLEncoder.encode(item.cameraModel, "UTF-8").replace("+", "%20"))
                            }
                            if (item.subSecTimeMs > 0) header("X-SubSec-Ms", item.subSecTimeMs.toString())
                            if (item.width > 0) header("X-Width", item.width.toString())
                            if (item.height > 0) header("X-Height", item.height.toString())
                            if (item.durationMs > 0L) header("X-Duration-Ms", item.durationMs.toString())
                        }
                        .build()

                    transferClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            error("Chunk $chunkIndex/$totalChunks failed: HTTP ${resp.code}")
                        }
                    }
                    val pct = (((chunkIndex + 1) * 100) / totalChunks).coerceIn(1, 98)
                    onProgress(pct)
                }
            }

            if (thumbFile != null && thumbFile.exists()) {
                val thumbBody = thumbFile.readBytes().toRequestBody("application/octet-stream".toMediaType())
                val thumbReq = Request.Builder()
                    .url("$normalized/api/upload/thumb")
                    .post(thumbBody)
                    .withAuth(authToken)
                    .header("X-Upload-Uuid", item.uuid)
                    .header("X-Dedup-Id", item.dedupId)
                    .build()
                transferClient.newCall(thumbReq).execute().close()
            }

            onProgress(100)
        }
    }

    suspend fun downloadObject(
        baseUrl: String,
        authToken: String,
        path: String,
        destFile: File
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = normalizeBaseUrl(baseUrl)
            val req = Request.Builder()
                .url("$normalized/$path")
                .get()
                .withAuth(authToken)
                .build()
            transferClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("PC download HTTP ${resp.code}")
                val body = resp.body ?: error("Empty body from PC")
                destFile.parentFile?.mkdirs()
                val tmpFile = File(destFile.parentFile, ".${destFile.name}.tmp.${System.nanoTime()}")
                try {
                    body.byteStream().use { input ->
                        tmpFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (!tmpFile.renameTo(destFile)) {
                        tmpFile.copyTo(destFile, overwrite = true)
                        tmpFile.delete()
                    }
                } catch (t: Throwable) {
                    tmpFile.delete()
                    throw t
                }
                Unit
            }
        }
    }

    suspend fun fetchCompanionTimelinePayload(
        baseUrl: String,
        authToken: String
    ): Result<CompanionTimelineResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedBase = normalizeBaseUrl(baseUrl)
            val url = "$normalizedBase/api/companion/timeline"
            val reqBuilder = Request.Builder()
                .url(url)
                .get()
                .withAuth(authToken)
            val prevEntry = timelineCacheByUrl[normalizedBase]
            if (prevEntry != null && prevEntry.first.isNotBlank()) {
                reqBuilder.header("If-None-Match", prevEntry.first)
            }
            transferClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 304 && prevEntry != null) {
                    return@runCatching prevEntry.second
                }
                if (!resp.isSuccessful) {
                    error("PC timeline fetch failed: HTTP ${resp.code}")
                }
                val raw = resp.body?.string().orEmpty()
                val parsed = if (raw.isNotBlank()) timelineRespAdapter.fromJson(raw) else null
                val result = parsed ?: CompanionTimelineResponse()
                resp.header("ETag")?.let { etag ->
                    timelineCacheByUrl[normalizedBase] = etag to result
                }
                result
            }
        }
    }

    suspend fun fetchCompanionTimeline(
        baseUrl: String,
        authToken: String
    ): Result<List<CompanionTimelineItem>> = fetchCompanionTimelinePayload(baseUrl, authToken)
        .map { it.items }

    suspend fun deleteCompanionMediaBatch(
        baseUrl: String,
        authToken: String,
        dedupIds: List<String>,
        alsoDeleteHf: Boolean = true
    ): Result<CompanionDeleteBatchResponse> = withContext(Dispatchers.IO) {
        runCatching {
            if (dedupIds.isEmpty()) return@runCatching CompanionDeleteBatchResponse()
            val url = "${normalizeBaseUrl(baseUrl)}/api/companion/delete-batch"
            val json = deleteReqAdapter.toJson(CompanionDeleteBatchRequest(dedupIds, alsoDeleteHf))
            val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder()
                .url(url)
                .post(body)
                .withAuth(authToken)
                .build()
            transferClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("PC delete-batch failed: HTTP ${resp.code}")
                }
                val raw = resp.body?.string().orEmpty()
                val parsed = if (raw.isNotBlank()) deleteRespAdapter.fromJson(raw) else null
                parsed ?: CompanionDeleteBatchResponse(deletedCount = dedupIds.size)
            }
        }
    }

    suspend fun fetchCustomizationProfile(
        baseUrl: String,
        authToken: String
    ): Result<CompanionProfilePayload> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedBase = normalizeBaseUrl(baseUrl)
            val url = "$normalizedBase/api/companion/profile"
            val reqBuilder = Request.Builder()
                .url(url)
                .get()
                .withAuth(authToken)
            val prevEntry = profileCacheByUrl[normalizedBase]
            if (prevEntry != null && prevEntry.first.isNotBlank()) {
                reqBuilder.header("If-None-Match", prevEntry.first)
            }
            discoveryClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 304 && prevEntry != null) {
                    return@runCatching prevEntry.second
                }
                if (!resp.isSuccessful) error("PC profile fetch failed: HTTP ${resp.code}")
                val raw = resp.body?.string().orEmpty()
                val result = profileAdapter.fromJson(raw) ?: CompanionProfilePayload()
                resp.header("ETag")?.let { etag ->
                    profileCacheByUrl[normalizedBase] = etag to result
                }
                result
            }
        }
    }

    suspend fun pushCustomizationProfile(
        baseUrl: String,
        authToken: String,
        updatedAt: Long,
        bundleJson: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${normalizeBaseUrl(baseUrl)}/api/companion/profile"
            val payloadJson = profileAdapter.toJson(CompanionProfilePayload(updatedAt, bundleJson))
            val body = payloadJson.toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder()
                .url(url)
                .put(body)
                .withAuth(authToken)
                .build()
            discoveryClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("PC profile push failed: HTTP ${resp.code}")
                Unit
            }
        }
    }

    suspend fun fetchAiConfig(
        baseUrl: String,
        authToken: String
    ): Result<CompanionAiConfigPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${normalizeBaseUrl(baseUrl)}/api/companion/ai-config"
            val req = Request.Builder().url(url).get().withAuth(authToken).build()
            discoveryClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("PC AI config fetch failed: HTTP ${resp.code}")
                val raw = resp.body?.string().orEmpty()
                aiConfigAdapter.fromJson(raw) ?: CompanionAiConfigPayload()
            }
        }
    }

    suspend fun pushAiUpdates(
        baseUrl: String,
        authToken: String,
        updates: List<CompanionAiSyncUpdate>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (updates.isEmpty()) return@runCatching Unit
            val url = "${normalizeBaseUrl(baseUrl)}/api/companion/ai-sync"
            val json = aiSyncReqAdapter.toJson(CompanionAiSyncRequest(updates))
            val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder().url(url).post(body).withAuth(authToken).build()
            transferClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("PC AI sync failed: HTTP ${resp.code}")
                Unit
            }
        }
    }

    suspend fun pushCompanionItemsUpsert(
        baseUrl: String,
        authToken: String,
        items: List<CompanionTimelineItem>
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            if (items.isEmpty()) return@runCatching 0
            val url = "${normalizeBaseUrl(baseUrl)}/api/companion/items/upsert"
            var totalApplied = 0
            items.chunked(100).forEach { batch ->
                val json = upsertReqAdapter.toJson(CompanionItemsUpsertRequest(batch))
                val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
                val req = Request.Builder().url(url).post(body).withAuth(authToken).build()
                transferClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Edge upsert failed: HTTP ${resp.code}")
                    val raw = resp.body?.string().orEmpty()
                    val parsed = if (raw.isNotBlank()) upsertRespAdapter.fromJson(raw) else null
                    totalApplied += parsed?.applied ?: batch.size
                }
            }
            totalApplied
        }
    }

    suspend fun triggerHfSyncOnEdge(
        baseUrl: String,
        authToken: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${normalizeBaseUrl(baseUrl)}/api/companion/sync-hf"
            val body = "{}".toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder().url(url).post(body).withAuth(authToken).build()
            discoveryClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Edge HF sync failed: HTTP ${resp.code}")
                Unit
            }
        }
    }
}
