package com.lensora.app.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Index

@Entity(
    tableName = "scan_findings",
    indices = [Index(value = ["sessionId"])]
)
data class FindingEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val source: String,
    val evidenceType: String,
    val observation: String,
    val explanation: String,
    val timestamp: Long,
    val confidence: Float?,
    val priority: String,
    val hardwareStatus: String,
    val supportsCameraFinding: Boolean,
    val investigationStatus: String,
    val deviceInfo: String?,
    val coords: String?,
    val limitations: String?
)
