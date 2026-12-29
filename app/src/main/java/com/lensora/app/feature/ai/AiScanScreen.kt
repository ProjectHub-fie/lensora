package com.lensora.app.feature.ai

import androidx.compose.runtime.Composable
import androidx.hilt.navigation.compose.hiltViewModel
import com.lensora.app.feature.camera.CameraScanScreen

@Composable
fun AiScanScreen(
    viewModel: AiScanViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onFinished: (String) -> Unit
) {
    CameraScanScreen(
        title = "AI object detection",
        description = "Runs a real LiteRT model (SSD MobileNet, COCO) fully on-device. " +
            "It detects common objects - it is NOT a dedicated hidden-camera classifier, " +
            "and confident detections are only context, never proof.",
        captureSeconds = 10,
        viewModel = viewModel,
        onBack = onBack,
        onFinished = onFinished
    )
}
