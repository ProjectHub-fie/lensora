package com.lensora.app.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.BuildConfig
import com.lensora.app.data.local.Sensitivity
import com.lensora.app.data.local.SettingsRepository
import com.lensora.app.data.local.ThemeMode
import com.lensora.app.data.local.UserSettings
import com.lensora.app.data.repository.ScanRepository
import com.lensora.app.data.updates.ApkInstaller
import com.lensora.app.data.updates.UpdateChecker
import com.lensora.app.data.updates.isNewerVersion
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class UpdateUiState(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val updateAvailable: Boolean = false,
    val latestVersion: String? = null,
    val needInstallPermission: Boolean = false,
    val message: String? = null,
    val error: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val scanRepository: ScanRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {

    val settings: StateFlow<UserSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    private val _update = MutableStateFlow(UpdateUiState())
    val update: StateFlow<UpdateUiState> = _update.asStateFlow()
    private var latestApkUrl: String? = null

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

    fun checkForUpdates() {
        viewModelScope.launch {
            _update.value = UpdateUiState(checking = true)
            val info = withContext(Dispatchers.IO) { UpdateChecker().checkLatest() }
            if (info == null) {
                _update.value = UpdateUiState(
                    error = "No update source reachable. The release feed may be private or the device is offline."
                )
            } else {
                latestApkUrl = info.apkUrl
                val newer = isNewerVersion(BuildConfig.VERSION_NAME, info.latestVersion)
                _update.value = UpdateUiState(
                    latestVersion = info.latestVersion,
                    updateAvailable = newer,
                    message = if (newer) "LENSORA ${info.latestVersion} is available." else "You are up to date (${BuildConfig.VERSION_NAME})."
                )
            }
        }
    }

    fun openUnknownSourcesSettings() {
        ApkInstaller(context).openUnknownSourcesSettings()
    }

    fun downloadAndInstall() {
        val version = _update.value.latestVersion ?: return
        val apkUrl = latestApkUrl ?: return
        viewModelScope.launch {
            _update.value = _update.value.copy(downloading = true, error = null, message = null)
            if (!ApkInstaller(context).canRequestInstalls()) {
                _update.value = _update.value.copy(
                    downloading = false,
                    needInstallPermission = true,
                    error = "Allow LENSORA to install apps to continue the update."
                )
                return@launch
            }
            val file = withContext(Dispatchers.IO) { UpdateChecker().download(apkUrl, context.cacheDir) }
            if (file == null) {
                _update.value = _update.value.copy(downloading = false, error = "Download failed. Check your connection and try again.")
                return@launch
            }
            _update.value = _update.value.copy(downloading = false, message = "Preparing installation of ${version}…")
            val started = withContext(Dispatchers.IO) { ApkInstaller(context).install(file, 1001) }
            _update.value = if (started) {
                _update.value.copy(message = "Installing ${version}. Confirm on the system prompt.")
            } else {
                _update.value.copy(error = "Could not start the installer. Try checking 'Allow apps from this source' and retry.")
            }
        }
    }
}
