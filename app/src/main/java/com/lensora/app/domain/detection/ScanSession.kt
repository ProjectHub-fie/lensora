package com.lensora.app.domain.detection

import java.util.UUID

enum class SessionStatus(val label: String) {
    COMPLETED("Completed"),
    RUNNING("Running"),
    CANCELLED("Cancelled"),
    FAILED("Failed")
}

data class ScanSession(
    val id: String = UUID.randomUUID().toString(),
    val startedAt: Long,
    val finishedAt: Long? = null,
    val durationMs: Long? = null,
    val status: SessionStatus = SessionStatus.RUNNING,
    val classification: ConfidenceTier = ConfidenceTier.UNVERIFIED,
    val summary: String = "",
    val notes: String = "",
    val findings: List<Finding> = emptyList(),
    val moduleStatus: Map<DetectionSource, ModuleRunStatus> = emptyMap()
)
