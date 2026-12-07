package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.storage.VaultStorageManager
import java.io.File

@Database(
    entities = [MediaItemEntity::class, SyncLogEntity::class],
    version = 2,
    exportSchema = false
)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun vaultDao(): VaultDao

    companion object {
        @Volatile
        private var INSTANCE: VaultDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val alters = listOf(
                    "ALTER TABLE media_items ADD COLUMN latitude REAL",
                    "ALTER TABLE media_items ADD COLUMN longitude REAL",
                    "ALTER TABLE media_items ADD COLUMN placeName TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE media_items ADD COLUMN cameraModel TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE media_items ADD COLUMN subSecTimeMs INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE media_items ADD COLUMN burstGroupId TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE media_items ADD COLUMN aiTagsJson TEXT NOT NULL DEFAULT '[]'",
                    "ALTER TABLE media_items ADD COLUMN aiCaption TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE media_items ADD COLUMN aiCategory TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE media_items ADD COLUMN aestheticScore REAL NOT NULL DEFAULT 0.5",
                    "ALTER TABLE media_items ADD COLUMN highlightStartMs INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE media_items ADD COLUMN highlightEndMs INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE media_items ADD COLUMN is3DCapable INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE media_items ADD COLUMN subjectBoxJson TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE media_items ADD COLUMN aiIndexedAt INTEGER"
                )
                alters.forEach { sql -> db.execSQL(sql) }
            }
        }

        fun getInstance(context: Context, storageManager: VaultStorageManager): VaultDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context, storageManager).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(
            context: Context,
            storageManager: VaultStorageManager
        ): VaultDatabase {
            val dbFile = File(storageManager.dbDir(), "maxxendata_vault.db")
            return Room.databaseBuilder(
                context.applicationContext,
                VaultDatabase::class.java,
                dbFile.absolutePath
            )
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
