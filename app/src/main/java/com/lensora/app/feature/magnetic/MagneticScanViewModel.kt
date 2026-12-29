package com.lensora.app.feature.magnetic

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.data.detection.MagneticSample
import com.lensora.app.data.detection.MagnetometerSampler
import com.lensora.app.data.local.SettingsRepository
import com.lensora.app.data.repository.DeviceCapabilitiesProvider
import com.lensora.app.data.repository.ScanRepository
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.Evidence
import com.lensora.app.domain.detection.EvidenceType
import com.lensora.app.domain.detection.ModuleRunStatus
import com.lensora.app.domain.detection.ScanSession
import com.lensora.app.domain.detection.SessionStatus
import com.lensora.app.domain.usecases.FusionEngine
import com.lensora.app.domain.usecases.FusionInput
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.math.abs

@HiltViewModel
class MagneticScanViewModel @Inject constructor(
    private val sampler: MagnetometerSampler,
    private val settingsRepository: SettingsRepository,
    private val capabilitiesProvider: DeviceCapabilitiesProvider,
    private val fusionEngine: FusionEngine,
    private val scanRepository: ScanRepository
) : ViewModel() {

    data class UiState(
        val available: Boolean = true,
        val thresholdU: Float = 25f,
        val sampling: Boolean = false,
        val running: Boolean = false,
        val progress: Float = 0f,
        val current: MagneticSample? = null,
        val baseline: Float? = null,
        val anomalyCount: Int = 0,
        val finished: Boolean = false,
        val sessionId: String? = null,
        val message: String = ""
    )

    private val _ui = MutableStateFlow(UiState(available = sampler.isAvailable()))
    val ui: StateFlow<UiState> = _ui

    private var runJob: Job? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { s ->
                _ui.update { it.copy(thresholdU = s.magneticThresholdU) }
            }
        }
    }

    fun toggleSampling() {
        if (_ui.value.running) return
        if (!sampler.isAvailable()) return
        if (_ui.value.sampling) {
            sampler.stop()
            _ui.update { it.copy(sampling = false) }
        } else {
            sampler.start()
            _ui.update { it.copy(sampling = true) }
            viewModelScope.launch {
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
                _ui.update { it.copy(message = "Magnetometer not available on this device.") }
                return@launch
            }
            val settings = settingsRepository.settings.first()
            sampler.start()
            val baselineSamples = ArrayList<Float>()
            var baseline: Float? = null
            var anomalies = 0
            var peakDev = 0f
            val start = System.currentTimeMillis()
            val durationMs = 10_000L
            _ui.update { it.copy(running = true, progress = 0f, anomalyCount = 0, finished = false) }
            try {
                withTimeoutOrNull(durationMs) {
                    sampler.samples.collect { sample ->
                        _ui.update { st -> st.copy(current = sample) }
                        val b = baseline
                        if (b == null) {
                            baselineSamples.add(sample.magnitude)
                            if (baselineSamples.size >= 30) {
                                baseline = baselineSamples.average().toFloat()
                                _ui.update { st -> st.copy(baseline = baseline) }
                            }
                        } else {
                            val dev = abs(sample.magnitude - b)
                            if (dev > settings.magneticThresholdU) {
                                anomalies++
                                if (dev > peakDev) peakDev = dev
                            }
                        }
                        val elapsed = System.currentTimeMillis() - start
                        _ui.update { st ->
                            st.copy(progress = (elapsed.toFloat() / durationMs).coerceIn(0f, 1f), anomalyCount = anomalies)
                        }
                    }
                }
            } finally {
                sampler.stop()
            }
            _ui.update { it.copy(progress = 1f) }
            val evidence = if (anomalies == 0) {
                emptyList()
            } else {
                listOf(
                    Evidence(
                        source = DetectionSource.MAGNETIC,
                        timestamp = System.currentTimeMillis(),
                        evidenceType = EvidenceType.MAGNETIC_ANOMALY,
                        observation = "Magnetic field deviated up to ${peakDev.toInt()} \u00B5T above the local baseline " +
                            "(${settings.magneticThresholdU.toInt()} \u00B5T threshold). Motors, speakers, chargers and metal cause this too.",
                        confidence = (peakDev / (settings.magneticThresholdU * 6f)).coerceIn(0f, 1f),
                        limitations = "A magnetic anomaly never confirms a hidden camera."
                    )
                )
            }
            val caps = capabilitiesProvider.get()
            val moduleStatus = DetectionSource.entries.associateWith { ModuleRunStatus.NOT_STARTED }.toMap() +
                (DetectionSource.MAGNETIC to ModuleRunStatus.COMPLETED)
            val out = fusionEngine.fuse(FusionInput(evidence, caps, moduleStatus), "pending")
            val now = System.currentTimeMillis()
            val session = ScanSession(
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
            _ui.update {
                it.copy(
                    running = false,
                    finished = true,
                    sessionId = session.id,
                    anomalyCount = evidence.size,
                    message = if (evidence.isEmpty()) "No magnetic anomaly above threshold recorded." else "${evidence.size} magnetic anomaly recorded."
                )
            }
        }
    }

    override fun onCleared() {
        sampler.stop()
        super.onCleared()
    }
}
