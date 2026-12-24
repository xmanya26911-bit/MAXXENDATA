package com.example.ota

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool

@JsonClass(generateAdapter = true)
data class OtaReleaseInfo(
    val versionCode: Int,
    val versionName: String,
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val apkName: String = "MAXXENDATA.apk",
    val tagName: String = "",
    val releaseNotes: String = "",
    val publishedAt: String = "",
    val downloadUrl: String,
    val cdnProvider: String = "",
    val mirrorStatus: String = ""
)

sealed class OtaCheckResult {
    data class UpdateAvailable(val release: OtaReleaseInfo) : OtaCheckResult()
    data class UpToDate(val currentVersionCode: Int, val currentVersionName: String) : OtaCheckResult()
}

/**
 * Checks the Vercel OTA feed (`/api/latest`), downloads signed APKs to cacheDir/ota/,
 * verifies SHA-256 integrity, and opens Android's 1-tap package installer via FileProvider.
 */
class OtaUpdaterClient {

    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val releaseAdapter = moshi.adapter(OtaReleaseInfo::class.java)

    private val sharedPool = ConnectionPool(4, 2, TimeUnit.MINUTES)

    private val apiClient = OkHttpClient.Builder()
        .connectionPool(sharedPool)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectionPool(sharedPool)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private fun normalizeBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    suspend fun checkForUpdate(
        otaBaseUrl: String,
        accessKey: String
    ): Result<OtaCheckResult> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeBaseUrl(otaBaseUrl)
            val reqBuilder = Request.Builder()
                .url("$base/api/latest")
                .get()
            if (accessKey.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${accessKey.trim()}")
            }
            apiClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty().take(160)
                    error("OTA check failed (HTTP ${resp.code}): $errBody")
                }
                val raw = resp.body?.string().orEmpty()
                val release = releaseAdapter.fromJson(raw)
                    ?: error("Invalid OTA JSON response from server")
                if (release.versionCode > BuildConfig.VERSION_CODE) {
                    OtaCheckResult.UpdateAvailable(release)
                } else {
                    OtaCheckResult.UpToDate(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME)
                }
            }
        }
    }

    suspend fun downloadAndVerifyApk(
        context: Context,
        release: OtaReleaseInfo,
        accessKey: String,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val otaDir = File(context.cacheDir, "ota").apply { mkdirs() }
            otaDir.listFiles()?.forEach { old -> if (old.isFile) old.delete() }

            val targetFile = File(otaDir, "maxxendata-update-${release.versionCode}.apk")
            val tmpFile = File(otaDir, "maxxendata-update.apk.part")

            val reqBuilder = Request.Builder()
                .url(release.downloadUrl)
                .get()
            if (accessKey.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${accessKey.trim()}")
            }

            downloadClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("APK download failed (HTTP ${resp.code})")
                }
                val body = resp.body ?: error("Empty APK download response")
                val expectedTotal = body.contentLength().takeIf { it > 0L } ?: release.sizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                var received = 0L

                body.byteStream().use { input ->
                    BufferedOutputStream(FileOutputStream(tmpFile), 256 * 1024).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var lastPct = -1
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            if (read > 0) {
                                output.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                received += read
                                if (expectedTotal > 0L) {
                                    val pct = ((received * 100L) / expectedTotal).toInt().coerceIn(1, 99)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        onProgress(pct)
                                    }
                                }
                            }
                        }
                        output.flush()
                    }
                }

                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (release.sha256.isNotBlank() && !actualSha.equals(release.sha256.trim(), ignoreCase = true)) {
                    tmpFile.delete()
                    error("APK SHA-256 verification failed. Expected ${release.sha256.take(12)}…, got ${actualSha.take(12)}…")
                }

                if (targetFile.exists()) targetFile.delete()
                check(tmpFile.renameTo(targetFile)) { "Failed to stage verified APK" }
                onProgress(100)
                targetFile
            }
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun createUnknownSourcesPermissionIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun createInstallApkIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}