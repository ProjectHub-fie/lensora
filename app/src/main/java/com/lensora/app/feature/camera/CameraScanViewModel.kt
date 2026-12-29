package com.lensora.app.feature.camera

import androidx.camera.core.ImageProxy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.core.common.PrivacyLog
import com.lensora.app.data.camera.CameraFrameBus
import com.lensora.app.data.camera.ImageProxyUtils
import com.lensora.app.data.detection.CameraFrameProcessor
import com.lensora.app.data.detection.FrameResult
import com.lensora.app.data.detection.IrCapabilityProbe
import com.lensora.app.data.detection.Measurement
import com.lensora.app.data.detection.OverlayBox
import com.lensora.app.data.local.SettingsRepository
import com.lensora.app.data.local.UserSettings
import com.lensora.app.data.repository.DeviceCapabilitiesProvider
import com.lensora.app.data.repository.ScanRepository
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.Evidence
import com.lensora.app.domain.detection.ModuleRunStatus
import com.lensora.app.domain.detection.ScanSession
import com.lensora.app.domain.detection.SessionStatus
import com.lensora.app.domain.usecases.FusionEngine
import com.lensora.app.domain.usecases.FusionInput
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class IrTestUi(
    val available: Boolean = false,
    val running: Boolean = false,
    val result: String? = null
) {
    val conclusion: String? get() = result
}

data class CameraScanUiState(
    val settings: UserSettings = UserSettings(),
    val capturing: Boolean = false,
    val progress: Float = 0f,
    val overlays: List<OverlayBox> = emptyList(),
    val measurements: List<Measurement> = emptyList(),
    val statusNote: String = "",
    val hardwareSupported: Boolean = true,
    val framesAnalysed: Long = 0L,
    val frameAspect: Float = 4f / 3f,
    val evidenceCount: Int = 0,
    val finished: Boolean = false,
    val sessionId: String? = null,
    val message: String = "",
    val irTest: IrTestUi? = null
)

/**
 * Shared ViewModel for the camera-based single-module investigations
 * (optical, infrared, AI). Only real frames from [CameraFrameBus] are used and
 * every number shown in the UI comes from the processor's measurements.
 */
abstract class CameraScanViewModel(
    private val source: DetectionSource,
    private val processor: CameraFrameProcessor,
    private val settingsRepository: SettingsRepository,
    private val capabilitiesProvider: DeviceCapabilitiesProvider,
    private val fusionEngine: FusionEngine,
    private val scanRepository: ScanRepository
) : ViewModel() {

    private val _ui = MutableStateFlow(
        CameraScanUiState(
            irTest = if (processor is IrCapabilityProbe) IrTestUi(available = true) else null
        )
    )
    val ui: StateFlow<CameraScanUiState> = _ui

    private var bus: CameraFrameBus? = null
    private val accumulated = ArrayList<Evidence>()
    @Volatile
    private var capturing = false
    private var captureStart = 0L
    private var captureDurationMs = 0L
    private var progressJob: Job? = null
    private var captureJob: Job? = null
    private var irTestJob: Job? = null
    @Volatile
    private var framesAnalysed = 0L
    @Volatile
    private var hardwareSupported = true

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings: UserSettings ->
                _ui.update { it.copy(settings = settings) }
            }
        }
    }

    fun attachBus(bus: CameraFrameBus) {
        this.bus = bus
        bus.consumer = ::onFrame
    }

    /** Called by the preview when the active camera changes. */
    fun onActiveCameraChanged() {
        (processor as? IrCapabilityProbe)?.onActiveCameraChanged()
        _ui.update {
            it.copy(
                overlays = emptyList(),
                measurements = emptyList(),
                statusNote = "",
                irTest = if (processor is IrCapabilityProbe) IrTestUi(available = true) else it.irTest
            )
        }
        resetIrTestState()
    }

    private fun onFrame(image: ImageProxy) {
        try {
            val frame = ImageProxyUtils.extract(
                image = image,
                needRgb = processor.requiresRgb,
                mirror = bus?.mirrorFrames == true
            ) ?: return
            val settings = _ui.value.settings
            val aspect = if (frame.height > 0) frame.width.toFloat() / frame.height else 4f / 3f
            if (kotlin.math.abs(_ui.value.frameAspect - aspect) > 0.01f) {
                _ui.update { it.copy(frameAspect = aspect) }
            }
            val result = processor.process(frame, settings)
            framesAnalysed++
            if (!result.hardwareSupported) hardwareSupported = false
            applyResult(result)
            if (capturing && result.evidence.isNotEmpty()) {
                synchronized(accumulated) { accumulated.addAll(result.evidence) }
                _ui.update { st -> st.copy(evidenceCount = accumulated.size) }
            }
        } catch (t: Throwable) {
            PrivacyLog.e("Frame processing failed: ${t.message}")
        }
    }

    private fun applyResult(result: FrameResult) {
        _ui.update { st ->
            st.copy(
                overlays = result.overlays,
                measurements = result.measurements,
                statusNote = result.statusNote ?: "",
                hardwareSupported = result.hardwareSupported,
                framesAnalysed = framesAnalysed
            )
        }
    }

    fun startCapture(durationMs: Long = 12_000L) {
        if (capturing) return
        if ((processor as? IrCapabilityProbe)?.isIrTestActive() == true) finishIrTest()
        processor.reset()
        resetIrTestState()
        synchronized(accumulated) { accumulated.clear() }
        framesAnalysed = 0L
        hardwareSupported = true
        capturing = true
        captureStart = System.currentTimeMillis()
        captureDurationMs = durationMs
        _ui.update {
            it.copy(
                capturing = true,
                progress = 0f,
                evidenceCount = 0,
                finished = false,
                message = "Investigating - keep the phone steady and sweep slowly."
            )
        }
        progressJob = viewModelScope.launch {
            while (capturing) {
                val elapsed = System.currentTimeMillis() - captureStart
                _ui.update { st ->
                    st.copy(progress = (elapsed.toFloat() / captureDurationMs).coerceIn(0f, 1f))
                }
                delay(120)
            }
        }
        captureJob = viewModelScope.launch {
            delay(captureDurationMs)
            if (capturing) finishCapture()
        }
    }

    fun cancelCapture() {
        capturing = false
        progressJob?.cancel()
        captureJob?.cancel()
        _ui.update { it.copy(capturing = false, message = "Investigation cancelled.") }
    }

    private suspend fun finishCapture() {
        capturing = false
        progressJob?.cancel()
        progressJob = null
        // Do not cancel captureJob: this function runs *inside* it, and
        // cancelling it would abort the Room insert below.
        captureJob = null
        val evidence = synchronized(accumulated) { accumulated.toList() }
        val frames = framesAnalysed
        _ui.update { it.copy(progress = 1f) }
        val caps = capabilitiesProvider.get()

        val status = when {
            frames == 0L -> ModuleRunStatus.FAILED
            !hardwareSupported -> ModuleRunStatus.UNSUPPORTED
            evidence.isEmpty() -> ModuleRunStatus.COMPLETED
            else -> ModuleRunStatus.COMPLETED
        }
        val moduleStatus = DetectionSource.entries.associateWith { ModuleRunStatus.NOT_STARTED }.toMap() +
            (source to status)

        val frameLimitation = if (frames == 0L) {
            Evidence(
                source = source,
                timestamp = System.currentTimeMillis(),
                evidenceType = com.lensora.app.domain.detection.EvidenceType.HARDWARE_LIMITATION,
                observation = "No camera frames reached the analyser, so no measurement could be made.",
                validation = com.lensora.app.domain.detection.ValidationStatus.UNVERIFIED,
                hardwareSupport = com.lensora.app.domain.detection.HardwareSupport.UNSUPPORTED,
                limitations = "Check that no other app is using the camera and try again."
            )
        } else {
            null
        }
        val evidenceForFusion = if (frameLimitation != null) evidence + frameLimitation else evidence

        val sessionId = java.util.UUID.randomUUID().toString()
        val output = fusionEngine.fuse(FusionInput(evidenceForFusion, caps, moduleStatus), sessionId)
        val now = System.currentTimeMillis()
        val session = ScanSession(
            id = sessionId,
            startedAt = captureStart,
            finishedAt = now,
            durationMs = now - captureStart,
            status = SessionStatus.COMPLETED,
            classification = output.tier,
            summary = output.summary,
            findings = output.findings,
            moduleStatus = moduleStatus
        )
        scanRepository.insert(session)
        val message = when {
            frames == 0L -> "No camera frames arrived. Check camera access and retry."
            !hardwareSupported -> "The detector ran but reported its capability as unsupported; see the status note."
            evidence.isEmpty() -> "No camera indicators found. Review the measured values and try again."
            else -> "${evidence.size} observation(s) recorded for manual review."
        }
        _ui.update {
            it.copy(
                capturing = false,
                finished = true,
                sessionId = session.id,
                evidenceCount = evidence.size,
                message = message
            )
        }
    }

    // ---- IR compatibility test (only meaningful for the IR scanner) ----

    fun startIrTest(durationMs: Long = 8_000L) {
        val probe = processor as? IrCapabilityProbe ?: return
        if (probe.isIrTestActive()) return
        probe.beginIrTest()
        _ui.update {
            it.copy(
                irTest = IrTestUi(
                    available = true,
                    running = true,
                    result = "Recording baseline, then press a button on a TV remote pointed at the camera."
                )
            )
        }
        irTestJob = viewModelScope.launch {
            delay(durationMs)
            finishIrTest()
        }
    }

    fun finishIrTest() {
        val probe = processor as? IrCapabilityProbe ?: return
        irTestJob?.cancel()
        irTestJob = null
        if (!probe.isIrTestActive()) return
        val result = probe.finishIrTest()
        _ui.update {
            it.copy(
                irTest = IrTestUi(
                    available = true,
                    running = false,
                    result = result.conclusion
                )
            )
        }
    }

    private fun resetIrTestState() {
        irTestJob?.cancel()
        irTestJob = null
        if (processor is IrCapabilityProbe) {
            _ui.update { it.copy(irTest = IrTestUi(available = true)) }
        }
    }

    override fun onCleared() {
        bus?.consumer = null
        progressJob?.cancel()
        captureJob?.cancel()
        irTestJob?.cancel()
        super.onCleared()
    }
}
