package com.lensora.app.feature.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lensora.app.core.permissions.rememberCameraPermissionState
import com.lensora.app.data.camera.CameraFrameBus
import com.lensora.app.data.detection.Measurement
import com.lensora.app.data.detection.OverlayBox
import com.lensora.app.feature.components.InfoBanner
import com.lensora.app.feature.components.LensoraButton
import com.lensora.app.feature.components.ScanTopBar
import com.lensora.app.feature.components.SecondaryButton
import com.lensora.app.feature.components.TonedButton

private fun boxColor(key: String): Color = when (key) {
    "optical" -> Color(0xFF2BD6B4)
    "ir" -> Color(0xFFFF5FB2)
    "ai" -> Color(0xFF5B9BFF)
    "reflection" -> Color(0xFFFFC107)
    else -> Color(0xFFFFC107)
}

@Composable
fun OverlayCanvas(
    boxes: List<OverlayBox>,
    modifier: Modifier = Modifier,
    frameAspect: Float = 4f / 3f
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        // PreviewView uses FIT_CENTER, so detections live inside the letterboxed
        // 4:3 content rect, not the whole container.
        val containerAspect = if (size.height > 0f) size.width / size.height else frameAspect
        val contentWidth = if (containerAspect > frameAspect) size.height * frameAspect else size.width
        val contentHeight = if (containerAspect > frameAspect) size.height else size.width / frameAspect
        val originX = (size.width - contentWidth) / 2f
        val originY = (size.height - contentHeight) / 2f
        for (box in boxes) {
            val left = originX + box.left * contentWidth
            val top = originY + box.top * contentHeight
            val right = originX + box.right * contentWidth
            val bottom = originY + box.bottom * contentHeight
            drawRoundRect(
                color = boxColor(box.colorKey),
                topLeft = Offset(left, top),
                size = androidx.compose.ui.geometry.Size(
                    (right - left).coerceAtLeast(2f),
                    (bottom - top).coerceAtLeast(2f)
                ),
                cornerRadius = CornerRadius(6f),
                style = Stroke(width = 4f)
            )
        }
    }
}

/**
 * Camera Scan, IR Scan and AI Scan share this screen. The live preview, torch,
 * camera switching, scanning frame and permission infrastructure are identical;
 * only the processor (and therefore the measurements) differs.
 */
@Composable
fun CameraScanScreen(
    title: String,
    description: String,
    captureSeconds: Int = 12,
    viewModel: CameraScanViewModel,
    onBack: () -> Unit,
    onFinished: (sessionId: String) -> Unit,
    irTestEnabled: Boolean = false
) {
    val ui by viewModel.ui.collectAsState()
    // The request is launched from the explicit "Enable camera access" button,
    // never from a cold LaunchedEffect before the Activity is RESUMED.
    val permission = rememberCameraPermissionState(autoRequest = false)

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ScanTopBar(title, onBack)
        CameraAccessPanel(permission) {
            val bus = remember { CameraFrameBus() }
            LaunchedEffect(Unit) { viewModel.attachBus(bus) }
            val controller = rememberCameraController(bus)
            val cameraState by controller.state.collectAsStateWithLifecycle()

            Box(
                Modifier
                    .weight(0.52f)
                    .fillMaxWidth()
            ) {
                ScannerPreview(
                    controller = controller,
                    modifier = Modifier.fillMaxSize(),
                    showScanFrame = true,
                    onCameraChanged = { viewModel.onActiveCameraChanged() }
                )
                OverlayCanvas(ui.overlays, frameAspect = ui.frameAspect)
            }

            Column(
                Modifier
                    .weight(0.48f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))

                // Scanner status directly below the preview.
                Card(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                when {
                                    ui.capturing -> "Investigating"
                                    !ui.hardwareSupported -> "Capability unavailable"
                                    ui.evidenceCount > 0 -> "${ui.evidenceCount} observation(s)"
                                    else -> "Live analysis"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "${ui.framesAnalysed} frames",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (ui.statusNote.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                ui.statusNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (ui.capturing) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { ui.progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${(ui.progress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (ui.measurements.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    MeasurementsCard(ui.measurements)
                }

                if (irTestEnabled && ui.irTest != null) {
                    Spacer(Modifier.height(10.dp))
                    IrTestCard(
                        running = ui.irTest!!.running,
                        result = ui.irTest!!.result,
                        onStart = { viewModel.startIrTest() },
                        onFinish = { viewModel.finishIrTest() },
                        enabled = !ui.capturing
                    )
                }

                if (ui.message.isNotEmpty() && !ui.capturing) {
                    Spacer(Modifier.height(10.dp))
                    InfoBanner(ui.message, Icons.Rounded.Warning)
                }

                Spacer(Modifier.height(12.dp))
                if (ui.capturing) {
                    SecondaryButton("Cancel investigation", onClick = { viewModel.cancelCapture() })
                } else {
                    Row(Modifier.fillMaxWidth()) {
                        LensoraButton(
                            text = "Start ${captureSeconds}s investigation",
                            enabled = cameraState.ready,
                            onClick = { viewModel.startCapture(captureSeconds * 1000L) },
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(10.dp))
                        if (cameraState.error != null) {
                            TonedButton(
                                "Retry camera",
                                modifier = Modifier.weight(1f),
                                onClick = { controller.retry() }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    "Every value above is measured from the live camera image. A reflection, " +
                        "colour signature or detected object is never proof of a hidden camera.",
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    LaunchedEffect(ui.finished, ui.sessionId) {
        if (ui.finished) ui.sessionId?.let { onFinished(it) }
    }
}

@Composable
private fun MeasurementsCard(measurements: List<Measurement>) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "Measured observations",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            measurements.forEach { measurement ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        measurement.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        measurement.value,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun IrTestCard(
    running: Boolean,
    result: String?,
    onStart: () -> Unit,
    onFinish: () -> Unit,
    enabled: Boolean
) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "IR compatibility test",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Keep the remote off for the first ~2 seconds while LENSORA records a baseline, " +
                    "then press a button with the remote pointed at the active camera. " +
                    "Only a real magenta transient is treated as infrared sensitivity.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (result != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    result,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(8.dp))
            if (running) {
                SecondaryButton("Finish test now", onClick = onFinish)
            } else {
                TonedButton(
                    "Run 8s IR test",
                    enabled = enabled,
                    onClick = onStart
                )
            }
        }
    }
}
