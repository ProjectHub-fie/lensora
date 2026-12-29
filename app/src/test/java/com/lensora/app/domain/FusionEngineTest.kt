package com.lensora.app.domain

import com.lensora.app.domain.detection.ConfidenceTier
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.DeviceCapabilities
import com.lensora.app.domain.detection.Evidence
import com.lensora.app.domain.detection.EvidenceType
import com.lensora.app.domain.detection.ModuleRunStatus
import com.lensora.app.domain.detection.ValidationStatus
import com.lensora.app.domain.usecases.FusionEngine
import com.lensora.app.domain.usecases.FusionInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FusionEngineTest {

    private val engine = FusionEngine()

    private fun status(vararg completed: DetectionSource): Map<DetectionSource, ModuleRunStatus> {
        val m = DetectionSource.entries.associateWith { ModuleRunStatus.NOT_STARTED }.toMap()
        return m + completed.associateWith { ModuleRunStatus.COMPLETED }
    }

    private fun evidence(
        source: DetectionSource,
        type: EvidenceType,
        conf: Float,
        coords: FloatArray? = floatArrayOf(0.4f, 0.3f, 0.6f, 0.5f),
        validation: ValidationStatus = ValidationStatus.MODERATE,
        supports: Boolean = true
    ) = Evidence(
        source = source,
        timestamp = 1L,
        evidenceType = type,
        observation = "observation",
        confidence = conf,
        validation = validation,
        supportsCameraFinding = supports,
        coordinates = coords
    )

    @Test
    fun `correlated camera detectors count as one category`() {
        val all = listOf(
            evidence(
                DetectionSource.OPTICAL,
                EvidenceType.OPTICAL_REFLECTION,
                0.9f,
                validation = ValidationStatus.STRONG
            ),
            evidence(
                DetectionSource.AI,
                EvidenceType.OBJECT_DETECTED,
                0.8f,
                floatArrayOf(0.41f, 0.31f, 0.61f, 0.51f),
                validation = ValidationStatus.WEAK,
                supports = false
            )
        )
        val out = engine.fuse(
            FusionInput(
                all,
                DeviceCapabilities(hasCamera = true),
                status(DetectionSource.OPTICAL, DetectionSource.AI)
            ),
            "s1"
        )
        assertEquals(ConfidenceTier.MODERATE, out.tier)
        assertEquals("correlated camera detectors are one category", 1, out.cameraIndicatorCategories)
        assertEquals("AI context must not count", 1, out.contextObservations)
        assertTrue(out.summary.contains("manual inspection"))
    }

    @Test
    fun `two independent categories yield high priority`() {
        val all = listOf(
            evidence(DetectionSource.OPTICAL, EvidenceType.OPTICAL_REFLECTION, 0.9f, validation = ValidationStatus.STRONG),
            evidence(DetectionSource.MAGNETIC, EvidenceType.MAGNETIC_ANOMALY, 0.7f),
            evidence(DetectionSource.NETWORK, EvidenceType.IP_CAMERA_INDICATOR, 0.72f)
        )
        val out = engine.fuse(
            FusionInput(all, DeviceCapabilities(hasCamera = true, hasMagnetometer = true, hasWifi = true),
                status(DetectionSource.OPTICAL, DetectionSource.MAGNETIC, DetectionSource.NETWORK)),
            "s2"
        )
        assertEquals(ConfidenceTier.HIGH, out.tier)
    }

    @Test
    fun `two non visual proxies stay moderate`() {
        val all = listOf(
            evidence(DetectionSource.MAGNETIC, EvidenceType.MAGNETIC_ANOMALY, 0.7f),
            evidence(DetectionSource.NETWORK, EvidenceType.IP_CAMERA_INDICATOR, 0.72f)
        )
        val out = engine.fuse(
            FusionInput(
                all,
                DeviceCapabilities(hasMagnetometer = true, hasWifi = true),
                status(DetectionSource.MAGNETIC, DetectionSource.NETWORK)
            ),
            "proxies"
        )
        assertEquals(ConfidenceTier.MODERATE, out.tier)
    }

    @Test
    fun `weak indicators alone stay low`() {
        val all = listOf(
            evidence(DetectionSource.MAGNETIC, EvidenceType.MAGNETIC_ANOMALY, 0.3f, validation = ValidationStatus.WEAK)
        )
        val out = engine.fuse(
            FusionInput(all, DeviceCapabilities(hasMagnetometer = true), status(DetectionSource.MAGNETIC)),
            "weak"
        )
        assertEquals(ConfidenceTier.LOW, out.tier)
    }

    @Test
    fun `ai detections alone cannot raise priority`() {
        val all = listOf(
            evidence(
                DetectionSource.AI,
                EvidenceType.OBJECT_DETECTED,
                0.95f,
                validation = ValidationStatus.STRONG,
                supports = false
            )
        )
        val out = engine.fuse(
            FusionInput(all, DeviceCapabilities(hasCamera = true), status(DetectionSource.AI)),
            "ai"
        )
        assertEquals(ConfidenceTier.LOW, out.tier)
    }

    @Test
    fun `no executed modules yields unverified regardless of stray evidence`() {
        val all = listOf(
            evidence(DetectionSource.OPTICAL, EvidenceType.OPTICAL_REFLECTION, 0.9f, validation = ValidationStatus.STRONG)
        )
        val out = engine.fuse(
            FusionInput(all, DeviceCapabilities(),
                DetectionSource.entries.associateWith { ModuleRunStatus.NOT_STARTED }.toMap()),
            "s3"
        )
        assertEquals(ConfidenceTier.UNVERIFIED, out.tier)
    }

    @Test
    fun `no findings with executed module yields low priority`() {
        val all: List<Evidence> = emptyList()
        val out = engine.fuse(
            FusionInput(all, DeviceCapabilities(hasCamera = true), status(DetectionSource.OPTICAL)),
            "s4"
        )
        assertEquals(ConfidenceTier.LOW, out.tier)
        assertTrue(out.findings.isEmpty())
    }
}
