package com.example.storage

import android.content.Context
import com.example.crypto.VaultCrypto
import java.io.File

data class StorageBreakdown(
    val rootPath: String,
    val usingExternalAppStorage: Boolean,
    val blobsBytes: Long,
    val thumbsBytes: Long,
    val stagingBytes: Long,
    val dbBytes: Long
) {
    val totalBytes: Long
        get() = blobsBytes + thumbsBytes + stagingBytes + dbBytes
}

/**
 * Manages MAXXENDATA's dedicated `/storages` directory hierarchy:
 * - storages/blobs/   (encrypted .mxd media files)
 * - storages/thumbs/  (encrypted .thumb.mxd thumbnails)
 * - storages/staging/ (ephemeral decryption/capture staging, wiped on close/lock)
 * - storages/db/      (Room SQLite vault database)
 */
class VaultStorageManager(
    private val context: Context,
    private val prefs: EncryptedVaultPreferences
) {

    fun activeStoragesRoot(): File {
        val useExternal = prefs.useExternalAppStorage
        val baseDir = if (useExternal) {
            context.getExternalFilesDir(null) ?: context.filesDir
        } else {
            context.filesDir
        }
        return File(baseDir, "storages").apply { mkdirs() }
    }

    fun blobsDir(): File = File(activeStoragesRoot(), "blobs").apply { mkdirs() }
    fun thumbsDir(): File = File(activeStoragesRoot(), "thumbs").apply { mkdirs() }
    fun stagingDir(): File = File(activeStoragesRoot(), "staging").apply { mkdirs() }

    /**
     * Room DB stays in internal storages/db/ for reliability across external storage mounts,
     * while blobs/thumbs/staging can optionally use app-scoped external storages/.
     */
    fun dbDir(): File = File(File(context.filesDir, "storages"), "db").apply { mkdirs() }

    fun ensureDirectories() {
        blobsDir()
        thumbsDir()
        stagingDir()
        dbDir()
    }

    fun blobFile(uuid: String): File = File(blobsDir(), "$uuid.mxd")
    fun thumbFile(uuid: String): File = File(thumbsDir(), "$uuid.thumb.mxd")
    fun stagingFile(filename: String): File {
        val safeName = filename.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(stagingDir(), safeName)
    }

    fun manifestCacheFile(): File = File(dbDir(), "manifest.enc")

    fun purgeStaging(): Int {
        val dir = stagingDir()
        var wiped = 0
        dir.listFiles()?.forEach { file ->
            if (file.isFile) {
                VaultCrypto.secureWipeFile(file)
                wiped++
            } else if (file.isDirectory) {
                file.deleteRecursively()
                wiped++
            }
        }
        return wiped
    }

    fun getStorageBreakdown(): StorageBreakdown {
        ensureDirectories()
        return StorageBreakdown(
            rootPath = activeStoragesRoot().absolutePath,
            usingExternalAppStorage = prefs.useExternalAppStorage,
            blobsBytes = dirSize(blobsDir()),
            thumbsBytes = dirSize(thumbsDir()),
            stagingBytes = dirSize(stagingDir()),
            dbBytes = dirSize(dbDir())
        )
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.listFiles()?.forEach { child ->
            total += if (child.isDirectory) dirSize(child) else child.length()
        }
        return total
    }
}
