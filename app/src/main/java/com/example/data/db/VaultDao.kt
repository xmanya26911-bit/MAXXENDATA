package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface VaultDao {
    @Query("SELECT * FROM media_items ORDER BY captureTimestamp DESC")
    fun observeAllMedia(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE uuid = :uuid LIMIT 1")
    fun observeMediaByUuid(uuid: String): Flow<MediaItemEntity?>

    @Query("SELECT * FROM media_items ORDER BY captureTimestamp DESC")
    suspend fun getAllMediaOnce(): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE uuid = :uuid LIMIT 1")
    suspend fun getByUuid(uuid: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE dedupId = :dedupId LIMIT 1")
    suspend fun getByDedupId(dedupId: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE LOWER(dedupId) = LOWER(:dedupId)")
    suspend fun getAllByDedupId(dedupId: String): List<MediaItemEntity>

    @Query("DELETE FROM media_items WHERE uuid = :uuid")
    suspend fun deleteByUuid(uuid: String)

    @Query("DELETE FROM media_items WHERE LOWER(dedupId) = LOWER(:dedupId)")
    suspend fun deleteByDedupId(dedupId: String)

    @Query("SELECT * FROM media_items WHERE pc_synced = 0 AND local_stored = 1 ORDER BY captureTimestamp DESC")
    suspend fun getPendingPcSync(): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE hf_synced = 0 AND local_stored = 1 ORDER BY captureTimestamp DESC")
    suspend fun getPendingHfSync(): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE github_ledger_synced = 0 ORDER BY captureTimestamp DESC")
    suspend fun getPendingGithubLedgerSync(): List<MediaItemEntity>

    @Query(
        "SELECT * FROM media_items WHERE pc_synced = 1 AND hf_synced = 1 " +
            "AND localOriginalDeleted = 0 " +
            "AND sourceUri IS NOT NULL ORDER BY captureTimestamp DESC"
    )
    suspend fun getSafeFreeUpEligible(): List<MediaItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMedia(item: MediaItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MediaItemEntity>)

    @Query("UPDATE media_items SET uploadProgress = :progress WHERE uuid = :uuid")
    suspend fun updateUploadProgress(uuid: String, progress: Int)

    @Query("UPDATE media_items SET pc_synced = 1, uploadProgress = 100, lastSyncError = NULL, lastSyncAttemptAt = :now WHERE uuid = :uuid")
    suspend fun markPcSynced(uuid: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE media_items SET hf_synced = 1, uploadProgress = 100, lastSyncError = NULL, lastSyncAttemptAt = :now WHERE uuid = :uuid")
    suspend fun markHfSynced(uuid: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE media_items SET github_ledger_synced = 1, lastSyncAttemptAt = :now")
    suspend fun markAllGithubLedgerSynced(now: Long = System.currentTimeMillis())

    @Query("UPDATE media_items SET local_stored = 1, encryptedSizeBytes = :encryptedSize, blobSha256 = :blobSha256 WHERE uuid = :uuid")
    suspend fun markLocalRestored(uuid: String, encryptedSize: Long, blobSha256: String)

    @Query("UPDATE media_items SET localOriginalDeleted = 1, sourceUri = NULL WHERE uuid = :uuid")
    suspend fun markOriginalDeleted(uuid: String)

    @Query("UPDATE media_items SET lastSyncError = :error, lastSyncAttemptAt = :now WHERE uuid = :uuid")
    suspend fun updateSyncError(uuid: String, error: String?, now: Long = System.currentTimeMillis())

    @Query("SELECT * FROM sync_logs ORDER BY timestamp DESC LIMIT 50")
    fun observeRecentLogs(): Flow<List<SyncLogEntity>>

    @Insert
    suspend fun insertLog(log: SyncLogEntity)

    @Query("DELETE FROM sync_logs WHERE id NOT IN (SELECT id FROM sync_logs ORDER BY timestamp DESC LIMIT 100)")
    suspend fun trimOldLogs()
}