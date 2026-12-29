package com.lensora.app.data.reports

import com.lensora.app.core.common.Formatters
import com.lensora.app.domain.detection.DeviceCapabilities
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.Finding
import com.lensora.app.domain.detection.InvestigationStatus
import com.lensora.app.domain.detection.ModuleRunStatus
import com.lensora.app.domain.detection.ScanSession

data class PdfSection(val title: String, val lines: List<String>)

data class ReportContent(
    val title: String,
    val metaLines: List<String>,
    val sections: List<PdfSection>
)

/**
 * Builds the textual content of a LENSORA PDF report. Pure Kotlin (no Android),
 * unit-testable.
 */
object ReportContentBuilder {

    fun build(session: ScanSession, caps: DeviceCapabilities): ReportContent {
        val meta = buildList {
            add("Application: LENSORA 1.0.0")
            add("Report date: ${Formatters.timestamp(session.startedAt)}")
            add("Duration: ${Formatters.duration(session.durationMs)}")
            add("Classification: ${session.classification.label}")
            add("Session ID: ${session.id.take(8)}…")
        }

        val sections = ArrayList<PdfSection>()

        sections.add(
            PdfSection(
                "Device compatibility",
                buildList {
                    add("Camera: ${yesNo(caps.hasCamera)}   Flash: ${yesNo(caps.hasFlash)}")
                    add("Magnetometer: ${yesNo(caps.hasMagnetometer)}   Bluetooth: ${yesNo(caps.hasBluetooth)}")
                    add("Wi-Fi: ${yesNo(caps.hasWifi)}")
                    add("IR sensitivity: ${caps.irSensitivity.label}")
                    add("AI backend: ${caps.inferenceBackend.label}")
                }
            )
        )

        sections.add(
            PdfSection(
                "Detection methods executed",
                session.moduleStatus.entries
                    .filter { it.key != DetectionSource.FUSION }
                    .sortedBy { it.key.name }
                    .map { (source, status) ->
                        "${source.label}: ${status.label}"
                    }
            )
        )

        sections.add(
            PdfSection(
                "Findings",
                if (session.findings.isEmpty()) {
                    listOf("No findings were recorded.")
                } else {
                    session.findings.map { f -> findingToText(f) }
                }
            )
        )

        sections.add(
            PdfSection(
                "Limitations and disclaimer",
                listOf(
                    "LENSORA is an investigation aid, not a detection guarantee.",
                    "None of its indicators prove that a hidden camera exists.",
                    "Correlated detectors (optical, infrared, AI) are treated as a single evidence category.",
                    "Network discovery shows only devices that answer on your own local subnet.",
                    "Bluetooth discovery finds only classic discoverable devices.",
                    "RF analysis requires external hardware and was not available during this scan.",
                    "Keep this report private; share it only with people you trust."
                )
            )
        )

        sections.add(
            PdfSection(
                "Recommended inspection steps",
                listOf(
                    "1. Physically inspect suspicious reflections and objects from several angles.",
                    "2. Use the optical scan with the flashlight to re-check dark areas.",
                    "3. For IR, retest with a known infrared source (e.g. TV remote) first.",
                    "4. On the network, log into your own router and review connected devices.",
                    "5. If needed, contact local authorities or a professional sweep service.",
                    "6. Do not attempt to dismantle devices that are not yours."
                )
            )
        )

        return ReportContent(
            title = "LENSORA Hidden Camera Investigation Report",
            metaLines = meta,
            sections = sections
        )
    }

    private fun findingToText(f: Finding): String =
        "[${f.source.label}] ${f.observation} | Status: ${f.investigationStatus.label} | " +
            (f.confidence?.let { "Confidence ${(it * 100).toInt()}% | " } ?: "") +
            (f.explanation.take(180))

    private fun yesNo(v: Boolean): String = if (v) "Yes" else "No"
}
