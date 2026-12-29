package com.lensora.app.feature.fullscan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lensora.app.data.camera.CameraFrameBus
import com.lensora.app.data.repository.DeviceCapabilitiesProvider
import com.lensora.app.domain.detection.DeviceCapabilities
import com.lensora.app.domain.usecases.FullScanCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class FullScanViewModel @Inject constructor(
    private val coordinator: FullScanCoordinator,
    private val capabilitiesProvider: DeviceCapabilitiesProvider
) : ViewModel() {

    val state: StateFlow<FullScanCoordinator.State> = coordinator.state
    private var runJob: Job? = null

    val caps: DeviceCapabilities get() = capabilitiesProvider.get()

    fun start(bus: CameraFrameBus, cameraGranted: Boolean, bluetoothGranted: Boolean) {
        if (runJob?.isActive == true) return
        coordinator.reset()
        runJob = viewModelScope.launch {
            coordinator.run(bus, cameraGranted, bluetoothGranted)
        }
    }

    fun pause() = coordinator.setPaused(true)
    fun resume() = coordinator.setPaused(false)

    fun cancel() {
        runJob?.cancel()
    }
}
