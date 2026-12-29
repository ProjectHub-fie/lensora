package com.lensora.app.domain.usecases

import com.lensora.app.data.detection.BluetoothScanner
import com.lensora.app.data.detection.MagnetometerSampler
import com.lensora.app.data.detection.NetworkScanResult
import com.lensora.app.data.detection.NetworkScanner
import com.lensora.app.data.detection.RfProbe
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.Evidence
import com.lensora.app.domain.detection.EvidenceType
import com.lensora.app.domain.detection.HardwareSupport
import com.lensora.app.domain.detection.ModuleOutcome
import com.lensora.app.domain.detection.ValidationStatus
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.sqrt

@Singleton
class MagneticScanUseCase @Inject constructor(
    private val sampler: MagnetometerSampler
) {
    data class MagneticReport(
        val baseline: Float,
        val samples: Int,
        val sustainedAnomalies: Int,
        val peakDeviation: Float,
        val sensorName: String,
        val range: Float
    )

    fun isSupported(): Boolean = sampler.isAvailable()

    suspend fun run(thresholdU: Float, durationMs: Long): ModuleOutcome {
        if (!sampler.isAvailable()) return ModuleOutcome.Unsupported
        sampler.start()
        try {
            val baselineSamples = ArrayList<Float>()
            var baseline: Float? = null
            var samples = 0
            var sustainedAnomalies = 0
            var consecutive = 0
            var peakDeviation = 0f
            withTimeoutOrNull(durationMs) {
                sampler.samples.collect { sample ->
                    samples++
                    val current = baseline
                    if (current == null) {
                        baselineSamples.add(sample.magnitude)
                        if (baselineSamples.size >= 30) {
                            baseline = baselineSamples.average().toFloat()
                        }
                    } else {
                        val deviation = abs(sample.magnitude - current)
                        if (deviation > thresholdU) {
                            consecutive++
                            if (deviation > peakDeviation) peakDeviation = deviation
                            if (consecutive == 8) sustainedAnomalies++
                        } else {
                            consecutive = 0
                        }
                    }
                }
            }
            val info = sampler.sensorInfo()
            val base = baseline ?: baselineSamples.average().toFloat().takeIf { samples > 0 } ?: 0f
            if (sustainedAnomalies == 0) {
                return ModuleOutcome.Completed(
                    evidence = emptyList(),
                    summary = "No sustained magnetic deviation above ${thresholdU.toInt()} µT was " +
                        "recorded ($samples samples, baseline ${"%.1f".format(java.util.Locale.US, base)} µT, " +
                        "peak ${"%.1f".format(java.util.Locale.US, peakDeviation)} µT)."
                )
            }
            val validation = if (peakDeviation > thresholdU * 2f && sustainedAnomalies >= 2) {
                ValidationStatus.MODERATE
            } else {
                ValidationStatus.WEAK
            }
            return ModuleOutcome.Completed(
                evidence = listOf(
                    Evidence(
                        source = DetectionSource.MAGNETIC,
                        timestamp = System.currentTimeMillis(),
                        evidenceType = EvidenceType.MAGNETIC_ANOMALY,
                        observation = "Measured magnetic field deviated up to " +
                            "${"%.1f".format(java.util.Locale.US, peakDeviation)} µT from the local " +
                            "baseline of ${"%.1f".format(java.util.Locale.US, base)} µT " +
                            "($sustainedAnomalies sustained event(s) above ${thresholdU.toInt()} µT " +
                            "in $samples samples from ${info.name}).",
                        confidence = (peakDeviation / (thresholdU * 6f)).coerceIn(0f, 1f),
                        validation = validation,
                        supportsCameraFinding = true,
                        hardwareSupport = HardwareSupport.AVAILABLE,
                        limitations = "Motors, speakers, chargers, metal furniture and phone magnets " +
                            "produce the same deviation. A magnetic anomaly never confirms a camera.",
                        deviceInfo = info.name,
                        meta = mapOf(
                            "baseline" to "%.1f".format(java.util.Locale.US, base),
                            "peakDeviation" to "%.1f".format(java.util.Locale.US, peakDeviation),
                            "samples" to samples.toString(),
                            "range" to "%.1f".format(java.util.Locale.US, info.maxRange)
                        ),
                        reasons = listOf(
                            "measured baseline ${"%.1f".format(java.util.Locale.US, base)} µT",
                            "peak deviation ${"%.1f".format(java.util.Locale.US, peakDeviation)} µT",
                            "sustained for at least 8 consecutive samples"
                        )
                    )
                ),
                summary = "${sustainedAnomalies} sustained magnetic deviation event(s) recorded."
            )
        } finally {
            sampler.stop()
        }
    }
}

data class NetworkScanOutcome(
    val result: NetworkScanResult,
    val evidence: List<Evidence>,
    val summary: String
)

@Singleton
class NetworkScanUseCase @Inject constructor(
    private val scanner: NetworkScanner
) {
    suspend fun execute(
        perHostTimeoutMs: Long,
        progress: (Float) -> Unit = {}
    ): NetworkScanOutcome {
        val result = scanner.scan(timeoutPerHostMs = perHostTimeoutMs, progress = progress)
        val evidence = ArrayList<Evidence>()
        for (host in result.hosts) {
            val details = buildString {
                append("ip=${host.ip}")
                append(" ports=${host.openPorts.joinToString(",")}")
                host.httpTitle?.let { append(" title=$it") }
                host.httpServer?.let { append(" server=$it") }
                host.rtspBanner?.let { append(" rtsp=$it") }
                host.mac?.let { append(" mac=$it") }
                host.manufacturer?.let { append(" vendor=$it") }
            }
            if (host.indicator.isIndicator) {
                evidence.add(
                    Evidence(
                        source = DetectionSource.NETWORK,
                        timestamp = System.currentTimeMillis(),
                        evidenceType = EvidenceType.IP_CAMERA_INDICATOR,
                        observation = "Local device ${host.ip} answered on ports " +
                            "${host.openPorts.joinToString(", ")}" +
                            (host.httpTitle?.let { " with title '$it'" } ?: "") +
                            (host.httpServer?.let { " and server '$it'" } ?: "") +
                            (host.rtspBanner?.let { " and RTSP banner '$it'" } ?: "") +
                            (host.mac?.let { " (MAC $it${host.manufacturer?.let { m -> " / $m" } ?: ""})" } ?: ""),
                        confidence = host.indicator.confidence,
                        validation = host.indicator.strength,
                        supportsCameraFinding = true,
                        hardwareSupport = HardwareSupport.AVAILABLE,
                        limitations = "A streaming port or banner keyword is not proof: media servers, " +
                            "printers and routers can match too. Verify the device on your own router.",
                        deviceInfo = details,
                        reasons = host.indicator.reasons,
                        meta = mapOf(
                            "ip" to host.ip,
                            "ports" to host.openPorts.joinToString(","),
                            "keywords" to host.matchedKeywords.joinToString(",")
                        )
                    )
                )
            } else {
                evidence.add(
                    Evidence(
                        source = DetectionSource.NETWORK,
                        timestamp = System.currentTimeMillis(),
                        evidenceType = EvidenceType.NETWORK_DEVICE,
                        observation = "Reachable local device at ${host.ip} with open ports " +
                            "${host.openPorts.joinToString(", ")}. No camera-specific banner or " +
                            "streaming response was measured.",
                        confidence = null,
                        validation = ValidationStatus.UNVERIFIED,
                        supportsCameraFinding = false,
                        hardwareSupport = HardwareSupport.AVAILABLE,
                        limitations = "Unknown device, not a camera indicator.",
                        deviceInfo = details,
                        reasons = host.indicator.reasons
                    )
                )
            }
        }
        val summary = buildString {
            append(result.statusMessage)
            if (result.limitations.isNotEmpty()) {
                append(" ").append(result.limitations.first())
            }
        }
        return NetworkScanOutcome(result, evidence, summary)
    }

    suspend fun run(perHostTimeoutMs: Long, progress: (Float) -> Unit = {}): ModuleOutcome {
        val outcome = execute(perHostTimeoutMs, progress)
        return ModuleOutcome.Completed(evidence = outcome.evidence, summary = outcome.summary)
    }
}

data class BluetoothScanOutcome(
    val result: com.lensora.app.data.detection.BluetoothScanResult,
    val evidence: List<Evidence>,
    val summary: String
)

@Singleton
class BluetoothScanUseCase @Inject constructor(
    private val scanner: BluetoothScanner
) {
    suspend fun execute(timeoutMs: Long): BluetoothScanOutcome {
        val result = scanner.scan(timeoutMs)
        if (result.devices.isEmpty()) {
            return BluetoothScanOutcome(
                result = result,
                evidence = emptyList(),
                summary = result.statusMessage + " " + result.limitations.joinToString(" ")
            )
        }
        val evidence = result.devices.map { device ->
            Evidence(
                source = DetectionSource.BLUETOOTH,
                timestamp = System.currentTimeMillis(),
                evidenceType = EvidenceType.BLUETOOTH_DEVICE,
                observation = "Bluetooth device '${device.name ?: "unnamed"}' " +
                    "(${device.majorClass}${device.bonded.let { if (it) ", paired" else "" }}) was discovered.",
                confidence = null,
                validation = ValidationStatus.UNVERIFIED,
                supportsCameraFinding = false,
                hardwareSupport = HardwareSupport.AVAILABLE,
                limitations = "Bluetooth discovery is not a camera indicator. Most hidden cameras are " +
                    "not discoverable, so an empty or short list proves nothing.",
                deviceInfo = buildString {
                    device.address?.let { append("address=$it ") }
                    append("major=${device.majorClass} bonded=${device.bonded}")
                    device.rssi?.let { append(" rssi=$it") }
                }
            )
        }
        return BluetoothScanOutcome(result = result, evidence = evidence, summary = result.statusMessage)
    }

    suspend fun run(timeoutMs: Long): ModuleOutcome {
        val outcome = execute(timeoutMs)
        return ModuleOutcome.Completed(evidence = outcome.evidence, summary = outcome.summary)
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
                        validation = ValidationStatus.WEAK,
                        supportsCameraFinding = true,
                        hardwareSupport = HardwareSupport.AVAILABLE
                    )
                ),
                summary = "RF hardware connected."
            )
        } else {
            ModuleOutcome.Unsupported
        }
    }
}

/** Utility used by tests: population standard deviation of magnetometer magnitudes. */
fun magneticStandardDeviation(values: List<Float>): Float {
    if (values.isEmpty()) return 0f
    val mean = values.average()
    var acc = 0.0
    for (value in values) {
        val d = value - mean
        acc += d * d
    }
    return sqrt(acc / values.size).toFloat()
}
