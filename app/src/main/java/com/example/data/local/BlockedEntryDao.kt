package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BlockedEntryDao {

    @Query("SELECT * FROM blocked_entries ORDER BY timestampMs DESC")
    fun getAllEntriesFlow(): Flow<List<BlockedEntry>>

    @Query("SELECT * FROM blocked_entries")
    suspend fun getAllEntries(): List<BlockedEntry>

    @Query("SELECT value FROM blocked_entries WHERE type = 'PROFILE'")
    suspend fun getAllProfiles(): List<String>

    @Query("SELECT value FROM blocked_entries WHERE type = 'TOPIC'")
    suspend fun getAllTopics(): List<String>

    @Query("SELECT id FROM blocked_entries")
    suspend fun getAllIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(entry: BlockedEntry): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIfMissing(entries: List<BlockedEntry>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntry(entry: BlockedEntry)

    @Query("DELETE FROM blocked_entries WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM blocked_entries")
    fun getCountFlow(): Flow<Int>
}
