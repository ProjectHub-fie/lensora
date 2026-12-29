package com.lensora.app.domain.usecases

import com.lensora.app.domain.detection.ConfidenceTier
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.DeviceCapabilities
import com.lensora.app.domain.detection.Evidence
import com.lensora.app.domain.detection.EvidenceType
import com.lensora.app.domain.detection.Finding
import com.lensora.app.domain.detection.ModuleRunStatus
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
    val moduleStatus: Map<DetectionSource, ModuleRunStatus>
)

/**
 * Evidence-based fusion engine.
 *
 * 1. Normalises and de-duplicates evidence per independent category.
 * 2. Treats camera-sourced detectors (optical, infrared, AI) as a single
 *    correlated category: their scores are never added together.
 * 3. Calibrates a priority tier and produces explainable findings.
 */
@Singleton
class FusionEngine @Inject constructor() {

    private val calibrator = ConfidenceCalibrator

    fun fuse(input: FusionInput, sessionId: String): FusionOutput {
        val now = System.currentTimeMillis()
        val deduped = deduplicate(input.allEvidence)
        val categories = deduped.mapNotNull { categoryOf(it) }.toSet()

        val cameraVisual = deduped.filter { categoryOf(it) == EvidenceCategory.CAMERA_VISUAL }
        val hasStrongCameraVisual = cameraVisual.any { (it.confidence ?: 0f) >= 0.6f }

        val findings = deduped.map { ev ->
            Finding(
                sessionId = sessionId,
                source = ev.source,
                evidenceType = ev.evidenceType,
                observation = ev.observation,
                explanation = explain(ev, categories),
                timestamp = ev.timestamp,
                confidence = ev.confidence,
                deviceInfo = ev.deviceInfo,
                coordinates = ev.coordinates,
                limitations = ev.limitations
            )
        }

        val supportedSources = DetectionSource.entries.filter { s ->
            s != DetectionSource.FUSION &&
                (input.moduleStatus[s] == ModuleRunStatus.COMPLETED ||
                    input.moduleStatus[s] == ModuleRunStatus.RUNNING)
        }
        val executedCategories = supportedSources.mapNotNull { categoryOfSource(it) }.toSet()

        val quality = if (deduped.isEmpty()) 0f else
            deduped.map { it.confidence ?: 0f }.average().toFloat()

        val calibrated = calibrator.calibrate(
            independentCategories = categories.size,
            totalSupportedCategories = executedCategories.size,
            evidenceQuality = quality,
            hasStrongCameraVisual = hasStrongCameraVisual
        )

        val summary = buildString {
            append(calibrated.reason)
            if (categories.isNotEmpty()) {
                append(" Evidence categories: ")
                append(categories.joinToString(", ") { it.label })
                append(".")
            }
            val limitations = input.allEvidence.flatMap { ev ->
                if (ev.limitations != null) listOf(ev.limitations) else emptyList()
            }.distinct()
            if (limitations.isNotEmpty()) {
                append(" Note: ").append(limitations.take(2).joinToString(" "))
            }
        }

        return FusionOutput(
            tier = calibrated.tier,
            score = calibrated.score,
            summary = summary,
            findings = findings,
            moduleStatus = input.moduleStatus
        )
    }

    private fun categoryOf(evidence: Evidence): EvidenceCategory? = categoryOfSource(evidence.source) ?: when (evidence.evidenceType) {
        EvidenceType.IP_CAMERA_INDICATOR -> EvidenceCategory.NETWORK
        else -> null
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
        val buckets = HashMap<String, MutableList<Evidence>>()
        for (ev in evidence) {
            val cat = categoryOf(ev)
            val coord = ev.coordinates
            val key = if (coord != null) {
                val gx = (coord[0] * 8).toInt()
                val gy = (coord[1] * 8).toInt()
                "${cat?.name}|$gx,$gy"
            } else {
                "${cat?.name}|none"
            }
            buckets.getOrPut(key) { ArrayList() }.add(ev)
        }
        return buckets.values.map { bucket ->
            bucket.maxByOrNull { it.confidence ?: 0f } ?: bucket.first()
        }
    }

    private fun explain(evidence: Evidence, categories: Set<EvidenceCategory>): String = buildString {
        append("Flagged by ").append(evidence.source.label)
        append(". ").append(evidence.evidenceType.description)
        if (evidence.confidence != null) {
            append(" Confidence ").append((evidence.confidence * 100).toInt()).append("% (heuristic, not detection proof)")
        }
        append(". ").append(evidence.observation)
    }
}
