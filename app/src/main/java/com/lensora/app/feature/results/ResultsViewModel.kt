package com.lensora.app.feature.results

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.data.reports.PdfReportGenerator
import com.lensora.app.data.repository.DeviceCapabilitiesProvider
import com.lensora.app.data.repository.ScanRepository
import com.lensora.app.domain.detection.DeviceCapabilities
import com.lensora.app.domain.detection.InvestigationStatus
import com.lensora.app.domain.detection.ScanSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class ResultsViewModel @Inject constructor(
    private val scanRepository: ScanRepository,
    private val capabilitiesProvider: DeviceCapabilitiesProvider,
    private val pdfGenerator: PdfReportGenerator
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val deleted: Boolean = false,
        val session: ScanSession? = null,
        val caps: DeviceCapabilities = DeviceCapabilities(),
        val reportFile: File? = null,
        val message: String = ""
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    fun load(sessionId: String) {
        viewModelScope.launch {
            val session = scanRepository.getSession(sessionId)
            _ui.value = UiState(
                loading = false,
                session = session,
                caps = capabilitiesProvider.get()
            )
        }
    }

    fun updateFindingStatus(findingId: String, status: InvestigationStatus) {
        viewModelScope.launch {
            scanRepository.updateFindingStatus(findingId, status)
            load(_ui.value.session?.id.orEmpty())
        }
    }

    fun updateNotes(notes: String) {
        val id = _ui.value.session?.id ?: return
        viewModelScope.launch {
            scanRepository.updateNotes(id, notes)
            load(id)
        }
    }

    fun generateReport() {
        val session = _ui.value.session ?: return
        val caps = _ui.value.caps
        viewModelScope.launch {
            runCatching {
                val file = pdfGenerator.generate(session, caps)
                _ui.update { it.copy(reportFile = file, message = "Report generated.") }
            }.onFailure {
                _ui.update { it.copy(message = "Report generation failed: ${it.message}") }
            }
        }
    }

    fun delete() {
        val id = _ui.value.session?.id ?: return
        viewModelScope.launch {
            scanRepository.deleteSession(id)
            _ui.update { it.copy(deleted = true) }
        }
    }
}
