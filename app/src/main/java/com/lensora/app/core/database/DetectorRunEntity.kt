package com.lensora.app.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Index

@Entity(
    tableName = "detector_runs",
    indices = [Index(value = ["sessionId"])]
)
data class DetectorRunEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val source: String,
    val status: String,
    val startedAt: Long,
    val finishedAt: Long?,
    val message: String?
)
