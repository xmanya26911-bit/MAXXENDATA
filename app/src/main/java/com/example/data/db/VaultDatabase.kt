package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.storage.VaultStorageManager
import java.io.File

@Database(
    entities = [MediaItemEntity::class, SyncLogEntity::class],
    version = 1,
    exportSchema = false
)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun vaultDao(): VaultDao

    companion object {
        @Volatile
        private var INSTANCE: VaultDatabase? = null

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
            ).build()
        }
    }
}
