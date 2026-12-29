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
        description = "Runs the bundled LiteRT SSD MobileNet (COCO) model fully on-device and " +
            "shows real bounding boxes, confidence and inference time. It is a generic object " +
            "detector, NOT a hidden-camera classifier: detections are context and never raise the " +
            "camera investigation priority.",
        captureSeconds = 10,
        viewModel = viewModel,
        onBack = onBack,
        onFinished = onFinished
    )
}
