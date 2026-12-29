package com.lensora.app.feature.network

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.data.local.SettingsRepository
import com.lensora.app.data.repository.DeviceCapabilitiesProvider
import com.lensora.app.data.repository.ScanRepository
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.ModuleRunStatus
import com.lensora.app.domain.detection.ScanSession
import com.lensora.app.domain.detection.SessionStatus
import com.lensora.app.domain.usecases.FusionEngine
import com.lensora.app.domain.usecases.FusionInput
import com.lensora.app.domain.usecases.NetworkScanUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class NetworkScanViewModel @Inject constructor(
    private val networkUseCase: NetworkScanUseCase,
    private val settingsRepository: SettingsRepository,
    private val capabilitiesProvider: DeviceCapabilitiesProvider,
    private val fusionEngine: FusionEngine,
    private val scanRepository: ScanRepository
) : ViewModel() {

    data class HostRow(
        val ip: String,
        val ports: String,
        val detail: String,
        val indicatorLabel: String,
        val isIndicator: Boolean,
        val reasons: List<String>
    )

    data class UiState(
        val running: Boolean = false,
        val progress: Float = 0f,
        val hosts: List<HostRow> = emptyList(),
        val limitations: List<String> = emptyList(),
        val localIp: String? = null,
        val subnet: String? = null,
        val scannedHosts: Int = 0,
        val reachableHosts: Int = 0,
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
            _ui.update {
                it.copy(running = true, progress = 0f, hosts = emptyList(), finished = false, message = "")
            }
            val outcome = networkUseCase.execute(settings.networkScanTimeoutMs) { progress ->
                _ui.update { it.copy(progress = progress) }
            }
            val result = outcome.result
            val hosts = result.hosts.map { host ->
                HostRow(
                    ip = host.ip,
                    ports = host.openPorts.joinToString(", "),
                    detail = listOfNotNull(
                        host.httpTitle?.let { "title: $it" },
                        host.httpServer?.let { "server: $it" },
                        host.rtspBanner?.let { "RTSP: $it" },
                        host.mac?.let { "MAC $it" + (host.manufacturer?.let { m -> " ($m)" } ?: "") }
                    ).joinToString(" • ").ifEmpty { "No banner information" },
                    indicatorLabel = when {
                        !host.indicator.isIndicator -> "Unknown device"
                        host.indicator.strength.name == "STRONG" -> "Likely camera/streaming device"
                        host.indicator.strength.name == "MODERATE" -> "Possible camera indicator"
                        else -> "Streaming port open (weak)"
                    },
                    isIndicator = host.indicator.isIndicator,
                    reasons = host.indicator.reasons
                )
            }
            _ui.update {
                it.copy(
                    progress = 1f,
                    hosts = hosts,
                    running = false,
                    limitations = result.limitations,
                    localIp = result.localIp,
                    subnet = result.subnet,
                    scannedHosts = result.scannedHostCount,
                    reachableHosts = result.reachableHostCount
                )
            }

            val caps = capabilitiesProvider.get()
            val moduleStatus = DetectionSource.entries.associateWith { ModuleRunStatus.NOT_STARTED }.toMap() +
                (DetectionSource.NETWORK to if (result.localIp == null) {
                    ModuleRunStatus.SKIPPED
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
