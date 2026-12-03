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
}
