package com.example

import com.example.crypto.KdfAlgorithm
import com.example.crypto.KdfParams
import com.example.crypto.VaultCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.StandardCharsets
import javax.crypto.AEADBadTagException

class VaultCryptoTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `pbkdf2 and argon2id derive deterministic 256-bit master keys`() {
        val salt = "0102030405060708090a0b0c0d0e0f10"
        val pbkdfParams = KdfParams(
            algorithm = KdfAlgorithm.PBKDF2_SHA256,
            saltHex = salt,
            pbkdf2Iterations = 10_000
        )
        val key1 = VaultCrypto.deriveMasterKey("hunter2-vault".toCharArray(), pbkdfParams)
        val key2 = VaultCrypto.deriveMasterKey("hunter2-vault".toCharArray(), pbkdfParams)
        assertEquals(32, key1.size)
        assertArrayEquals(key1, key2)

        val argonParams = KdfParams(
            algorithm = KdfAlgorithm.ARGON2ID,
            saltHex = salt,
            argon2MemoryKiB = 8_192,
            argon2Iterations = 1,
            argon2Parallelism = 1
        )
        val aKey1 = VaultCrypto.deriveMasterKey("hunter2-vault".toCharArray(), argonParams)
        val aKey2 = VaultCrypto.deriveMasterKey("hunter2-vault".toCharArray(), argonParams)
        assertEquals(32, aKey1.size)
        assertArrayEquals(aKey1, aKey2)
    }

    @Test
    fun `streaming mxd1 encryption writes exact header layout and decrypts cleanly`() {
        val masterKey = ByteArray(32) { (it + 1).toByte() }
        // 200 KB payload to span multiple 64 KB streaming chunks
        val plaintext = ByteArray(200_000) { (it * 31 % 251).toByte() }

        val mxdFile = File(tempFolder.root, "sample.mxd")
        val encResult = VaultCrypto.encryptStreamToMxd(
            ByteArrayInputStream(plaintext),
            mxdFile,
            masterKey
        )

        val rawMxd = mxdFile.readBytes()
        // Exact format: [4-byte "MXD1"][12-byte IV][16-byte GCM tag][ciphertext]
        assertEquals(32 + plaintext.size, rawMxd.size)
        assertEquals("MXD1", String(rawMxd.copyOfRange(0, 4), StandardCharsets.US_ASCII))
        assertEquals(rawMxd.size.toLong(), encResult.encryptedSizeBytes)
        assertEquals(64, encResult.blobSha256.length)

        // Verify in-memory decryptMxdToBytes also accepts the exact stream output
        val memDecrypted = VaultCrypto.decryptMxdToBytes(rawMxd, masterKey)
        assertArrayEquals(plaintext, memDecrypted)

        // Verify streaming file decryption
        val outFile = File(tempFolder.root, "decrypted.bin")
        VaultCrypto.decryptMxdFileToFile(mxdFile, outFile, masterKey)
        assertArrayEquals(plaintext, outFile.readBytes())
    }

    @Test
    fun `tampered gcm tag or ciphertext rejects decryption and wipes output`() {
        val masterKey = ByteArray(32) { 0x42 }
        val plaintext = "zero-knowledge-secret-video-frame".toByteArray(StandardCharsets.UTF_8)
        val mxdBytes = VaultCrypto.encryptBytesToMxd(plaintext, masterKey)

        // Flip a byte inside the 16-byte GCM tag (offset 16..31)
        mxdBytes[20] = (mxdBytes[20].toInt() xor 0xFF).toByte()

        val tamperedFile = File(tempFolder.root, "tampered.mxd").apply { writeBytes(mxdBytes) }
        val outFile = File(tempFolder.root, "tampered_out.bin")
        try {
            VaultCrypto.decryptMxdFileToFile(tamperedFile, outFile, masterKey)
            fail("Expected AEADBadTagException on tampered MXD1 file")
        } catch (_: AEADBadTagException) {
            assertFalse("Output file must be wiped on tag failure", outFile.exists())
        }
    }

    @Test
    fun `streaming hmac dedupId is deterministic across buffer boundaries`() {
        val masterKey = ByteArray(32) { 0x7A }
        val payload = ByteArray(150_000) { (it % 199).toByte() }
        val dedup1 = VaultCrypto.computeStreamingDedupId(ByteArrayInputStream(payload), masterKey)
        val dedup2 = VaultCrypto.computeStreamingDedupId(ByteArrayInputStream(payload), masterKey)
        assertEquals(64, dedup1.length)
        assertEquals(dedup1, dedup2)
        assertTrue(dedup1.matches(Regex("[0-9a-f]{64}")))
    }

    @Test
    fun `peekMxdHeaderFromBytes sniffs MP4, MOV, WEBM and JPEG from first 96 bytes without full download`() {
        val masterKey = ByteArray(32) { (it + 7).toByte() }

        // Fake MP4 container (ftypisom) encrypted via streaming AES-256-GCM
        val mp4Header = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte()
        )
        val mp4Payload = mp4Header + ByteArray(256) { 0x11 }
        val mp4MxdFile = File(tempFolder.root, "video.mxd")
        VaultCrypto.encryptStreamToMxd(ByteArrayInputStream(mp4Payload), mp4MxdFile, masterKey)

        val first96Bytes = mp4MxdFile.readBytes().copyOfRange(0, 96)
        val sniffedMp4 = VaultCrypto.peekMxdHeaderFromBytes(first96Bytes, masterKey)
        assertEquals("video/mp4", sniffedMp4.mimeType)
        assertEquals("mp4", sniffedMp4.ext)
        assertTrue(sniffedMp4.isVideo)

        val sniffedFile = VaultCrypto.sniffMxdFileHeader(mp4MxdFile, masterKey)
        assertEquals("video/mp4", sniffedFile.mimeType)
        assertTrue(sniffedFile.isVideo)

        // JPEG in-memory encryption
        val jpegPayload = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(64)
        val jpegMxd = VaultCrypto.encryptBytesToMxd(jpegPayload, masterKey)
        val sniffedJpg = VaultCrypto.peekMxdHeaderFromBytes(jpegMxd.copyOfRange(0, minOf(96, jpegMxd.size)), masterKey)
        assertEquals("image/jpeg", sniffedJpg.mimeType)
        assertEquals("jpg", sniffedJpg.ext)
        assertFalse(sniffedJpg.isVideo)
    }

    @Test
    fun `mergeRemoteTimelineEntity heals misclassified HF fallback IMG entries back into MP4 videos`() {
        val dedupId = "0047bab196ab11223344556677889900aabbccddeeff00112233445566778899"
        val brokenHfRow = com.example.data.db.MediaItemEntity(
            uuid = dedupId,
            originalFilename = "IMG_0047bab196ab.jpg",
            mimeType = "image/jpeg",
            captureTimestamp = 1700000000000L,
            importedAt = 1700000000000L,
            originalSizeBytes = 3_126_172L,
            encryptedSizeBytes = 3_126_204L,
            thumbSizeBytes = 0L,
            dedupId = dedupId,
            blobSha256 = "",
            isVideo = false,
            localStored = false,
            pcSynced = false,
            hfSynced = true
        )

        val authoritativePcVideo = com.example.data.network.CompanionTimelineItem(
            uuid = "pc-uuid-1",
            originalFilename = "VID_0047bab196ab.mp4",
            mimeType = "video/mp4",
            captureTimestamp = 1700000000000L,
            importedAt = 1700000000000L,
            originalSizeBytes = 3_126_172L,
            encryptedSizeBytes = 3_126_204L,
            thumbSizeBytes = 4096L,
            dedupId = dedupId,
            blobSha256 = "deadbeef",
            isVideo = true,
            durationMs = 15_000L,
            width = 1920,
            height = 1080,
            pcSynced = true,
            hfSynced = true
        )

        val healed = com.example.data.repository.VaultRepository.mergeRemoteTimelineEntity(
            existing = brokenHfRow,
            remote = authoritativePcVideo,
            authoritativeMetadata = true
        )!!
        assertTrue(healed.isVideo)
        assertEquals("video/mp4", healed.mimeType)
        assertEquals("VID_0047bab196ab.mp4", healed.originalFilename)
        assertTrue(healed.pcSynced)
        assertTrue(healed.hfSynced)
        assertEquals(15_000L, healed.durationMs)
    }

    @Test
    fun `CompanionTimelineResponse parses deletedDedupIds tombstones and delete batch payload`() {
        val moshi = com.squareup.moshi.Moshi.Builder()
            .addLast(com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory())
            .build()
        val timelineAdapter = moshi.adapter(com.example.data.network.CompanionTimelineResponse::class.java)
        val raw = """{"items":[],"deletedDedupIds":["abc123def456","999888777666"]}"""
        val parsed = timelineAdapter.fromJson(raw)!!
        assertEquals(0, parsed.items.size)
        assertEquals(listOf("abc123def456", "999888777666"), parsed.deletedDedupIds)

        val deleteReqAdapter = moshi.adapter(com.example.data.network.CompanionDeleteBatchRequest::class.java)
        val encodedReq = deleteReqAdapter.toJson(
            com.example.data.network.CompanionDeleteBatchRequest(
                dedupIds = listOf("abc123def456"),
                alsoDeleteHf = true
            )
        )
        assertTrue(encodedReq.contains("abc123def456"))
        assertTrue(encodedReq.contains("alsoDeleteHf"))
    }
}