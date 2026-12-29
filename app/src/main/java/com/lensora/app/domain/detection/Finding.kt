package com.lensora.app.domain.detection

import java.util.UUID

enum class InvestigationStatus(val label: String) {
    INVESTIGATING("Investigating"),
    CONFIRMED("Confirmed by manual inspection"),
    FALSE_POSITIVE("False positive"),
    DISMISSED("Dismissed")
}

data class Finding(
    val id: String = UUID.randomUUID().toString(),
    val sessionId: String,
    val source: DetectionSource,
    val evidenceType: EvidenceType,
    val observation: String,
    val explanation: String,
    val timestamp: Long,
    val confidence: Float? = null,
    val priority: ValidationStatus = ValidationStatus.UNVERIFIED,
    val hardwareStatus: HardwareSupport = HardwareSupport.AVAILABLE,
    val supportsCameraFinding: Boolean = false,
    val investigationStatus: InvestigationStatus = InvestigationStatus.INVESTIGATING,
    val deviceInfo: String? = null,
    val coordinates: FloatArray? = null,
    val limitations: String? = null
)
