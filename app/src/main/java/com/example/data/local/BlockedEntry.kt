package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "blocked_entries")
data class BlockedEntry(
    @PrimaryKey val id: String, // e.g. "profile:midjourney" ou "topic:deepfake"
    val type: String, // "PROFILE" ou "TOPIC"
    val value: String, // e.g. "midjourney"
    val source: String = "COMMUNITY", // "LOCAL" ou "COMMUNITY"
    val timestampMs: Long = System.currentTimeMillis(),
)
