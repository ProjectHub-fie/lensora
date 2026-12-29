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
        description = "Measures real magenta/violet point emitters in the live image. Run the " +
            "IR compatibility test with a TV remote first: most rear cameras have an IR-cut filter, " +
            "so a purple spot is colour evidence only until this camera proves it can see infrared.",
        captureSeconds = 10,
        viewModel = viewModel,
        onBack = onBack,
        onFinished = onFinished,
        irTestEnabled = true
    )
}
