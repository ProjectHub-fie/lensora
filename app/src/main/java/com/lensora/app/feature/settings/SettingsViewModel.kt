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
import com.lensora.app.data.updates.ApkVerifier
import com.lensora.app.data.updates.InstallLaunch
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
import kotlinx.coroutines.flow.update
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
    val error: String? = null,
    val verifiedPackage: String? = null,
    val downloadSha256: String? = null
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
                val canInstall = ApkInstaller(context).canRequestInstalls()
                _update.value = UpdateUiState(
                    latestVersion = info.latestVersion,
                    updateAvailable = newer,
                    needInstallPermission = newer && !canInstall,
                    message = if (newer) "LENSORA ${info.latestVersion} is available." else "You are up to date (${BuildConfig.VERSION_NAME})."
                )
            }
        }
    }

    /** Re-reads the real Android install permission (never a cached value). */
    fun refreshInstallPermission() {
        val canInstall = ApkInstaller(context).canRequestInstalls()
        _update.update { current ->
            current.copy(needInstallPermission = !canInstall && current.updateAvailable)
        }
    }

    fun openUnknownSourcesSettings() {
        ApkInstaller(context).openUnknownSourcesSettings()
        refreshInstallPermission()
    }

    fun downloadAndInstall() {
        val version = _update.value.latestVersion ?: return
        val apkUrl = latestApkUrl ?: return
        viewModelScope.launch {
            _update.value = _update.value.copy(downloading = true, error = null, message = null)
            val installer = ApkInstaller(context)
            if (!installer.canRequestInstalls()) {
                _update.value = _update.value.copy(
                    downloading = false,
                    needInstallPermission = true,
                    error = "Allow LENSORA to install apps to continue the update."
                )
                return@launch
            }
            val downloaded = withContext(Dispatchers.IO) { UpdateChecker().download(apkUrl, context.cacheDir) }
            if (downloaded == null) {
                _update.value = _update.value.copy(
                    downloading = false,
                    error = "Download failed or was incomplete. Check your connection and try again."
                )
                return@launch
            }
            val verification = withContext(Dispatchers.IO) {
                ApkVerifier.verify(context, downloaded.file)
            }
            if (!verification.valid) {
                _update.value = _update.value.copy(
                    downloading = false,
                    error = "Downloaded update rejected: ${verification.reason}"
                )
                return@launch
            }
            _update.value = _update.value.copy(
                downloading = false,
                verifiedPackage = verification.packageName,
                downloadSha256 = downloaded.sha256,
                message = "Verified ${verification.versionName} " +
                    "(${downloaded.bytes / 1024} KB, SHA-256 ${downloaded.sha256.take(12)}…). " +
                    "Opening the Android installer…"
            )
            when (val launch = withContext(Dispatchers.Main) { installer.launchInstaller(downloaded.file) }) {
                InstallLaunch.Started -> _update.value = _update.value.copy(
                    message = "Installing ${version}. Confirm on the Android system prompt."
                )
                InstallLaunch.NeedPermission -> _update.value = _update.value.copy(
                    needInstallPermission = true,
                    error = "Android still reports that LENSORA may not install apps."
                )
                is InstallLaunch.Failed -> _update.value = _update.value.copy(
                    error = "Could not start the installer: ${launch.reason}"
                )
            }
        }
    }
}
