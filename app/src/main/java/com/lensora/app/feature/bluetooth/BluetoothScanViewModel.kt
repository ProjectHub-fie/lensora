package com.lensora.app.feature.bluetooth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.data.detection.DiscoveredBluetoothDevice
import com.lensora.app.data.local.SettingsRepository
import com.lensora.app.data.repository.DeviceCapabilitiesProvider
import com.lensora.app.data.repository.ScanRepository
import com.lensora.app.domain.detection.DetectionSource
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
        val limitations: List<String> = emptyList(),
        val adapterAvailable: Boolean = true,
        val adapterEnabled: Boolean = true,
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
            _ui.update { it.copy(running = true, devices = emptyList(), finished = false, message = "") }
            val outcome = bluetoothUseCase.execute(settings.bluetoothScanTimeoutMs)
            val result = outcome.result
            _ui.update {
                it.copy(
                    running = false,
                    devices = result.devices,
                    limitations = result.limitations,
                    adapterAvailable = result.adapterAvailable,
                    adapterEnabled = result.adapterEnabled
                )
            }

            val caps = capabilitiesProvider.get()
            val moduleStatus = DetectionSource.entries.associateWith { ModuleRunStatus.NOT_STARTED }.toMap() +
                (DetectionSource.BLUETOOTH to if (!result.adapterAvailable) {
                    ModuleRunStatus.UNSUPPORTED
                } else {
                    ModuleRunStatus.COMPLETED
                })
            val sessionId = java.util.UUID.randomUUID().toString()
            val out = fusionEngine.fuse(FusionInput(outcome.evidence, caps, moduleStatus), sessionId)
            val now = System.currentTimeMillis()
            val session = ScanSession(
                id = sessionId,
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
            _ui.update {
                it.copy(
                    finished = true,
                    sessionId = session.id,
                    message = outcome.summary
                )
            }
        }
    }
}
