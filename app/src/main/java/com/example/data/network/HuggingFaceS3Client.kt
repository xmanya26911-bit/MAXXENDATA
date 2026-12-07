package com.example.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class HfRemoteEntry(
    val dedupId: String,
    val blobSize: Long,
    val lastModifiedMs: Long,
    val hasThumb: Boolean
)

data class HfS3Config(
    val endpoint: String,
    val bucket: String,
    val prefix: String,
    val region: String,
    val accessKey: String,
    val secretKey: String
) {
    fun blobKey(dedupId: String): String {
        val cleanPrefix = prefix.trim('/')
        return if (cleanPrefix.isEmpty()) "blobs/$dedupId.mxd" else "$cleanPrefix/blobs/$dedupId.mxd"
    }

    fun thumbKey(dedupId: String): String {
        val cleanPrefix = prefix.trim('/')
        return if (cleanPrefix.isEmpty()) "thumbs/$dedupId.thumb.mxd" else "$cleanPrefix/thumbs/$dedupId.thumb.mxd"
    }
}

/**
 * S3-compatible client with AWS Signature Version 4 for Private Hugging Face Storage Buckets
 * (`https://s3.huggingface.co`).
 */
class HuggingFaceS3Client {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    suspend fun testConnection(config: HfS3Config): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${config.endpoint.trimEnd('/')}/${config.bucket}?max-keys=1"
            val req = signRequest(
                method = "GET",
                urlString = url,
                config = config,
                payloadSha256 = EMPTY_SHA256,
                body = null
            )
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("HF S3 error HTTP ${resp.code}: ${resp.message}")
                }
                "Connected to HF Bucket '${config.bucket}'"
            }
        }
    }

    suspend fun headObject(config: HfS3Config, objectKey: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${config.endpoint.trimEnd('/')}/${config.bucket}/$objectKey"
                val req = signRequest(
                    method = "HEAD",
                    urlString = url,
                    config = config,
                    payloadSha256 = EMPTY_SHA256,
                    body = null
                )
                client.newCall(req).execute().use { resp ->
                    when (resp.code) {
                        200 -> true
                        404 -> false
                        else -> error("HF S3 HEAD failed: HTTP ${resp.code}")
                    }
                }
            }
        }

    suspend fun putObjectFile(
        config: HfS3Config,
        objectKey: String,
        file: File,
        onProgress: (Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(file.exists()) { "Encrypted file missing for HF upload" }
            val url = "${config.endpoint.trimEnd('/')}/${config.bucket}/$objectKey"
            val totalBytes = file.length().coerceAtLeast(1L)
            val streamingBody = object : RequestBody() {
                override fun contentType() = "application/octet-stream".toMediaType()
                override fun contentLength() = file.length()
                override fun writeTo(sink: BufferedSink) {
                    var sent = 0L
                    file.source().use { src ->
                        val buffer = okio.Buffer()
                        var read: Long
                        while (src.read(buffer, 64 * 1024L).also { read = it } != -1L) {
                            sink.write(buffer, read)
                            sent += read
                            val pct = ((sent * 100) / totalBytes).toInt().coerceIn(1, 99)
                            onProgress(pct)
                        }
                    }
                }
            }

            val req = signRequest(
                method = "PUT",
                urlString = url,
                config = config,
                payloadSha256 = "UNSIGNED-PAYLOAD",
                body = streamingBody
            )
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty().take(200)
                    error("HF S3 PUT HTTP ${resp.code}: $err")
                }
                onProgress(100)
            }
        }
    }

    suspend fun getObjectToFile(
        config: HfS3Config,
        objectKey: String,
        destFile: File
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${config.endpoint.trimEnd('/')}/${config.bucket}/$objectKey"
            val req = signRequest(
                method = "GET",
                urlString = url,
                config = config,
                payloadSha256 = EMPTY_SHA256,
                body = null
            )
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("HF S3 GET HTTP ${resp.code}")
                }
                val body = resp.body ?: error("Empty HF S3 body")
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

    /**
     * Fetches only the first `maxBytes` (default 96 = 32-byte MXD1 header + 64-byte encrypted container magic)
     * via HTTP Range so newly paired phones identify MP4 videos without downloading multi-GB blobs.
     */
    suspend fun peekObjectPrefix(
        config: HfS3Config,
        objectKey: String,
        maxBytes: Int = 96
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val limit = maxBytes.coerceIn(48, 256)
            val url = "${config.endpoint.trimEnd('/')}/${config.bucket}/$objectKey"
            val signed = signRequest(
                method = "GET",
                urlString = url,
                config = config,
                payloadSha256 = EMPTY_SHA256,
                body = null
            )
            val rangeReq = signed.newBuilder()
                .header("Range", "bytes=0-${limit - 1}")
                .build()
            client.newCall(rangeReq).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    error("HF S3 Range GET HTTP ${resp.code}")
                }
                val stream = resp.body?.byteStream() ?: error("Empty HF S3 peek body")
                val out = ByteArray(limit)
                var total = 0
                while (total < limit) {
                    val r = stream.read(out, total, limit - total)
                    if (r == -1) break
                    total += r
                }
                if (total == limit) out else out.copyOf(total)
            }
        }
    }

    suspend fun deleteObject(
        config: HfS3Config,
        objectKey: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${config.endpoint.trimEnd('/')}/${config.bucket}/$objectKey"
            val req = signRequest(
                method = "DELETE",
                urlString = url,
                config = config,
                payloadSha256 = EMPTY_SHA256,
                body = null
            )
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful || resp.code == 404) {
                    Unit
                } else {
                    val err = resp.body?.string().orEmpty().take(200)
                    error("HF S3 DELETE HTTP ${resp.code}: $err")
                }
            }
        }
    }

    suspend fun deleteVaultMedia(
        config: HfS3Config,
        dedupId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = dedupId.trim().lowercase()
            deleteObject(config, config.blobKey(cleanId)).getOrThrow()
            deleteObject(config, config.thumbKey(cleanId)).getOrThrow()
            Unit
        }
    }

    suspend fun listVaultEntries(config: HfS3Config): Result<List<HfRemoteEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanPrefix = config.prefix.trim().trim('/')
                val primary = listWithPrefix(config, if (cleanPrefix.isEmpty()) null else "$cleanPrefix/")
                val listed = if (primary.first.isEmpty() && cleanPrefix.isNotEmpty()) {
                    listWithPrefix(config, null)
                } else {
                    primary
                }
                val blobs = listed.first
                val thumbs = listed.second
                blobs.entries.map { (dedupId, pair) ->
                    HfRemoteEntry(
                        dedupId = dedupId,
                        blobSize = pair.first,
                        lastModifiedMs = pair.second,
                        hasThumb = thumbs.contains(dedupId)
                    )
                }
            }
        }

    private fun listWithPrefix(
        config: HfS3Config,
        prefix: String?
    ): Pair<Map<String, Pair<Long, Long>>, Set<String>> {
        val blobs = mutableMapOf<String, Pair<Long, Long>>()
        val thumbs = mutableSetOf<String>()
        val blobRegex = Regex("""(?:^|/)blobs/([a-fA-F0-9]{16,128})\.mxd$""")
        val thumbRegex = Regex("""(?:^|/)thumbs/([a-fA-F0-9]{16,128})\.thumb\.mxd$""")
        val isoFormats = listOf(
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") },
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        )

        var continuationToken: String? = null
        do {
            val urlBuilder = "${config.endpoint.trimEnd('/')}/${config.bucket}".toHttpUrl().newBuilder()
                .addQueryParameter("list-type", "2")
            if (!prefix.isNullOrEmpty()) {
                urlBuilder.addQueryParameter("prefix", prefix)
            }
            if (!continuationToken.isNullOrEmpty()) {
                urlBuilder.addQueryParameter("continuation-token", continuationToken)
            }
            val req = signRequest(
                method = "GET",
                urlString = urlBuilder.build().toString(),
                config = config,
                payloadSha256 = EMPTY_SHA256,
                body = null
            )
            val xml = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("HF S3 ListObjectsV2 failed: HTTP ${resp.code}")
                }
                resp.body?.string().orEmpty()
            }

            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))

            var inContents = false
            var currentTag = ""
            var curKey = ""
            var curSize = 0L
            var curLastMod = ""
            var isTruncated = false
            var nextToken: String? = null

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        currentTag = parser.name.orEmpty()
                        if (currentTag == "Contents") {
                            inContents = true
                            curKey = ""
                            curSize = 0L
                            curLastMod = ""
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val text = parser.text.orEmpty()
                        if (inContents) {
                            when (currentTag) {
                                "Key" -> curKey += text
                                "Size" -> curSize = text.trim().toLongOrNull() ?: curSize
                                "LastModified" -> curLastMod += text
                            }
                        } else {
                            when (currentTag) {
                                "IsTruncated" -> isTruncated = text.trim().equals("true", ignoreCase = true)
                                "NextContinuationToken" -> nextToken = (nextToken ?: "") + text
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val tag = parser.name.orEmpty()
                        if (tag == "Contents" && inContents) {
                            inContents = false
                            val bm = blobRegex.find(curKey)
                            if (bm != null) {
                                val id = bm.groupValues[1].lowercase()
                                val ts = isoFormats.firstNotNullOfOrNull { fmt ->
                                    runCatching { fmt.parse(curLastMod.trim())?.time }.getOrNull()
                                } ?: System.currentTimeMillis()
                                blobs[id] = curSize to ts
                            } else {
                                val tm = thumbRegex.find(curKey)
                                if (tm != null) {
                                    thumbs.add(tm.groupValues[1].lowercase())
                                }
                            }
                        }
                        currentTag = ""
                    }
                }
                eventType = parser.next()
            }

            continuationToken = if (isTruncated && !nextToken.isNullOrBlank()) nextToken?.trim() else null
        } while (continuationToken != null)

        return blobs to thumbs
    }

    private fun signRequest(
        method: String,
        urlString: String,
        config: HfS3Config,
        payloadSha256: String,
        body: RequestBody?
    ): Request {
        val httpUrl = urlString.toHttpUrl()
        val now = Date()
        val amzDate = amzDateFormat().format(now)
        val dateStamp = dateStampFormat().format(now)

        val hostHeader = if (httpUrl.port != 443 && httpUrl.port != 80) {
            "${httpUrl.host}:${httpUrl.port}"
        } else {
            httpUrl.host
        }

        val canonicalUri = httpUrl.encodedPath.ifEmpty { "/" }
        val canonicalQuery = httpUrl.queryParameterNames
            .sorted()
            .joinToString("&") { name ->
                val value = httpUrl.queryParameter(name).orEmpty()
                "${urlEncode(name)}=${urlEncode(value)}"
            }

        val canonicalHeaders =
            "host:$hostHeader\n" +
                "x-amz-content-sha256:$payloadSha256\n" +
                "x-amz-date:$amzDate\n"
        val signedHeaders = "host;x-amz-content-sha256;x-amz-date"

        val canonicalRequest = buildString {
            append(method).append('\n')
            append(canonicalUri).append('\n')
            append(canonicalQuery).append('\n')
            append(canonicalHeaders).append('\n')
            append(signedHeaders).append('\n')
            append(payloadSha256)
        }

        val credentialScope = "$dateStamp/${config.region}/s3/aws4_request"
        val stringToSign = buildString {
            append("AWS4-HMAC-SHA256\n")
            append(amzDate).append('\n')
            append(credentialScope).append('\n')
            append(sha256Hex(canonicalRequest.toByteArray(StandardCharsets.UTF_8)))
        }

        val signingKey = getSignatureKey(config.secretKey, dateStamp, config.region, "s3")
        val signature = bytesToHex(hmacSha256(signingKey, stringToSign))
        val authorizationHeader =
            "AWS4-HMAC-SHA256 Credential=${config.accessKey}/$credentialScope, " +
                "SignedHeaders=$signedHeaders, Signature=$signature"

        val builder = Request.Builder()
            .url(httpUrl)
            .header("Host", hostHeader)
            .header("x-amz-date", amzDate)
            .header("x-amz-content-sha256", payloadSha256)
            .header("Authorization", authorizationHeader)

        return when (method) {
            "PUT" -> builder.put(body ?: error("PUT requires body")).build()
            "HEAD" -> builder.head().build()
            "DELETE" -> builder.delete().build()
            else -> builder.get().build()
        }
    }

    private fun getSignatureKey(
        secretKey: String,
        dateStamp: String,
        regionName: String,
        serviceName: String
    ): ByteArray {
        val kSecret = ("AWS4$secretKey").toByteArray(StandardCharsets.UTF_8)
        val kDate = hmacSha256(kSecret, dateStamp)
        val kRegion = hmacSha256(kDate, regionName)
        val kService = hmacSha256(kRegion, serviceName)
        return hmacSha256(kService, "aws4_request")
    }

    private fun hmacSha256(key: ByteArray, data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data.toByteArray(StandardCharsets.UTF_8))
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return bytesToHex(digest)
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val hexChars = CharArray(bytes.size * 2)
        val hexArray = "0123456789abcdef".toCharArray()
        for (j in bytes.indices) {
            val v = bytes[j].toInt() and 0xFF
            hexChars[j * 2] = hexArray[v ushr 4]
            hexChars[j * 2 + 1] = hexArray[v and 0x0F]
        }
        return String(hexChars)
    }

    private fun urlEncode(value: String): String {
        return java.net.URLEncoder.encode(value, "UTF-8")
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~")
    }

    private fun amzDateFormat(): SimpleDateFormat =
        SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

    private fun dateStampFormat(): SimpleDateFormat =
        SimpleDateFormat("yyyyMMdd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

    companion object {
        private const val EMPTY_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    }
}