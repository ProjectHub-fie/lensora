package com.lensora.app.domain.usecases

import com.lensora.app.domain.detection.ConfidenceTier
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.DeviceCapabilities
import com.lensora.app.domain.detection.Evidence
import com.lensora.app.domain.detection.EvidenceType
import com.lensora.app.domain.detection.Finding
import com.lensora.app.domain.detection.ModuleRunStatus
import com.lensora.app.domain.detection.ValidationStatus
import com.lensora.app.domain.scoring.ConfidenceCalibrator
import javax.inject.Inject
import javax.inject.Singleton

/** Independent evidence categories used for calibration. */
enum class EvidenceCategory(val label: String) {
    CAMERA_VISUAL("Camera visual"),
    MAGNETIC("Magnetic field"),
    NETWORK("Network camera indicators"),
    BLUETOOTH("Bluetooth"),
    RF("RF")
}

data class FusionInput(
    val allEvidence: List<Evidence>,
    val capabilities: DeviceCapabilities,
    val moduleStatus: Map<DetectionSource, ModuleRunStatus>
)

data class FusionOutput(
    val tier: ConfidenceTier,
    val score: Float,
    val summary: String,
    val findings: List<Finding>,
    val moduleStatus: Map<DetectionSource, ModuleRunStatus>,
    val cameraIndicatorCategories: Int = 0,
    val contextObservations: Int = 0
)

/**
 * Evidence-based fusion engine.
 *
 * 1. Only evidence explicitly marked [Evidence.supportsCameraFinding] can raise
 *    the investigation priority. Context observations (a detected chair, a
 *    reachable printer, a paired headset, a lens reflection that lacks a
 *    suspicious structure) are reported but cannot be counted as camera proof.
 * 2. Camera-sourced detectors (optical, infrared, specialised AI) share one
 *    camera: they are treated as a single correlated category and their scores
 *    are never added together.
 * 3. A category contributes to MODERATE/HIGH only when its strongest
 *    observation reaches [ValidationStatus.MODERATE].
 */
@Singleton
class FusionEngine @Inject constructor() {

    private val calibrator = ConfidenceCalibrator

    fun fuse(input: FusionInput, sessionId: String): FusionOutput {
        val deduped = deduplicate(input.allEvidence)
        val cameraEvidence = deduped.filter { it.supportsCameraFinding }
        val contextOnly = deduped.filterNot { it.supportsCameraFinding }

        val categories: Map<EvidenceCategory, Evidence> = cameraEvidence
            .mapNotNull { ev -> categoryOf(ev)?.let { it to ev } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, evs) -> evs.maxByOrNull { confidenceOf(it) }!! }

        val strongest = categories.values
            .maxByOrNull { confidenceOf(it) }
            ?.validation ?: ValidationStatus.UNVERIFIED
        val quality = if (categories.isEmpty()) 0f else
            categories.values.map { confidenceOf(it) }.average().toFloat()

        val executedSources = DetectionSource.entries.filter { s ->
            s != DetectionSource.FUSION &&
                (input.moduleStatus[s] == ModuleRunStatus.COMPLETED ||
                    input.moduleStatus[s] == ModuleRunStatus.RUNNING)
        }
        val totalSupportedCategories = executedSources.mapNotNull { categoryOfSource(it) }.toSet().size

        val calibrated = calibrator.calibrate(
            independentCategories = categories.size,
            totalSupportedCategories = totalSupportedCategories,
            evidenceQuality = quality,
            strongestCategory = strongest,
            hasCameraVisual = categories.containsKey(EvidenceCategory.CAMERA_VISUAL)
        )

        val findings = deduped.map { ev -> toFinding(ev, sessionId) }

        val summary = buildString {
            append(calibrated.reason)
            if (categories.isNotEmpty()) {
                append(" Camera indicator categories: ")
                append(categories.keys.joinToString(", ") { it.label })
                append(".")
            }
            if (contextOnly.isNotEmpty()) {
                append(" ")
                append(contextOnly.size)
                append(" context observation(s) were recorded but are not camera evidence.")
            }
            val limitations = input.allEvidence.mapNotNull { it.limitations }.distinct()
            if (limitations.isNotEmpty()) {
                append(" Note: ").append(limitations.take(2).joinToString(" "))
            }
        }

        return FusionOutput(
            tier = calibrated.tier,
            score = calibrated.score,
            summary = summary,
            findings = findings,
            moduleStatus = input.moduleStatus,
            cameraIndicatorCategories = categories.size,
            contextObservations = contextOnly.size
        )
    }

    private fun confidenceOf(ev: Evidence): Float = (ev.confidence ?: 0f).coerceIn(0f, 1f)

    private fun toFinding(ev: Evidence, sessionId: String): Finding = Finding(
        sessionId = sessionId,
        source = ev.source,
        evidenceType = ev.evidenceType,
        observation = ev.observation,
        explanation = explain(ev),
        timestamp = ev.timestamp,
        confidence = ev.confidence,
        priority = ev.validation,
        hardwareStatus = ev.hardwareSupport,
        supportsCameraFinding = ev.supportsCameraFinding,
        deviceInfo = ev.deviceInfo,
        coordinates = ev.coordinates,
        limitations = ev.limitations
    )

    private fun categoryOf(evidence: Evidence): EvidenceCategory? = when (evidence.source) {
        DetectionSource.OPTICAL, DetectionSource.INFRARED -> EvidenceCategory.CAMERA_VISUAL
        DetectionSource.AI -> EvidenceCategory.CAMERA_VISUAL
        DetectionSource.MAGNETIC -> EvidenceCategory.MAGNETIC
        DetectionSource.NETWORK -> EvidenceCategory.NETWORK
        DetectionSource.BLUETOOTH -> EvidenceCategory.BLUETOOTH
        DetectionSource.RF -> EvidenceCategory.RF
        DetectionSource.FUSION -> when (evidence.evidenceType) {
            EvidenceType.IP_CAMERA_INDICATOR -> EvidenceCategory.NETWORK
            else -> null
        }
    }

    private fun categoryOfSource(source: DetectionSource): EvidenceCategory? = when (source) {
        DetectionSource.OPTICAL, DetectionSource.INFRARED, DetectionSource.AI -> EvidenceCategory.CAMERA_VISUAL
        DetectionSource.MAGNETIC -> EvidenceCategory.MAGNETIC
        DetectionSource.NETWORK -> EvidenceCategory.NETWORK
        DetectionSource.BLUETOOTH -> EvidenceCategory.BLUETOOTH
        DetectionSource.RF -> EvidenceCategory.RF
        DetectionSource.FUSION -> null
    }

    /** Merge same-category evidence pointing to the same coarse region. */
    private fun deduplicate(evidence: List<Evidence>): List<Evidence> {
        val buckets = LinkedHashMap<String, MutableList<Evidence>>()
        for (ev in evidence) {
            val cat = categoryOf(ev)
            val coord = ev.coordinates
            val key = if (coord != null) {
                val gx = (coord[0] * 8).toInt()
                val gy = (coord[1] * 8).toInt()
                "${cat?.name}|$gx,$gy|${ev.evidenceType}"
            } else {
                "${cat?.name}|none|${ev.evidenceType}|${ev.deviceInfo ?: ev.observation.take(16)}"
            }
            buckets.getOrPut(key) { ArrayList() }.add(ev)
        }
        return buckets.values.map { bucket ->
            bucket.maxByOrNull { confidenceOf(it) } ?: bucket.first()
        }
    }

    private fun explain(ev: Evidence): String = buildString {
        append("Flagged by ").append(ev.source.label).append(". ")
        append(ev.evidenceType.description).append(". ")
        append("Priority ").append(ev.validation.label).append(" (investigation priority, not proof). ")
        if (ev.reasons.isNotEmpty()) {
            append("Why: ").append(ev.reasons.joinToString("; ")).append(". ")
        }
        if (!ev.supportsCameraFinding) {
            append("Context observation only - it does not raise the camera investigation priority. ")
        }
        append(ev.observation)
    }
}
