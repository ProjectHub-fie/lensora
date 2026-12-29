package com.lensora.app.domain.detection

import java.util.UUID

/**
 * Structured, detector-produced evidence. The fusion engine consumes these.
 */
data class Evidence(
    val id: String = UUID.randomUUID().toString(),
    val source: DetectionSource,
    val timestamp: Long,
    val evidenceType: EvidenceType,
    val observation: String,
    val confidence: Float? = null,
    val limitations: String? = null,
    val coordinates: FloatArray? = null,
    val deviceInfo: String? = null,
    val meta: Map<String, String> = emptyMap()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Evidence) return false
        return id == other.id
    }

    override fun hashCode(): Int = id.hashCode()
}
