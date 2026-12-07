package com.example.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import org.json.JSONArray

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
    val localOriginalDeleted: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val placeName: String = "",
    val cameraModel: String = "",
    val subSecTimeMs: Int = 0,
    val burstGroupId: String = "",
    val aiTagsJson: String = "[]",
    val aiCaption: String = "",
    val aiCategory: String = "",
    val aestheticScore: Float = 0.5f,
    val highlightStartMs: Long = 0L,
    val highlightEndMs: Long = 0L,
    val is3DCapable: Boolean = false,
    val subjectBoxJson: String = "",
    val aiIndexedAt: Long? = null
) {
    val protectionCount: Int
        get() = listOf(localStored, pcSynced, hfSynced).count { it }

    val isFullyBackedUpRemotely: Boolean
        get() = pcSynced && hfSynced

    fun aiTagsList(): List<String> {
        if (aiTagsJson.isBlank() || aiTagsJson == "[]") return emptyList()
        return runCatching {
            val arr = JSONArray(aiTagsJson)
            (0 until arr.length()).mapNotNull { idx ->
                arr.optString(idx).trim().takeIf { it.isNotEmpty() }
            }
        }.getOrElse { emptyList() }
    }

    fun subjectBoxCoords(): List<Float>? {
        if (subjectBoxJson.isBlank()) return null
        return runCatching {
            val arr = JSONArray(subjectBoxJson)
            if (arr.length() != 4) return null
            (0 until 4).map { arr.optDouble(it, 0.0).toFloat() }
        }.getOrNull()
    }
}
