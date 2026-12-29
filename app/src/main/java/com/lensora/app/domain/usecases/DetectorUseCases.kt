package com.lensora.app.domain.usecases

import com.lensora.app.data.detection.BluetoothScanner
import com.lensora.app.data.detection.MagnetometerSampler
import com.lensora.app.data.detection.NetworkScanner
import com.lensora.app.data.detection.RfProbe
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.Evidence
import com.lensora.app.domain.detection.EvidenceType
import com.lensora.app.domain.detection.ModuleOutcome
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Singleton
class MagneticScanUseCase @Inject constructor(
    private val sampler: MagnetometerSampler
) {
    suspend fun run(thresholdU: Float, durationMs: Long): ModuleOutcome {
        if (!sampler.isAvailable()) return ModuleOutcome.Unsupported
        sampler.start()
        try {
            val baselineSamples = ArrayList<Float>()
            var baseline: Float? = null
            val anomalies = ArrayList<Pair<Long, Float>>()
            var latestMagnitude = 0f
            withTimeoutOrNull(durationMs) {
                sampler.samples.collect { sample ->
                    latestMagnitude = sample.magnitude
                    val b = baseline
                    if (b == null) {
                        baselineSamples.add(sample.magnitude)
                        // Establish calibration baseline after ~3 seconds of tapping motion-free signal
                        if (baselineSamples.size >= 30) {
                            baseline = baselineSamples.average().toFloat()
                        }
                    } else {
                        val dev = abs(sample.magnitude - b)
                        if (dev > thresholdU) anomalies.add(sample.timestampMs to dev)
                    }
                }
            }
            if (anomalies.isEmpty()) {
                return ModuleOutcome.Completed(
                    evidence = emptyList(),
                    summary = "No sustained magnetic-field deviation above ${thresholdU.toInt()} \u00B5T was recorded."
                )
            }
            val peak = anomalies.maxByOrNull { it.second } ?: (0L to 0f)
            val confidence = (peak.second / (thresholdU * 6)).coerceIn(0f, 1f)
            return ModuleOutcome.Completed(
                evidence = listOf(
                    Evidence(
                        source = DetectionSource.MAGNETIC,
                        timestamp = System.currentTimeMillis(),
                        evidenceType = EvidenceType.MAGNETIC_ANOMALY,
                        observation = "Magnetic field deviated up to ${peak.second.toInt()} \u00B5T from the local baseline " +
                            "(${thresholdU.toInt()} \u00B5T threshold). Magnetic anomalies are NOT camera evidence: " +
                            "motors, speakers, chargers and metal objects all disturb the field.",
                        confidence = confidence,
                        limitations = "A magnetic anomaly alone never confirms a hidden camera."
                    )
                ),
                summary = "${anomalies.size} magnetic deviation reading(s) above threshold."
            )
        } finally {
            sampler.stop()
        }
    }
}

@Singleton
class NetworkScanUseCase @Inject constructor(
    private val scanner: NetworkScanner
) {
    suspend fun run(perHostTimeoutMs: Long, progress: (Float) -> Unit = {}): ModuleOutcome {
        val result = scanner.scan(timeoutPerHostMs = perHostHostsTimeout(perHostTimeoutMs), progress = progress)
        val reachable = result.hosts.filter { it.openPorts.isNotEmpty() }
        val cameraHits = reachable.filter { it.cameraKeywordsMatched }
        val evidence = ArrayList<Evidence>()
        for (h in cameraHits) {
            evidence.add(
                Evidence(
                    source = DetectionSource.NETWORK,
                    timestamp = System.currentTimeMillis(),
                    evidenceType = EvidenceType.IP_CAMERA_INDICATOR,
                    observation = "A reachable local device responded to common IP-camera ports " +
                        "${h.openPorts.joinToString("/")} and its HTTP banner/title matched camera keywords " +
                        "(${h.matchedKeywords.joinToString(", ")}).",
                    confidence = 0.72f,
                    deviceInfo = "ip=${h.ip} p=${h.openPorts.joinToString(",")} title=${h.httpTitle ?: "-"} server=${h.httpServer ?: "-"}",
                    limitations = "An open port and banner are not proof: printers, routers and media players match too."
                )
            )
        }
        for (h in reachable.filter { !it.cameraKeywordsMatched }) {
            evidence.add(
                Evidence(
                    source = DetectionSource.NETWORK,
                    timestamp = System.currentTimeMillis(),
                    evidenceType = EvidenceType.NETWORK_DEVICE,
                    observation = "Reachable local network device at ${h.ip} with open ports ${h.openPorts.joinToString(", ")}.",
                    confidence = 0.35f,
                    deviceInfo = "ip=${h.ip}",
                    limitations = "Not classified as a camera; no evidence it is one."
                )
            )
        }
        val summary = result.statusMessage + " Camera keyword matches: ${cameraHits.size}."
        return ModuleOutcome.Completed(evidence = evidence, summary = summary, message = null)
    }

    private fun perHostHostsTimeout(timeoutMs: Long): Long = timeoutMs.coerceIn(200L, 4500L)
}

@Singleton
class BluetoothScanUseCase @Inject constructor(
    private val scanner: BluetoothScanner
) {
    suspend fun run(timeoutMs: Long): ModuleOutcome {
        val result = scanner.scan(timeoutMs)
        if (result.devices.isEmpty()) {
            return ModuleOutcome.Completed(
                evidence = emptyList(),
                summary = result.statusMessage + " " + result.limationsJoined(),
                message = null
            )
        }
        val evidence = result.devices.map { d ->
            val strength = ((d.rssi ?: -80) + 100) / 100f
            Evidence(
                source = DetectionSource.BLUETOOTH,
                timestamp = System.currentTimeMillis(),
                evidenceType = EvidenceType.BLUETOOTH_DEVICE,
                observation = "Bluetooth device '${d.name ?: "unknown"}' found (${d.majorClass}).",
                confidence = strength.coerceIn(0f, 1f),
                deviceInfo = "major=${d.majorClass} bonded=${d.bonded}",
                limitations = "Bluetooth discovery is not a camera indicator by itself."
            )
        }
        return ModuleOutcome.Completed(evidence = evidence, summary = result.statusMessage, message = null)
    }
}

@Singleton
class RfCheckUseCase @Inject constructor(
    private val probe: RfProbe
) {
    suspend fun run(): ModuleOutcome {
        val status = probe.check()
        return if (status.available) {
            ModuleOutcome.Completed(
                evidence = listOf(
                    Evidence(
                        source = DetectionSource.RF,
                        timestamp = System.currentTimeMillis(),
                        evidenceType = EvidenceType.RF_SIGNAL,
                        observation = "External RF hardware reported signal strength ${status.signalStrength}.",
                        confidence = 0.5f
                    )
                ),
                summary = "RF hardware connected."
            )
        } else {
            ModuleOutcome.Unsupported
        }
    }
}

private fun com.lensora.app.data.detection.BluetoothScanResult.limationsJoined(): String =
    limitations.joinToString(" ")
