package com.lensora.app.feature.infrared

import com.lensora.app.data.detection.InfraredFrameProcessor
import com.lensora.app.data.local.SettingsRepository
import com.lensora.app.data.repository.DeviceCapabilitiesProvider
import com.lensora.app.data.repository.ScanRepository
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.usecases.FusionEngine
import com.lensora.app.feature.camera.CameraScanViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class InfraredScanViewModel @Inject constructor(
    infraredProcessor: InfraredFrameProcessor,
    settingsRepository: SettingsRepository,
    capabilitiesProvider: DeviceCapabilitiesProvider,
    fusionEngine: FusionEngine,
    scanRepository: ScanRepository
) : CameraScanViewModel(
    DetectionSource.INFRARED,
    infraredProcessor,
    settingsRepository,
    capabilitiesProvider,
    fusionEngine,
    scanRepository
)
