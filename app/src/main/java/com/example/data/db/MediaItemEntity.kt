package com.example.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "media_items",
    indices = [
        Index(value = ["dedupId"]),
        Index(value = ["captureTimestamp"])
    ]
)
data class MediaItemEntity(
    @PrimaryKey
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
    val sourceUri: String? = null,
    val isVideo: Boolean = false,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    @ColumnInfo(name = "local_stored")
    val localStored: Boolean = true,
    @ColumnInfo(name = "pc_synced")
    val pcSynced: Boolean = false,
    @ColumnInfo(name = "hf_synced")
    val hfSynced: Boolean = false,
    @ColumnInfo(name = "github_ledger_synced")
    val githubLedgerSynced: Boolean = false,
    val lastSyncAttemptAt: Long? = null,
    val lastSyncError: String? = null,
    val uploadProgress: Int = 0,
    val localOriginalDeleted: Boolean = false
) {
    val protectionCount: Int
        get() = listOf(localStored, pcSynced, hfSynced, githubLedgerSynced).count { it }

    val isFullyBackedUpRemotely: Boolean
        get() = pcSynced && hfSynced && githubLedgerSynced
}
