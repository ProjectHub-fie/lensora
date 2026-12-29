package com.lensora.app.domain.usecases

import com.lensora.app.core.common.PrivacyLog
import com.lensora.app.data.camera.CameraFrameBus
import com.lensora.app.data.camera.ImageProxyUtils
import com.lensora.app.data.detection.AiFrameProcessor
import com.lensora.app.data.detection.CameraFrameProcessor
import com.lensora.app.data.detection.InfraredFrameProcessor
import com.lensora.app.data.detection.OpticalFrameProcessor
import com.lensora.app.data.local.SettingsRepository
import com.lensora.app.data.local.UserSettings
import com.lensora.app.data.repository.DeviceCapabilitiesProvider
import com.lensora.app.data.repository.ScanRepository
import com.lensora.app.domain.detection.ConfidenceTier
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.Evidence
import com.lensora.app.domain.detection.ModuleOutcome
import com.lensora.app.domain.detection.ModuleRunStatus
import com.lensora.app.domain.detection.ScanSession
import com.lensora.app.domain.detection.SessionStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FullScanCoordinator @Inject constructor(
    private val capabilitiesProvider: DeviceCapabilitiesProvider,
    private val settingsRepository: SettingsRepository,
    private val opticalProcessor: OpticalFrameProcessor,
    private val infraredProcessor: InfraredFrameProcessor,
    private val aiProcessor: AiFrameProcessor,
    private val magneticUseCase: MagneticScanUseCase,
    private val networkUseCase: NetworkScanUseCase,
    private val bluetoothUseCase: BluetoothScanUseCase,
    private val rfCheck: RfCheckUseCase,
    private val fusionEngine: FusionEngine,
    private val scanRepository: ScanRepository
) {
    enum class Phase { IDLE, RUNNING, PAUSED, FINISHED, CANCELLED, FAILED }

    data class State(
        val phase: Phase = Phase.IDLE,
        val sessionId: String? = null,
        val currentModule: DetectionSource? = null,
        val moduleStatus: Map<DetectionSource, ModuleRunStatus> = emptyMap(),
        val message: String = ""
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    @Volatile
    private var paused = false
    private var resumeSignal = CompletableDeferred<Unit>()

    fun setPaused(value: Boolean) {
        paused = value
        if (!value && !resumeSignal.isCompleted) {
            resumeSignal.complete(Unit)
        } else if (value) {
            _state.value = _state.value.copy(
                phase = Phase.PAUSED,
                message = "Paused before the next module."
            )
            resumeSignal = CompletableDeferred()
        }
    }

    fun reset() {
        paused = false
        _state.value = State()
    }

    suspend fun run(
        bus: CameraFrameBus,
        cameraGranted: Boolean,
        bluetoothGranted: Boolean
    ) {
        val caps = capabilitiesProvider.get()
        val settings = settingsRepository.settings.first()
        val sessionId = UUID.randomUUID().toString()
        val startedAt = System.currentTimeMillis()
        val finalStatus = defaultStatuses().toMutableMap()
        val allEvidence = ArrayList<Evidence>()
        _state.value = State(Phase.RUNNING, sessionId, null, finalStatus, "Initialising full scan")
        try {
            // ---- 1. Camera-based modules (sequential: cameras cannot run concurrently) ----
            if (cameraGranted && caps.hasCamera) {
                runCameraModule(bus, DetectionSource.OPTICAL, opticalProcessor, settings, 12_000L, allEvidence, finalStatus)
                checkPause()
                runCameraModule(bus, DetectionSource.INFRARED, infraredProcessor, settings, 10_000L, allEvidence, finalStatus)
                checkPause()
                runCameraModule(bus, DetectionSource.AI, aiProcessor, settings, 10_000L, allEvidence, finalStatus)
                checkPause()
            } else {
                finalStatus[DetectionSource.OPTICAL] = ModuleRunStatus.UNSUPPORTED
                finalStatus[DetectionSource.INFRARED] = ModuleRunStatus.UNSUPPORTED
                finalStatus[DetectionSource.AI] = ModuleRunStatus.UNSUPPORTED
                _state.value = _state.value.copy(
                    message = "Camera unavailable or permission denied; skipping optical, infrared and AI modules.",
                    moduleStatus = finalStatus
                )
            }

            // ---- 2. Magnetic ----
            val m = if (caps.hasMagnetometer) {
                _state.value = _state.value.copy(currentModule = DetectionSource.MAGNETIC, message = "Magnetic field analysis")
                val outcome = magneticUseCase.run(settings.magneticThresholdU, 10_000L)
                applyOutcome(outcome, DetectionSource.MAGNETIC, allEvidence, finalStatus)
            } else {
                finalStatus[DetectionSource.MAGNETIC] = ModuleRunStatus.UNSUPPORTED
                ModuleOutcome.Unsupported
            }
            checkPause()

            // ---- 3. Network ----
            _state.value = _state.value.copy(currentModule = DetectionSource.NETWORK, message = "Local network discovery")
            val networkOutcome = networkUseCase.run(settings.networkScanTimeoutMs) { progress ->
                _state.value = _state.value.copy(
                    message = "Network discovery ${(progress * 100).toInt()}%"
                )
            }
            applyOutcome(networkOutcome, DetectionSource.NETWORK, allEvidence, finalStatus)
            checkPause()

            // ---- 4. Bluetooth ----
            if (bluetoothGranted && caps.hasBluetooth) {
                _state.value = _state.value.copy(currentModule = DetectionSource.BLUETOOTH, message = "Bluetooth discovery")
                val bt = bluetoothUseCase.run(settings.bluetoothScanTimeoutMs)
                applyOutcome(bt, DetectionSource.BLUETOOTH, allEvidence, finalStatus)
            } else {
                finalStatus[DetectionSource.BLUETOOTH] = ModuleRunStatus.SKIPPED
            }
            checkPause()

            // ---- 5. RF hardware ----
            val rf = rfCheck.run()
            when (rf) {
                is ModuleOutcome.Unsupported -> {
                    finalStatus[DetectionSource.RF] = ModuleRunStatus.UNSUPPORTED
                }
                else -> {
                    finalStatus[DetectionSource.RF] = ModuleRunStatus.COMPLETED
                    applyOutcome(rf, DetectionSource.RF, allEvidence, finalStatus)
                }
            }

            // ---- 6. Fusion ----
            val fusionInput = FusionInput(allEvidence, caps, finalStatus)
            val output = fusionEngine.fuse(fusionInput, sessionId)
            val finishedAt = System.currentTimeMillis()
            val session = ScanSession(
                id = sessionId,
                startedAt = startedAt,
                finishedAt = finishedAt,
                durationMs = finishedAt - startedAt,
                status = SessionStatus.COMPLETED,
                classification = output.tier,
                summary = output.summary,
                findings = output.findings,
                moduleStatus = finalStatus
            )
            scanRepository.insert(session)
            _state.value = State(Phase.FINISHED, sessionId, null, finalStatus, output.summary)
        } catch (c: CancellationException) {
            _state.value.currentModule?.let { finalStatus[it] = ModuleRunStatus.CANCELLED }
            saveCancelledSession(sessionId, startedAt, finalStatus)
            _state.value = State(Phase.CANCELLED, sessionId, null, finalStatus, "Full scan cancelled.")
            throw c
        } catch (t: Throwable) {
            PrivacyLog.e("Full scan failed", t)
            _state.value.currentModule?.let { finalStatus[it] = ModuleRunStatus.FAILED }
            saveCancelledSession(sessionId, startedAt, finalStatus)
            _state.value = State(Phase.FAILED, sessionId, null, finalStatus, "Full scan failed: ${t.message}")
        } finally {
            bus.consumer = null
            paused = false
        }
    }

    private suspend fun checkPause() {
        if (paused && !resumeSignal.isCompleted) {
            resumeSignal.await()
        }
    }

    private suspend fun runCameraModule(
        bus: CameraFrameBus,
        source: DetectionSource,
        processor: CameraFrameProcessor,
        settings: UserSettings,
        durationMs: Long,
        evidenceOut: ArrayList<Evidence>,
        status: MutableMap<DetectionSource, ModuleRunStatus>
    ) {
        status[source] = ModuleRunStatus.RUNNING
        _state.value = _state.value.copy(currentModule = source, moduleStatus = status, message = "Running ${source.label}...")
        processor.reset()
        (processor as? com.lensora.app.data.detection.IrCapabilityProbe)?.onActiveCameraChanged()
        val frames = AtomicInteger(0)
        val hardwareOk = AtomicBoolean(true)
        bus.consumer = { image ->
            try {
                val frame = ImageProxyUtils.extract(
                    image = image,
                    needRgb = processor.requiresRgb,
                    mirror = bus.mirrorFrames
                )
                if (frame != null) {
                    val result = processor.process(frame, settings)
                    frames.incrementAndGet()
                    if (!result.hardwareSupported) hardwareOk.set(false)
                    if (result.evidence.isNotEmpty()) {
                        synchronized(evidenceOut) { evidenceOut.addAll(result.evidence) }
                    }
                }
            } catch (t: Throwable) {
                // a single bad frame must not kill the scan
            }
        }
        delay(durationMs)
        bus.consumer = null
        status[source] = when {
            frames.get() == 0 -> ModuleRunStatus.FAILED
            !hardwareOk.get() -> ModuleRunStatus.UNSUPPORTED
            else -> ModuleRunStatus.COMPLETED
        }
        val collected: Int
        synchronized(evidenceOut) { collected = countFor(evidenceOut, source) }
        val reason = when (status[source]) {
            ModuleRunStatus.FAILED -> "no camera frames were delivered"
            ModuleRunStatus.UNSUPPORTED -> "hardware capability reported as unsupported"
            else -> "completed"
        }
        _state.value = _state.value.copy(
            currentModule = null,
            moduleStatus = status,
            message = "${source.label} $reason (${collected} finding(s), ${frames.get()} frames)."
        )
    }

    private fun countFor(evidence: List<Evidence>, source: DetectionSource): Int =
        evidence.count { it.source == source }

    private fun applyOutcome(
        outcome: ModuleOutcome,
        source: DetectionSource,
        evidenceOut: ArrayList<Evidence>,
        status: MutableMap<DetectionSource, ModuleRunStatus>
    ) {
        when (outcome) {
            is ModuleOutcome.Completed -> {
                evidenceOut.addAll(outcome.evidence)
                status[source] = ModuleRunStatus.COMPLETED
            }
            ModuleOutcome.Unsupported -> status[source] = ModuleRunStatus.UNSUPPORTED
            ModuleOutcome.Skipped -> status[source] = ModuleRunStatus.SKIPPED
            is ModuleOutcome.Failed -> status[source] = ModuleRunStatus.FAILED
            ModuleOutcome.Cancelled -> status[source] = ModuleRunStatus.CANCELLED
        }
    }

    private suspend fun saveCancelledSession(sessionId: String, startedAt: Long, status: Map<DetectionSource, ModuleRunStatus>) {
        runCatching {
            val now = System.currentTimeMillis()
            scanRepository.insert(
                ScanSession(
                    id = sessionId,
                    startedAt = startedAt,
                    finishedAt = now,
                    durationMs = now - startedAt,
                    status = SessionStatus.CANCELLED,
                    classification = ConfidenceTier.UNVERIFIED,
                    summary = "Scan cancelled before completion.",
                    moduleStatus = status
                )
            )
        }
    }

    private fun defaultStatuses(): Map<DetectionSource, ModuleRunStatus> =
        DetectionSource.entries.associateWith { ModuleRunStatus.NOT_STARTED }.toMap()
}
