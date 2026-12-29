package com.lensora.app.feature.infrared

import androidx.compose.runtime.Composable
import androidx.hilt.navigation.compose.hiltViewModel
import com.lensora.app.feature.camera.CameraScanScreen

@Composable
fun InfraredScanScreen(
    viewModel: InfraredScanViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onFinished: (String) -> Unit
) {
    CameraScanScreen(
        title = "Infrared analysis",
        description = "Looks for bright, purple-tinted spots that appear when IR light leaks into the image. " +
            "Most rear cameras have IR-cut filters; front cameras often do not. " +
            "Test with a TV remote before interpreting results.",
        captureSeconds = 10,
        viewModel = viewModel,
        onBack = onBack,
        onFinished = onFinished
    )
}
