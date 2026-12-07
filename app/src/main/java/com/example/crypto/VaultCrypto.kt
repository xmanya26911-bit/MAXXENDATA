package com.example.crypto

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class KdfAlgorithm(val wireName: String) {
    PBKDF2_SHA256("pbkdf2"),
    ARGON2ID("argon2id");

    companion object {
        fun fromWireName(value: String?): KdfAlgorithm {
            return when (value?.lowercase()?.trim()) {
                "argon2id", "argon2" -> ARGON2ID
                else -> PBKDF2_SHA256
            }
        }
    }
}

data class KdfParams(
    val algorithm: KdfAlgorithm = KdfAlgorithm.PBKDF2_SHA256,
    val saltHex: String = DEFAULT_SALT_HEX,
    val pbkdf2Iterations: Int = 310_000,
    val argon2MemoryKiB: Int = 65_536,
    val argon2Iterations: Int = 3,
    val argon2Parallelism: Int = 1
) {
    fun saltBytes(): ByteArray = VaultCrypto.hexToBytes(saltHex)

    companion object {
        // 16-byte default salt if user initializes a fresh vault before pairing with PC
        const val DEFAULT_SALT_HEX = "4d415858454e444154415f56315f5341"
    }
}

data class EncryptedFileResult(
    val encryptedSizeBytes: Long,
    val blobSha256: String
)

data class SniffedMediaInfo(
    val mimeType: String,
    val ext: String,
    val isVideo: Boolean
)

/**
 * Exact zero-knowledge cryptography compatible with the PC Vault:
 * - Master Key: 256-bit (32 bytes) derived via PBKDF2-HMAC-SHA256 or Argon2id with shared salt
 * - Cipher Format: [4-byte "MXD1"][12-byte random IV][16-byte GCM tag][ciphertext]
 * - Deduplication ID: HMAC-SHA256(masterKey, plaintextBytes) streamed in 64 KB chunks
 */
object VaultCrypto {

    val MAGIC_HEADER: ByteArray = "MXD1".toByteArray(StandardCharsets.US_ASCII)
    const val HEADER_MAGIC_LEN = 4
    const val IV_LEN = 12
    const val GCM_TAG_LEN = 16
    const val TOTAL_HEADER_LEN = HEADER_MAGIC_LEN + IV_LEN + GCM_TAG_LEN // 32 bytes
    private const val STREAM_CHUNK_SIZE = 64 * 1024

    private val secureRandom = SecureRandom()

    fun generateRandomSaltHex(byteLength: Int = 16): String {
        val bytes = ByteArray(byteLength)
        secureRandom.nextBytes(bytes)
        return bytesToHex(bytes)
    }

    fun deriveMasterKey(passphrase: CharArray, params: KdfParams): ByteArray {
        val salt = params.saltBytes()
        require(salt.isNotEmpty()) { "Salt must not be empty" }
        return when (params.algorithm) {
            KdfAlgorithm.PBKDF2_SHA256 -> {
                val spec = PBEKeySpec(
                    passphrase,
                    salt,
                    params.pbkdf2Iterations.coerceAtLeast(10_000),
                    256
                )
                try {
                    val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    factory.generateSecret(spec).encoded
                } finally {
                    spec.clearPassword()
                }
            }
            KdfAlgorithm.ARGON2ID -> {
                val passwordBytes = charsToUtf8Bytes(passphrase)
                try {
                    val builder = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                        .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                        .withSalt(salt)
                        .withMemoryAsKB(params.argon2MemoryKiB.coerceAtLeast(8_192))
                        .withIterations(params.argon2Iterations.coerceAtLeast(1))
                        .withParallelism(params.argon2Parallelism.coerceAtLeast(1))
                    val generator = Argon2BytesGenerator()
                    generator.init(builder.build())
                    val output = ByteArray(32)
                    generator.generateBytes(passwordBytes, output, 0, output.size)
                    output
                } finally {
                    secureZero(passwordBytes)
                }
            }
        }
    }

    fun computeKeyVerifier(masterKey: ByteArray): String {
        require(masterKey.size == 32) { "Master key must be 256-bit" }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(masterKey, "HmacSHA256"))
        val digest = mac.doFinal("MAXXENDATA_KEY_VERIFIER_V1".toByteArray(StandardCharsets.UTF_8))
        return bytesToHex(digest)
    }

    /**
     * Streaming HMAC-SHA256(masterKey, plaintextBytes) in 64 KB chunks to prevent OOM on 4K videos.
     */
    fun computeStreamingDedupId(inputStream: InputStream, masterKey: ByteArray): String {
        require(masterKey.size == 32) { "Master key must be 256-bit" }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(masterKey, "HmacSHA256"))
        val buffer = ByteArray(STREAM_CHUNK_SIZE)
        var read: Int
        while (inputStream.read(buffer).also { read = it } != -1) {
            if (read > 0) {
                mac.update(buffer, 0, read)
            }
        }
        return bytesToHex(mac.doFinal())
    }

    fun computeStreamingSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(STREAM_CHUNK_SIZE)
        FileInputStream(file).use { fis ->
            var read: Int
            while (fis.read(buffer).also { read = it } != -1) {
                if (read > 0) {
                    digest.update(buffer, 0, read)
                }
            }
        }
        return bytesToHex(digest.digest())
    }

    /**
     * Encrypts plaintext stream to MXD1 file format in constant memory:
     * [4-byte "MXD1"][12-byte random IV][16-byte GCM tag][ciphertext]
     */
    fun encryptStreamToMxd(
        inputStream: InputStream,
        outputFile: File,
        masterKey: ByteArray
    ): EncryptedFileResult {
        require(masterKey.size == 32) { "Master key must be 256-bit" }
        outputFile.parentFile?.mkdirs()

        val iv = ByteArray(IV_LEN)
        secureRandom.nextBytes(iv)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(masterKey, "AES"), GCMParameterSpec(128, iv))

        val tempFile = File(outputFile.parentFile, "${outputFile.name}.tmp")
        try {
            RandomAccessFile(tempFile, "rw").use { raf ->
                raf.setLength(0L)
                // Reserve 32-byte MXD1 header
                raf.write(MAGIC_HEADER)
                raf.write(iv)
                raf.write(ByteArray(GCM_TAG_LEN))

                val buffer = ByteArray(STREAM_CHUNK_SIZE)
                var read: Int
                while (inputStream.read(buffer).also { read = it } != -1) {
                    if (read > 0) {
                        val encryptedChunk = cipher.update(buffer, 0, read)
                        if (encryptedChunk != null && encryptedChunk.isNotEmpty()) {
                            raf.write(encryptedChunk)
                        }
                    }
                }

                // Java AES/GCM doFinal() emits [remaining ciphertext || 16-byte GCM tag]
                val finalBlock = cipher.doFinal()
                require(finalBlock.size >= GCM_TAG_LEN) { "Invalid GCM output size" }
                val remainingCipherLen = finalBlock.size - GCM_TAG_LEN
                if (remainingCipherLen > 0) {
                    raf.write(finalBlock, 0, remainingCipherLen)
                }
                // Seek to offset 16 and write the 16-byte GCM tag
                raf.seek((HEADER_MAGIC_LEN + IV_LEN).toLong())
                raf.write(finalBlock, remainingCipherLen, GCM_TAG_LEN)
            }

            if (outputFile.exists()) outputFile.delete()
            check(tempFile.renameTo(outputFile)) { "Failed to finalize encrypted MXD1 file" }

            val sha256 = computeStreamingSha256(outputFile)
            return EncryptedFileResult(
                encryptedSizeBytes = outputFile.length(),
                blobSha256 = sha256
            )
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    fun encryptBytesToMxd(plaintext: ByteArray, masterKey: ByteArray): ByteArray {
        require(masterKey.size == 32) { "Master key must be 256-bit" }
        val iv = ByteArray(IV_LEN)
        secureRandom.nextBytes(iv)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(masterKey, "AES"), GCMParameterSpec(128, iv))
        val gcmOutput = cipher.doFinal(plaintext)
        val ciphertextLen = gcmOutput.size - GCM_TAG_LEN

        val result = ByteArray(TOTAL_HEADER_LEN + ciphertextLen)
        System.arraycopy(MAGIC_HEADER, 0, result, 0, HEADER_MAGIC_LEN)
        System.arraycopy(iv, 0, result, HEADER_MAGIC_LEN, IV_LEN)
        System.arraycopy(gcmOutput, ciphertextLen, result, HEADER_MAGIC_LEN + IV_LEN, GCM_TAG_LEN)
        if (ciphertextLen > 0) {
            System.arraycopy(gcmOutput, 0, result, TOTAL_HEADER_LEN, ciphertextLen)
        }
        return result
    }

    fun decryptMxdToBytes(mxdBytes: ByteArray, masterKey: ByteArray): ByteArray {
        require(masterKey.size == 32) { "Master key must be 256-bit" }
        require(mxdBytes.size >= TOTAL_HEADER_LEN) { "Corrupted MXD1 payload: too short" }
        for (i in 0 until HEADER_MAGIC_LEN) {
            require(mxdBytes[i] == MAGIC_HEADER[i]) { "Invalid MXD1 magic header" }
        }

        val iv = mxdBytes.copyOfRange(HEADER_MAGIC_LEN, HEADER_MAGIC_LEN + IV_LEN)
        val tag = mxdBytes.copyOfRange(HEADER_MAGIC_LEN + IV_LEN, TOTAL_HEADER_LEN)
        val ciphertextLen = mxdBytes.size - TOTAL_HEADER_LEN

        // Reassemble [ciphertext || tag] for Java AES/GCM DECRYPT_MODE
        val cipherInput = ByteArray(ciphertextLen + GCM_TAG_LEN)
        if (ciphertextLen > 0) {
            System.arraycopy(mxdBytes, TOTAL_HEADER_LEN, cipherInput, 0, ciphertextLen)
        }
        System.arraycopy(tag, 0, cipherInput, ciphertextLen, GCM_TAG_LEN)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(masterKey, "AES"), GCMParameterSpec(128, iv))
        return cipher.doFinal(cipherInput)
    }

    /**
     * Streams decryption of a large .mxd file into a destination file in constant memory,
     * verifying the AES-256-GCM authentication tag at doFinal().
     */
    fun decryptMxdFileToFile(mxdFile: File, outFile: File, masterKey: ByteArray) {
        require(masterKey.size == 32) { "Master key must be 256-bit" }
        require(mxdFile.length() >= TOTAL_HEADER_LEN) { "Invalid MXD1 file size" }
        outFile.parentFile?.mkdirs()

        FileInputStream(mxdFile).use { fis ->
            val header = ByteArray(TOTAL_HEADER_LEN)
            var headerRead = 0
            while (headerRead < TOTAL_HEADER_LEN) {
                val r = fis.read(header, headerRead, TOTAL_HEADER_LEN - headerRead)
                require(r != -1) { "Unexpected EOF reading MXD1 header" }
                headerRead += r
            }
            for (i in 0 until HEADER_MAGIC_LEN) {
                require(header[i] == MAGIC_HEADER[i]) { "Invalid MXD1 magic header" }
            }
            val iv = header.copyOfRange(HEADER_MAGIC_LEN, HEADER_MAGIC_LEN + IV_LEN)
            val tag = header.copyOfRange(HEADER_MAGIC_LEN + IV_LEN, TOTAL_HEADER_LEN)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(masterKey, "AES"), GCMParameterSpec(128, iv))

            try {
                outFile.outputStream().use { fos ->
                    val buffer = ByteArray(STREAM_CHUNK_SIZE)
                    var read: Int
                    while (fis.read(buffer).also { read = it } != -1) {
                        if (read > 0) {
                            val plainChunk = cipher.update(buffer, 0, read)
                            if (plainChunk != null && plainChunk.isNotEmpty()) {
                                fos.write(plainChunk)
                            }
                        }
                    }
                    // Feed the 16-byte GCM tag and finalize authentication
                    val finalChunk = cipher.doFinal(tag)
                    if (finalChunk != null && finalChunk.isNotEmpty()) {
                        fos.write(finalChunk)
                    }
                    fos.flush()
                }
            } catch (t: Throwable) {
                secureWipeFile(outFile)
                throw t
            }
        }
    }

    fun secureZero(bytes: ByteArray?) {
        if (bytes != null) {
            bytes.fill(0)
        }
    }

    fun secureWipeFile(file: File?) {
        if (file == null || !file.exists()) return
        try {
            val len = file.length()
            if (len > 0 && len <= 16 * 1024 * 1024) {
                RandomAccessFile(file, "rw").use { raf ->
                    raf.seek(0)
                    val zeros = ByteArray(minOf(len.toInt(), 64 * 1024))
                    var remaining = len
                    while (remaining > 0) {
                        val toWrite = minOf(remaining, zeros.size.toLong()).toInt()
                        raf.write(zeros, 0, toWrite)
                        remaining -= toWrite
                    }
                }
            }
        } catch (_: Throwable) {
            // Best-effort overwrite before delete
        } finally {
            file.delete()
        }
    }

    fun bytesToHex(bytes: ByteArray): String {
        val hexChars = CharArray(bytes.size * 2)
        val hexArray = "0123456789abcdef".toCharArray()
        for (j in bytes.indices) {
            val v = bytes[j].toInt() and 0xFF
            hexChars[j * 2] = hexArray[v ushr 4]
            hexChars[j * 2 + 1] = hexArray[v and 0x0F]
        }
        return String(hexChars)
    }

    fun hexToBytes(hex: String): ByteArray {
        val cleaned = hex.trim().lowercase()
        require(cleaned.length % 2 == 0) { "Hex string must have even length" }
        return ByteArray(cleaned.length / 2) { i ->
            val idx = i * 2
            cleaned.substring(idx, idx + 2).toInt(16).toByte()
        }
    }

    private fun charsToUtf8Bytes(chars: CharArray): ByteArray {
        val byteBuffer = StandardCharsets.UTF_8.encode(CharBuffer.wrap(chars))
        val bytes = ByteArray(byteBuffer.remaining())
        byteBuffer.get(bytes)
        if (byteBuffer.hasArray()) {
            byteBuffer.array().fill(0)
        }
        return bytes
    }

    /**
     * Identifies photo/video container format from decrypted plaintext magic bytes, matching PC crypto.ts.
     */
    fun sniffMediaHeader(headerBytes: ByteArray): SniffedMediaInfo {
        if (headerBytes.size >= 3 &&
            (headerBytes[0].toInt() and 0xFF) == 0xFF &&
            (headerBytes[1].toInt() and 0xFF) == 0xD8 &&
            (headerBytes[2].toInt() and 0xFF) == 0xFF
        ) {
            return SniffedMediaInfo("image/jpeg", "jpg", false)
        }
        if (headerBytes.size >= 8 &&
            (headerBytes[0].toInt() and 0xFF) == 0x89 &&
            (headerBytes[1].toInt() and 0xFF) == 0x50 &&
            (headerBytes[2].toInt() and 0xFF) == 0x4E &&
            (headerBytes[3].toInt() and 0xFF) == 0x47
        ) {
            return SniffedMediaInfo("image/png", "png", false)
        }
        if (headerBytes.size >= 6) {
            val head6 = String(headerBytes, 0, 6, StandardCharsets.US_ASCII)
            if (head6 == "GIF87a" || head6 == "GIF89a") {
                return SniffedMediaInfo("image/gif", "gif", false)
            }
        }
        if (headerBytes.size >= 12 &&
            String(headerBytes, 0, 4, StandardCharsets.US_ASCII) == "RIFF" &&
            String(headerBytes, 8, 4, StandardCharsets.US_ASCII) == "WEBP"
        ) {
            return SniffedMediaInfo("image/webp", "webp", false)
        }
        if (headerBytes.size >= 12 &&
            String(headerBytes, 4, 4, StandardCharsets.US_ASCII) == "ftyp"
        ) {
            val brandWindow = String(
                headerBytes,
                8,
                minOf(headerBytes.size, 32) - 8,
                StandardCharsets.US_ASCII
            )
            if (Regex("(heic|heix|hevc|hevx|mif1|msf1)", RegexOption.IGNORE_CASE).containsMatchIn(brandWindow)) {
                return SniffedMediaInfo("image/heic", "heic", false)
            }
            if (Regex("avif", RegexOption.IGNORE_CASE).containsMatchIn(brandWindow)) {
                return SniffedMediaInfo("image/avif", "avif", false)
            }
            if (Regex("qt\\s\\s", RegexOption.IGNORE_CASE).containsMatchIn(brandWindow)) {
                return SniffedMediaInfo("video/quicktime", "mov", true)
            }
            return SniffedMediaInfo("video/mp4", "mp4", true)
        }
        if (headerBytes.size >= 4 &&
            (headerBytes[0].toInt() and 0xFF) == 0x1A &&
            (headerBytes[1].toInt() and 0xFF) == 0x45 &&
            (headerBytes[2].toInt() and 0xFF) == 0xDF &&
            (headerBytes[3].toInt() and 0xFF) == 0xA3
        ) {
            return SniffedMediaInfo("video/webm", "webm", true)
        }
        return SniffedMediaInfo("application/octet-stream", "bin", false)
    }

    fun sniffDecryptedFileHeader(file: File): SniffedMediaInfo {
        if (!file.exists() || file.length() == 0L) {
            return SniffedMediaInfo("application/octet-stream", "bin", false)
        }
        val buf = ByteArray(minOf(64L, file.length()).toInt())
        FileInputStream(file).use { fis ->
            var read = 0
            while (read < buf.size) {
                val r = fis.read(buf, read, buf.size - read)
                if (r == -1) break
                read += r
            }
        }
        return sniffMediaHeader(buf)
    }

    /**
     * Decrypts the first up to 64 plaintext bytes of an MXD1 stream using AES-CTR (J0+1 = IV || 0x00000002)
     * so remote blobs can be accurately classified as MP4/MOV/WEBM/JPEG/PNG from a 96-byte HTTP Range peek
     * without downloading full video files. Full download still verifies the GCM auth tag via decryptMxdFileToFile.
     */
    fun peekMxdHeaderFromBytes(mxdPrefixBytes: ByteArray, masterKey: ByteArray): SniffedMediaInfo {
        require(masterKey.size == 32) { "Master key must be 256-bit" }
        if (mxdPrefixBytes.size <= TOTAL_HEADER_LEN) {
            return SniffedMediaInfo("application/octet-stream", "bin", false)
        }
        for (i in 0 until HEADER_MAGIC_LEN) {
            if (mxdPrefixBytes[i] != MAGIC_HEADER[i]) {
                return SniffedMediaInfo("application/octet-stream", "bin", false)
            }
        }
        val iv = mxdPrefixBytes.copyOfRange(HEADER_MAGIC_LEN, HEADER_MAGIC_LEN + IV_LEN)
        val counterBlock = ByteArray(16)
        System.arraycopy(iv, 0, counterBlock, 0, IV_LEN)
        counterBlock[15] = 2

        val cipherLen = minOf(64, mxdPrefixBytes.size - TOTAL_HEADER_LEN)
        val ctrCipher = Cipher.getInstance("AES/CTR/NoPadding")
        ctrCipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(masterKey, "AES"), IvParameterSpec(counterBlock))
        val plainPrefix = ctrCipher.doFinal(mxdPrefixBytes, TOTAL_HEADER_LEN, cipherLen)
        return sniffMediaHeader(plainPrefix)
    }

    fun sniffMxdFileHeader(mxdFile: File, masterKey: ByteArray): SniffedMediaInfo {
        if (!mxdFile.exists() || mxdFile.length() <= TOTAL_HEADER_LEN) {
            return SniffedMediaInfo("application/octet-stream", "bin", false)
        }
        val len = minOf(96L, mxdFile.length()).toInt()
        val buf = ByteArray(len)
        FileInputStream(mxdFile).use { fis ->
            var read = 0
            while (read < len) {
                val r = fis.read(buf, read, len - read)
                if (r == -1) break
                read += r
            }
        }
        return peekMxdHeaderFromBytes(buf, masterKey)
    }
}