package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [BlockedEntry::class], version = 1, exportSchema = false)
abstract class ShieldLocalDatabase : RoomDatabase() {

    abstract fun blockedEntryDao(): BlockedEntryDao

    companion object {
        @Volatile
        private var INSTANCE: ShieldLocalDatabase? = null

        fun getInstance(context: Context): ShieldLocalDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ShieldLocalDatabase::class.java,
                    "shield_local_cache.db",
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
