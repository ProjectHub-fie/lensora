package com.lensora.app.feature.network

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.data.local.SettingsRepository
import com.lensora.app.data.repository.DeviceCapabilitiesProvider
import com.lensora.app.data.repository.ScanRepository
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.Evidence
import com.lensora.app.domain.detection.ModuleOutcome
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
import kotlinx.coroutines.flow.collect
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

    data class HostRow(val ip: String, val ports: String, val detail: String)

    data class UiState(
        val running: Boolean = false,
        val progress: Float = 0f,
        val hosts: List<HostRow> = emptyList(),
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
            _ui.update { it.copy(running = true, progress = 0f, hosts = emptyList(), finished = false) }
            val outcome = networkUseCase.run(settings.networkScanTimeoutMs) { progress ->
                _ui.update { it.copy(progress = progress) }
            }
            val evidence = when (outcome) {
                is ModuleOutcome.Completed -> outcome.evidence
                else -> emptyList()
            }
            val hosts = extractHosts(evidence)
            _ui.update { it.copy(progress = 1f, hosts = hosts, running = false) }
            val caps = capabilitiesProvider.get()
            val moduleStatus = DetectionSource.entries.associateWith { ModuleRunStatus.NOT_STARTED }.toMap() +
                (DetectionSource.NETWORK to ModuleRunStatus.COMPLETED)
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
            val summaryMessage = when (outcome) {
                is ModuleOutcome.Completed -> outcome.summary
                else -> "Network scan failed."
            }
            _ui.update {
                it.copy(
                    finished = true,
                    sessionId = session.id,
                    message = summaryMessage
                )
            }
        }
    }

    private fun extractHosts(evidence: List<Evidence>): List<HostRow> =
        evidence.mapNotNull { ev ->
            val ip = ev.deviceInfo?.let { Regex("ip=([^ ]+)").find(it)?.groupValues?.getOrNull(1) }
                ?: return@mapNotNull null
            val ports = ev.deviceInfo?.let { Regex("p=([^ ]+)").find(it)?.groupValues?.getOrNull(1) } ?: "-"
            val detail = ev.meta["title"] ?: when (ev.evidenceType.name) {
                "IP_CAMERA_INDICATOR" -> "Possible camera indicator"
                "NETWORK_DEVICE" -> "Reachable device"
                else -> ev.evidenceType.description
            }
            HostRow(ip = ip, ports = ports, detail = detail)
        }

    override fun onCleared() {
        super.onCleared()
    }
}
