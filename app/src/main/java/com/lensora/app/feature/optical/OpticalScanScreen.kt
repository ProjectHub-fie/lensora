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
        description = "Measures small, round, high-contrast features in the live image: bright " +
            "specular reflections and dark lens-like apertures. Sweep slowly, use the flashlight and " +
            "inspect every candidate by hand. Reflections are shown separately and never counted as cameras.",
        captureSeconds = 12,
        viewModel = viewModel,
        onBack = onBack,
        onFinished = onFinished
    )
}
