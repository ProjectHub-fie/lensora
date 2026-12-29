package com.lensora.app.feature.optical

import androidx.compose.runtime.Composable
import androidx.hilt.navigation.compose.hiltViewModel
import com.lensora.app.feature.camera.CameraScanScreen

@Composable
fun OpticalScanScreen(
    viewModel: OpticalScanViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onFinished: (String) -> Unit
) {
    CameraScanScreen(
        title = "Optical lens scan",
        description = "Detects bright, circular reflection candidates typical of lens glass. " +
            "Sweep the room slowly and use the flashlight to spot reflections on lenses, screens and glossy objects.",
        captureSeconds = 12,
        viewModel = viewModel,
        onBack = onBack,
        onFinished = onFinished
    )
}
