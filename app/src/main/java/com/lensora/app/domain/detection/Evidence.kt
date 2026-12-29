package com.lensora.app.domain.detection

import java.util.UUID

/**
 * How well an observation is understood. This is an investigation priority for
 * the evidence itself - never proof that a hidden camera exists.
 */
enum class ValidationStatus(val label: String, val rank: Int) {
    UNVERIFIED("Unverified", 0),
    WEAK("Low", 1),
    MODERATE("Moderate", 2),
    STRONG("High", 3)
}

/** Whether the hardware/API needed to produce a measurement was really available. */
enum class HardwareSupport(val label: String) {
    AVAILABLE("Available"),
    LIMITED("Limited"),
    UNSUPPORTED("Unsupported"),
    UNKNOWN("Unknown")
}

/**
 * Structured, detector-produced evidence. The fusion engine consumes these.
 *
 * [supportsCameraFinding] is the single source of truth for whether the
 * observation may influence the hidden-camera investigation priority. Context
 * information (a detected chair, a reachable printer, a nearby headset) is
 * stored and shown but deliberately cannot raise the priority.
 */
data class Evidence(
    val id: String = UUID.randomUUID().toString(),
    val source: DetectionSource,
    val timestamp: Long,
    val evidenceType: EvidenceType,
    val observation: String,
    val confidence: Float? = null,
    val validation: ValidationStatus = ValidationStatus.UNVERIFIED,
    val supportsCameraFinding: Boolean = false,
    val hardwareSupport: HardwareSupport = HardwareSupport.AVAILABLE,
    val limitations: String? = null,
    val coordinates: FloatArray? = null,
    val deviceInfo: String? = null,
    val reasons: List<String> = emptyList(),
    val meta: Map<String, String> = emptyMap()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Evidence) return false
        return id == other.id
    }

    override fun hashCode(): Int = id.hashCode()
}
