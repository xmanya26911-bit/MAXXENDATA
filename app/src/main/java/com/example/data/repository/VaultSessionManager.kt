package com.example.data.repository

import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import com.example.crypto.VaultCrypto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Holds the unlocked 256-bit Master Key and decrypted thumbnail cache exclusively in RAM.
 * Zeroes key material and evicts all decrypted thumbnails immediately upon vault lock.
 */
class VaultSessionManager {

    private var masterKeyBytes: ByteArray? = null

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private val thumbCache = object : LruCache<String, ImageBitmap>(
        (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceIn(16_384, 65_536)
    ) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            return ((value.width.toLong() * value.height.toLong() * 4L) / 1024L)
                .toInt()
                .coerceAtLeast(1)
        }
    }

    @Synchronized
    fun unlock(derivedMasterKey: ByteArray) {
        require(derivedMasterKey.size == 32) { "Expected 256-bit master key" }
        VaultCrypto.secureZero(masterKeyBytes)
        masterKeyBytes = derivedMasterKey.copyOf()
        _isUnlocked.value = true
    }

    @Synchronized
    fun lock() {
        VaultCrypto.secureZero(masterKeyBytes)
        masterKeyBytes = null
        thumbCache.evictAll()
        _isUnlocked.value = false
    }

    @Synchronized
    fun getMasterKeyCopy(): ByteArray? {
        return masterKeyBytes?.copyOf()
    }

    fun getCachedThumbnail(uuid: String): ImageBitmap? = thumbCache.get(uuid)

    fun putCachedThumbnail(uuid: String, bitmap: ImageBitmap) {
        thumbCache.put(uuid, bitmap)
    }

    fun removeCachedThumbnail(uuid: String) {
        thumbCache.remove(uuid)
    }
}
