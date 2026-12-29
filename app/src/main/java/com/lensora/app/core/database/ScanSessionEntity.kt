package com.lensora.app.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "scan_sessions")
data class ScanSessionEntity(
    @PrimaryKey val id: String,
    val startedAt: Long,
    val finishedAt: Long?,
    val durationMs: Long?,
    val status: String,
    val classification: String,
    val summary: String,
    val notes: String
)
