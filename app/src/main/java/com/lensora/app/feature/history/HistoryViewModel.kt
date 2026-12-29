package com.lensora.app.feature.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.data.repository.ScanRepository
import com.lensora.app.domain.detection.ScanSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val scanRepository: ScanRepository
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val sessions: List<ScanSession> = emptyList(),
        val query: String = "",
        val sortNewest: Boolean = true
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    fun load() {
        viewModelScope.launch {
            val sessions = scanRepository.getSessions()
            _ui.update { it.copy(loading = false, sessions = sorted(sessions, it.sortNewest)) }
        }
    }

    fun search(query: String) {
        _ui.update { it.copy(query = query) }
        viewModelScope.launch {
            val sessions = if (query.isBlank()) scanRepository.getSessions() else scanRepository.search(query)
            _ui.update { st -> st.copy(sessions = sorted(sessions, st.sortNewest)) }
        }
    }

    fun toggleSort() {
        _ui.update { it.copy(sortNewest = !it.sortNewest) }
        _ui.update { st -> st.copy(sessions = sorted(st.sessions, st.sortNewest)) }
    }

    fun deleteSession(id: String) {
        viewModelScope.launch {
            scanRepository.deleteSession(id)
            load()
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            scanRepository.clearAll()
            load()
        }
    }

    private fun sorted(sessions: List<ScanSession>, newest: Boolean): List<ScanSession> =
        if (newest) sessions.sortedByDescending { it.startedAt } else sessions.sortedBy { it.startedAt }
}
