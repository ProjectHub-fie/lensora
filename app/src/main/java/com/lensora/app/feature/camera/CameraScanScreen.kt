package com.lensora.app.feature.camera

import android.util.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lensora.app.data.camera.CameraFrameBus
import com.lensora.app.data.camera.LensoraCameraView
import com.lensora.app.data.camera.rememberCameraHostController
import com.lensora.app.data.detection.OverlayBox
import com.lensora.app.feature.components.InfoBanner
import com.lensora.app.feature.components.LensoraButton
import com.lensora.app.feature.components.ScanTopBar
import com.lensora.app.feature.components.SecondaryButton

private fun boxColor(key: String): Color = when (key) {
    "optical" -> Color(0xFF2BD6B4)
    "ir" -> Color(0xFFFF5FB2)
    "ai" -> Color(0xFF5B9BFF)
    else -> Color(0xFFFFC107)
}

@Composable
fun OverlayCanvas(boxes: List<OverlayBox>, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        for (box in boxes) {
            val l = box.left * size.width
            val t = box.top * size.height
            val r = box.right * size.width
            val b = box.bottom * size.height
            drawRoundRect(
                color = boxColor(box.colorKey),
                topLeft = Offset(l, t),
                size = androidx.compose.ui.geometry.Size((r - l).coerceAtLeast(2f), (b - t).coerceAtLeast(2f)),
                cornerRadius = CornerRadius(6f),
                style = Stroke(width = 4f)
            )
        }
    }
}

@Composable
fun CameraScanScreen(
    title: String,
    description: String,
    captureSeconds: Int = 12,
    viewModel: CameraScanViewModel,
    onBack: () -> Unit,
    onFinished: (sessionId: String) -> Unit
) {
    val ui by viewModel.ui.collectAsState()
    val bus = remember { CameraFrameBus() }
    LaunchedEffect(Unit) { viewModel.attachBus(bus) }
    val controller = rememberCameraHostController(bus, analysisResolution = Size(640, 480))
    val torchOn by controller.torchOn.collectAsState()
    val torchAvailable by controller.torchAvailable.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ScanTopBar(title, onBack)
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LensoraCameraView(controller, Modifier.fillMaxSize())
            OverlayCanvas(ui.overlays)
            if (ui.message.isNotEmpty() && !ui.capturing) {
                Box(Modifier.align(Alignment.BottomCenter).padding(12.dp)) {
                    InfoBanner(ui.message, Icons.Rounded.Warning)
                }
            }
        }
        Column(Modifier.padding(16.dp)) {
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            if (ui.capturing) {
                LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text(
                    "${(ui.progress * 100).toInt()}%  •  ${ui.evidenceCount} finding(s)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                SecondaryButton("Cancel investigation", onClick = { viewModel.cancelCapture() })
            } else {
                Row(Modifier.fillMaxWidth()) {
                    LensoraButton(
                        text = "Start ${captureSeconds}s investigation",
                        onClick = { viewModel.startCapture(captureSeconds * 1000L) },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(12.dp))
                    FilledTonalButton(
                        onClick = { controller.toggleTorch() },
                        enabled = torchAvailable
                    ) {
                        Icon(
                            if (torchOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            contentDescription = "Torch",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Live overlay shows only analysis hints. " +
                        "A reflection, IR glint or detected object is not proof of a hidden camera.",
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
    LaunchedEffect(ui.finished, ui.sessionId) {
        if (ui.finished) ui.sessionId?.let { onFinished(it) }
    }
}
