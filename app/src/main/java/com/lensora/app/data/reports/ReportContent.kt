package com.lensora.app.data.reports

import com.lensora.app.core.common.Formatters
import com.lensora.app.BuildConfig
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
            add("Application: LENSORA ${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})")
            add("Report date: ${Formatters.timestamp(session.startedAt)}")
            add("Duration: ${Formatters.duration(session.durationMs)}")
            add("Investigation priority: ${session.classification.label}")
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
                "How the priority was decided",
                listOf(
                    "LOW / MODERATE / HIGH describe investigation priority, never proof.",
                    "Only observations whose source actually supports a camera finding can raise it.",
                    "Optical, infrared and AI are correlated as one camera-vision category.",
                    "AI objects and Bluetooth devices are context only and cannot raise the priority.",
                    "Weak evidence can never produce HIGH, and a single strong source cannot produce HIGH alone.",
                    "Confidence is withheld when the hardware or evidence does not justify a number.",
                    "UNVERIFIED means a capability could not be measured, not that a camera exists."
                )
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

    private fun findingToText(f: Finding): String = buildString {
        append("[${f.source.label}] ${f.observation}")
        append(" | Priority: ${f.priority.label}")
        append(" | Hardware: ${f.hardwareStatus.label}")
        append(" | Status: ${f.investigationStatus.label}")
        f.confidence?.let { append(" | Heuristic score ${(it * 100).toInt()}% (not a probability)") }
        if (!f.supportsCameraFinding) append(" | Context only (cannot raise priority)")
        append(" | Why: ${f.explanation.take(220)}")
    }

    private fun yesNo(v: Boolean): String = if (v) "Yes" else "No"
}
