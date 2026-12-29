package com.lensora.app.data.reports

import com.lensora.app.BuildConfig
import com.lensora.app.domain.detection.ConfidenceTier
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.EvidenceType
import com.lensora.app.domain.detection.Finding
import com.lensora.app.domain.detection.ModuleRunStatus
import com.lensora.app.domain.detection.ScanSession
import com.lensora.app.domain.detection.SessionStatus
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportContentBuilderTest {

    private val caps = com.lensora.app.domain.detection.DeviceCapabilities(
        hasCamera = true, hasFlash = true, hasMagnetometer = true, hasWifi = true
    )

    private val session = ScanSession(
        id = "abc123",
        startedAt = 1_700_000_000_000L,
        finishedAt = 1_700_000_012_000L,
        durationMs = 12000,
        status = SessionStatus.COMPLETED,
        classification = ConfidenceTier.MODERATE,
        summary = "One indicator category requires manual inspection.",
        findings = listOf(
            Finding(
                sessionId = "abc123",
                source = DetectionSource.OPTICAL,
                evidenceType = EvidenceType.OPTICAL_REFLECTION,
                observation = "Reflection candidate detected.",
                explanation = "Flagged by Optical lens scan.",
                timestamp = 1L,
                confidence = 0.8f
            )
        ),
        moduleStatus = mapOf(
            DetectionSource.OPTICAL to ModuleRunStatus.COMPLETED,
            DetectionSource.RF to ModuleRunStatus.UNSUPPORTED
        )
    )

    @Test
    fun `content mentions branding and date`() {
        val content = ReportContentBuilder.build(session, caps)
        assertTrue(content.title.contains("LENSORA"))
        assertTrue(content.metaLines.any { it.contains("LENSORA ${BuildConfig.VERSION_NAME}") })
        assertTrue(content.sections.any { it.title == "Findings" })
    }

    @Test
    fun `findings section lists observation`() {
        val content = ReportContentBuilder.build(session, caps)
        val findingsSection = content.sections.first { it.title == "Findings" }
        assertTrue(findingsSection.lines.any { it.contains("Reflection candidate") })
    }

    @Test
    fun `limitations section always present`() {
        val content = ReportContentBuilder.build(session, caps)
        assertTrue(content.sections.any { it.title == "Limitations and disclaimer" })
    }
}
