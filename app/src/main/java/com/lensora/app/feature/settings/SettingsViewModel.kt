package com.lensora.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.data.local.Sensitivity
import com.lensora.app.data.local.SettingsRepository
import com.lensora.app.data.local.ThemeMode
import com.lensora.app.data.local.UserSettings
import com.lensora.app.data.repository.ScanRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val scanRepository: ScanRepository
) : ViewModel() {

    val settings: StateFlow<UserSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    fun setTheme(mode: ThemeMode) { viewModelScope.launch { settingsRepository.setTheme(mode) } }
    fun setSensitivity(s: Sensitivity) { viewModelScope.launch { settingsRepository.setOpticalSensitivity(s) } }
    fun setAiFrequency(n: Int) { viewModelScope.launch { settingsRepository.setAiFrequency(n) } }
    fun setAiThreads(n: Int) { viewModelScope.launch { settingsRepository.setAiThreads(n) } }
    fun setCameraResolution(res: String) { viewModelScope.launch { settingsRepository.setCameraResolution(res) } }
    fun setMagneticThreshold(f: Float) { viewModelScope.launch { settingsRepository.setMagneticThreshold(f) } }
    fun setNetworkTimeout(ms: Long) { viewModelScope.launch { settingsRepository.setNetworkTimeout(ms) } }
    fun setBluetoothTimeout(ms: Long) { viewModelScope.launch { settingsRepository.setBluetoothTimeout(ms) } }

    fun clearHistory(onDone: () -> Unit) {
        viewModelScope.launch {
            scanRepository.clearAll()
            onDone()
        }
    }
}
