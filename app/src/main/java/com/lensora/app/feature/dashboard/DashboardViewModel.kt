package com.lensora.app.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.data.local.SettingsRepository
import com.lensora.app.data.local.UserSettings
import com.lensora.app.data.repository.DeviceCapabilitiesProvider
import com.lensora.app.data.repository.ScanRepository
import com.lensora.app.domain.detection.DeviceCapabilities
import com.lensora.app.domain.detection.ScanSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val capabilitiesProvider: DeviceCapabilitiesProvider,
    private val scanRepository: ScanRepository
) : ViewModel() {

    data class UiState(
        val settings: UserSettings = UserSettings(),
        val caps: DeviceCapabilities = DeviceCapabilities(),
        val latestSession: ScanSession? = null,
        val sessionCount: Int = 0
    )

    private val _ui = MutableStateFlow(UiState(caps = capabilitiesProvider.get()))
    val ui: StateFlow<UiState> = _ui

    init {
        viewModelScope.launch {
            combine(
                settingsRepository.settings,
                scanRepository.observeSessions()
            ) { settings, sessions ->
                UiState(
                    settings = settings,
                    caps = capabilitiesProvider.get(),
                    latestSession = sessions.firstOrNull(),
                    sessionCount = sessions.size
                )
            }.collect { _ui.value = it }
        }
    }
}
