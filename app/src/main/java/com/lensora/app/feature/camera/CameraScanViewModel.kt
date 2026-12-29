package com.lensora.app.feature.camera

import androidx.camera.core.ImageProxy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.data.camera.CameraFrameBus
import com.lensora.app.data.camera.ImageProxyUtils
import com.lensora.app.data.detection.CameraFrameProcessor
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
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CameraScanUiState(
    val settings: UserSettings = UserSettings(),
    val capturing: Boolean = false,
    val progress: Float = 0f,
    val overlays: List<OverlayBox> = emptyList(),
    val evidenceCount: Int = 0,
    val finished: Boolean = false,
    val sessionId: String? = null,
    val message: String = ""
)

/**
 * Shared ViewModel for the camera-based single-module investigations
 * (optical, infrared, AI). Real frames from [CameraFrameBus] are processed by
 * the module-specific [CameraFrameProcessor].
 */
abstract class CameraScanViewModel(
    private val source: DetectionSource,
    private val processor: CameraFrameProcessor,
    private val settingsRepository: SettingsRepository,
    private val capabilitiesProvider: DeviceCapabilitiesProvider,
    private val fusionEngine: FusionEngine,
    private val scanRepository: ScanRepository
) : ViewModel() {

    private val _ui = MutableStateFlow(CameraScanUiState())
    val ui: StateFlow<CameraScanUiState> = _ui

    private var bus: CameraFrameBus? = null
    private val accumulated = ArrayList<Evidence>()
    private var capturing = false
    private var captureStart = 0L
    private var captureDurationMs = 0L
    private var progressJob: Job? = null
    private var captureJob: Job? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _ui.update { it.copy(settings = settings) }
            }
        }
    }

    fun attachBus(bus: CameraFrameBus) {
        this.bus = bus
        bus.consumer = ::onFrame
    }

    private fun onFrame(image: ImageProxy) {
        try {
            if (!ImageProxyUtils.isSupported(image)) return
            val gray = ImageProxyUtils.toGrayscale(image)
            val rgb = ImageProxyUtils.toRgb(image)
            val settings = _ui.value.settings
            val result = processor.process(rgb, gray, image.width, image.height, 0L, settings)
            _ui.update { it.copy(overlays = result.overlays) }
            if (capturing && result.evidence.isNotEmpty()) {
                synchronized(accumulated) { accumulated.addAll(result.evidence) }
                _ui.update { st -> st.copy(evidenceCount = accumulated.size) }
            }
        } catch (t: Throwable) {
            // a single frame must never crash the investigation loop
        }
    }

    fun startCapture(durationMs: Long = 12_000L) {
        if (capturing) return
        processor.reset()
        synchronized(accumulated) { accumulated.clear() }
        capturing = true
        captureStart = System.currentTimeMillis()
        captureDurationMs = durationMs
        _ui.update {
            it.copy(capturing = true, progress = 0f, evidenceCount = 0, finished = false, message = "Investigating - keep the phone steady...")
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
        captureJob?.cancel()
        val evidence = synchronized(accumulated) { accumulated.toList() }
        _ui.update { it.copy(progress = 1f) }
        val caps = capabilitiesProvider.get()
        val moduleStatus = DetectionSource.entries.associateWith { ModuleRunStatus.NOT_STARTED }.toMap() +
            (source to ModuleRunStatus.COMPLETED)
        val output = fusionEngine.fuse(FusionInput(evidence, caps, moduleStatus), "pending")
        val now = System.currentTimeMillis()
        val session = ScanSession(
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
        _ui.update {
            it.copy(
                capturing = false,
                finished = true,
                sessionId = session.id,
                evidenceCount = evidence.size,
                message = if (evidence.isEmpty()) "No candidates recorded. Review the live view and try again." else "${evidence.size} finding(s) recorded for review."
            )
        }
    }

    override fun onCleared() {
        bus?.consumer = null
        progressJob?.cancel()
        captureJob?.cancel()
        super.onCleared()
    }
}
