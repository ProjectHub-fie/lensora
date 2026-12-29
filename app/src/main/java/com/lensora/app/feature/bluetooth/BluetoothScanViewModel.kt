package com.lensora.app.feature.bluetooth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.data.detection.DiscoveredBluetoothDevice
import com.lensora.app.data.local.SettingsRepository
import com.lensora.app.data.repository.DeviceCapabilitiesProvider
import com.lensora.app.data.repository.ScanRepository
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.Evidence
import com.lensora.app.domain.detection.EvidenceType
import com.lensora.app.domain.detection.ModuleOutcome
import com.lensora.app.domain.detection.ModuleRunStatus
import com.lensora.app.domain.detection.ScanSession
import com.lensora.app.domain.detection.SessionStatus
import com.lensora.app.domain.usecases.BluetoothScanUseCase
import com.lensora.app.domain.usecases.FusionEngine
import com.lensora.app.domain.usecases.FusionInput
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BluetoothScanViewModel @Inject constructor(
    private val bluetoothUseCase: BluetoothScanUseCase,
    private val settingsRepository: SettingsRepository,
    private val capabilitiesProvider: DeviceCapabilitiesProvider,
    private val fusionEngine: FusionEngine,
    private val scanRepository: ScanRepository
) : ViewModel() {

    data class UiState(
        val running: Boolean = false,
        val devices: List<DiscoveredBluetoothDevice> = emptyList(),
        val finished: Boolean = false,
        val sessionId: String? = null,
        val message: String = ""
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui
    private var job: Job? = null

    fun startScan() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            val startedAt = System.currentTimeMillis()
            _ui.update { it.copy(running = true, devices = emptyList(), finished = false) }
            val outcome = bluetoothUseCase.run(settings.bluetoothScanTimeoutMs)
            val devices: List<DiscoveredBluetoothDevice>
            val evidence: List<Evidence>
            when (outcome) {
                is ModuleOutcome.Completed -> {
                    devices = outcome.evidence.mapNotNull { ev ->
                        val name = Regex("'([^']*)'").find(ev.observation)?.groupValues?.getOrNull(1)
                        val major = ev.deviceInfo?.let { Regex("major=([^ ]+)").find(it)?.groupValues?.getOrNull(1) } ?: "Unknown"
                        DiscoveredBluetoothDevice(name = name, address = null, majorClass = major, bonded = false, rssi = null)
                    }
                    evidence = outcome.evidence
                }
                else -> {
                    devices = emptyList()
                    evidence = emptyList()
                }
            }
            _ui.update { it.copy(running = false, devices = devices) }
            val caps = capabilitiesProvider.get()
            val moduleStatus = DetectionSource.entries.associateWith { ModuleRunStatus.NOT_STARTED }.toMap() +
                (DetectionSource.BLUETOOTH to ModuleRunStatus.COMPLETED)
            val out = fusionEngine.fuse(FusionInput(evidence, caps, moduleStatus), "pending")
            val now = System.currentTimeMillis()
            val session = ScanSession(
                startedAt = startedAt,
                finishedAt = now,
                durationMs = now - startedAt,
                status = SessionStatus.COMPLETED,
                classification = out.tier,
                summary = out.summary,
                findings = out.findings,
                moduleStatus = moduleStatus
            )
            scanRepository.insert(session)
            val msg = when (outcome) {
                is ModuleOutcome.Completed -> outcome.summary
                else -> "Bluetooth scan could not run."
            }
            _ui.update { it.copy(finished = true, sessionId = session.id, message = msg) }
        }
    }
}
