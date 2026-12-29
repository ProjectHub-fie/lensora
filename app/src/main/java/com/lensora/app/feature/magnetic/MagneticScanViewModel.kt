package com.lensora.app.feature.magnetic

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.data.detection.MagneticSample
import com.lensora.app.data.detection.MagnetometerSampler
import com.lensora.app.data.local.SettingsRepository
import com.lensora.app.data.repository.DeviceCapabilitiesProvider
import com.lensora.app.data.repository.ScanRepository
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.ModuleOutcome
import com.lensora.app.domain.detection.ModuleRunStatus
import com.lensora.app.domain.detection.ScanSession
import com.lensora.app.domain.detection.SessionStatus
import com.lensora.app.domain.usecases.FusionEngine
import com.lensora.app.domain.usecases.FusionInput
import com.lensora.app.domain.usecases.MagneticScanUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MagneticScanViewModel @Inject constructor(
    private val sampler: MagnetometerSampler,
    private val magneticUseCase: MagneticScanUseCase,
    private val settingsRepository: SettingsRepository,
    private val capabilitiesProvider: DeviceCapabilitiesProvider,
    private val fusionEngine: FusionEngine,
    private val scanRepository: ScanRepository
) : ViewModel() {

    data class UiState(
        val available: Boolean = false,
        val sensorName: String = "",
        val sensorRange: Float = 0f,
        val thresholdU: Float = 25f,
        val sampling: Boolean = false,
        val running: Boolean = false,
        val progress: Float = 0f,
        val current: MagneticSample? = null,
        val baseline: Float? = null,
        val sustainedAnomalies: Int = 0,
        val peakDeviation: Float = 0f,
        val finished: Boolean = false,
        val sessionId: String? = null,
        val message: String = ""
    )

    private val info = sampler.sensorInfo()
    private val _ui = MutableStateFlow(
        UiState(
            available = sampler.isAvailable(),
            sensorName = info.name,
            sensorRange = info.maxRange,
            thresholdU = 25f
        )
    )
    val ui: StateFlow<UiState> = _ui

    private var runJob: Job? = null
    private var samplingJob: Job? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _ui.update { it.copy(thresholdU = settings.magneticThresholdU) }
            }
        }
    }

    fun toggleSampling() {
        if (!sampler.isAvailable() || _ui.value.running) return
        if (_ui.value.sampling) {
            samplingJob?.cancel()
            sampler.stop()
            _ui.update { it.copy(sampling = false) }
        } else {
            sampler.start()
            _ui.update { it.copy(sampling = true) }
            samplingJob = viewModelScope.launch {
                sampler.samples.collect { sample ->
                    _ui.update { it.copy(current = sample) }
                }
            }
        }
    }

    fun runScan() {
        if (runJob?.isActive == true) return
        runJob = viewModelScope.launch {
            if (!sampler.isAvailable()) {
                _ui.update { it.copy(message = "This device has no magnetometer; magnetic analysis is unavailable.") }
                return@launch
            }
            val settings = settingsRepository.settings.first()
            val start = System.currentTimeMillis()
            _ui.update {
                it.copy(
                    running = true,
                    progress = 0f,
                    sustainedAnomalies = 0,
                    peakDeviation = 0f,
                    finished = false,
                    message = ""
                )
            }
            val progressJob = launch {
                while (_ui.value.running) {
                    val elapsed = System.currentTimeMillis() - start
                    _ui.update { st ->
                        st.copy(progress = (elapsed / 10_000f).coerceIn(0f, 1f))
                    }
                    kotlinx.coroutines.delay(120)
                }
            }
            val outcome = magneticUseCase.run(settings.magneticThresholdU, 10_000L)
            progressJob.cancel()
            sampler.stop()
            _ui.update { it.copy(running = false, progress = 1f, sampling = false) }

            val evidence = (outcome as? ModuleOutcome.Completed)?.evidence.orEmpty()
            val caps = capabilitiesProvider.get()
            val magneticStatus = when (outcome) {
                is ModuleOutcome.Completed -> ModuleRunStatus.COMPLETED
                ModuleOutcome.Unsupported -> ModuleRunStatus.UNSUPPORTED
                ModuleOutcome.Skipped -> ModuleRunStatus.SKIPPED
                is ModuleOutcome.Failed -> ModuleRunStatus.FAILED
                ModuleOutcome.Cancelled -> ModuleRunStatus.CANCELLED
            }
            val moduleStatus = DetectionSource.entries.associateWith { ModuleRunStatus.NOT_STARTED }.toMap() +
                (DetectionSource.MAGNETIC to magneticStatus)
            val sessionId = java.util.UUID.randomUUID().toString()
            val out = fusionEngine.fuse(FusionInput(evidence, caps, moduleStatus), sessionId)
            val now = System.currentTimeMillis()
            val session = ScanSession(
                id = sessionId,
                startedAt = start,
                finishedAt = now,
                durationMs = now - start,
                status = SessionStatus.COMPLETED,
                classification = out.tier,
                summary = out.summary,
                findings = out.findings,
                moduleStatus = moduleStatus
            )
            scanRepository.insert(session)
            val summary = (outcome as? ModuleOutcome.Completed)?.summary ?: "Magnetic survey finished."
            val anomaly = evidence.firstOrNull()?.meta
            _ui.update {
                it.copy(
                    finished = true,
                    sessionId = session.id,
                    message = summary,
                    sustainedAnomalies = evidence.size,
                    peakDeviation = anomaly?.get("peakDeviation")?.toFloatOrNull() ?: 0f,
                    baseline = anomaly?.get("baseline")?.toFloatOrNull() ?: it.baseline
                )
            }
        }
    }

    override fun onCleared() {
        samplingJob?.cancel()
        sampler.stop()
        super.onCleared()
    }
}
