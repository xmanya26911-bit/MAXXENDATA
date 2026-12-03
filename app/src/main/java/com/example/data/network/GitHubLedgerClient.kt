package com.example.data.network

import android.util.Base64
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class GitHubLedgerConfig(
    val owner: String,
    val repo: String,
    val branch: String,
    val manifestPath: String,
    val pat: String
)

@JsonClass(generateAdapter = true)
data class GitHubContentsResponse(
    val sha: String? = null,
    val content: String? = null,
    val download_url: String? = null
)

@JsonClass(generateAdapter = true)
data class GitHubPutContentsRequest(
    val message: String,
    val content: String,
    val branch: String,
    val sha: String? = null
)

@JsonClass(generateAdapter = true)
data class LedgerMediaRecord(
    val uuid: String,
    val originalFilename: String,
    val mimeType: String,
    val captureTimestamp: Long,
    val importedAt: Long,
    val originalSizeBytes: Long,
    val encryptedSizeBytes: Long,
    val thumbSizeBytes: Long,
    val dedupId: String,
    val blobSha256: String,
    val isVideo: Boolean,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val pcSynced: Boolean,
    val hfSynced: Boolean
)

@JsonClass(generateAdapter = true)
data class VaultLedgerDocument(
    val version: Int = 1,
    val updatedAt: Long = System.currentTimeMillis(),
    val items: List<LedgerMediaRecord>
)

/**
 * Private GitHub Repo Ledger client for fetching and updating encrypted `manifest.enc`.
 */
class GitHubLedgerClient {

    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val contentsAdapter = moshi.adapter(GitHubContentsResponse::class.java)
    private val putReqAdapter = moshi.adapter(GitHubPutContentsRequest::class.java)
    private val ledgerDocAdapter = moshi.adapter(VaultLedgerDocument::class.java)

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun encodeLedgerJson(doc: VaultLedgerDocument): ByteArray =
        ledgerDocAdapter.toJson(doc).toByteArray(Charsets.UTF_8)

    fun decodeLedgerJson(bytes: ByteArray): VaultLedgerDocument? =
        ledgerDocAdapter.fromJson(String(bytes, Charsets.UTF_8))

    suspend fun testConnection(config: GitHubLedgerConfig): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "https://api.github.com/repos/${config.owner}/${config.repo}"
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .header("Authorization", "Bearer ${config.pat}")
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("GitHub repo check failed: HTTP ${resp.code}")
                    }
                    "Connected to ${config.owner}/${config.repo}"
                }
            }
        }

    suspend fun fetchEncryptedManifest(config: GitHubLedgerConfig): Result<Pair<ByteArray, String?>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanPath = config.manifestPath.trimStart('/')
                val url =
                    "https://api.github.com/repos/${config.owner}/${config.repo}/contents/$cleanPath?ref=${config.branch}"
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .header("Authorization", "Bearer ${config.pat}")
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("GitHub manifest fetch failed: HTTP ${resp.code}")
                    }
                    val bodyStr = resp.body?.string().orEmpty()
                    val parsed = contentsAdapter.fromJson(bodyStr)
                        ?: error("Invalid GitHub contents response")
                    val encoded = parsed.content?.replace("\n", "")?.replace("\r", "")
                    val bytes = if (!encoded.isNullOrBlank()) {
                        Base64.decode(encoded, Base64.DEFAULT)
                    } else if (!parsed.download_url.isNullOrBlank()) {
                        val rawReq = Request.Builder()
                            .url(parsed.download_url)
                            .header("Authorization", "Bearer ${config.pat}")
                            .build()
                        client.newCall(rawReq).execute().use { rawResp ->
                            if (!rawResp.isSuccessful) error("Download URL HTTP ${rawResp.code}")
                            rawResp.body?.bytes() ?: error("Empty download body")
                        }
                    } else {
                        error("Manifest content empty")
                    }
                    bytes to parsed.sha
                }
            }
        }

    suspend fun pushEncryptedManifest(
        config: GitHubLedgerConfig,
        encryptedManifest: ByteArray
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPath = config.manifestPath.trimStart('/')
            val getUrl =
                "https://api.github.com/repos/${config.owner}/${config.repo}/contents/$cleanPath?ref=${config.branch}"

            var existingSha: String? = null
            val getReq = Request.Builder()
                .url(getUrl)
                .get()
                .header("Authorization", "Bearer ${config.pat}")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .build()
            client.newCall(getReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val bodyStr = resp.body?.string().orEmpty()
                    existingSha = contentsAdapter.fromJson(bodyStr)?.sha
                }
            }

            val putUrl =
                "https://api.github.com/repos/${config.owner}/${config.repo}/contents/$cleanPath"
            val payload = GitHubPutContentsRequest(
                message = "MAXXENDATA zero-knowledge ledger update",
                content = Base64.encodeToString(encryptedManifest, Base64.NO_WRAP),
                branch = config.branch,
                sha = existingSha
            )
            val reqBody = putReqAdapter.toJson(payload)
                .toRequestBody("application/json; charset=utf-8".toMediaType())

            val putReq = Request.Builder()
                .url(putUrl)
                .put(reqBody)
                .header("Authorization", "Bearer ${config.pat}")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .build()

            client.newCall(putReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty().take(200)
                    error("GitHub manifest push failed: HTTP ${resp.code} $err")
                }
            }
        }
    }
}
