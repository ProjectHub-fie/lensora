package com.lensora.app.feature.camera

import android.util.Size
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NoPhotography
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.camera.view.PreviewView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lensora.app.core.designsystem.TealAccent
import com.lensora.app.core.permissions.CameraPermissionState
import com.lensora.app.data.camera.CameraFrameBus
import com.lensora.app.data.camera.CameraUiState
import com.lensora.app.data.camera.LensFacing
import com.lensora.app.data.camera.CameraXController
import com.lensora.app.feature.components.InfoBanner
import com.lensora.app.feature.components.LensoraButton
import com.lensora.app.feature.components.SecondaryButton

@Composable
fun rememberCameraController(
    bus: CameraFrameBus,
    resolution: Size? = Size(640, 480)
): CameraXController {
    val context = LocalContext.current
    val lifecycleOwner: LifecycleOwner = LocalLifecycleOwner.current
    return remember(bus, resolution, lifecycleOwner) {
        CameraXController(context, lifecycleOwner, bus, resolution)
    }
}

/**
 * Shared live CameraX preview with flashlight, front/rear switch and the
 * scanning frame. Used by Camera Scan, IR Scan and Full Scan.
 */
@Composable
fun ScannerPreview(
    controller: CameraXController,
    modifier: Modifier = Modifier,
    showScanFrame: Boolean = true,
    onCameraChanged: () -> Unit = {}
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val configuration = LocalConfiguration.current

    LaunchedEffect(state.facing) { onCameraChanged() }

    Box(modifier = modifier.background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                    setBackgroundColor(android.graphics.Color.BLACK)
                }.also { view ->
                    controller.attach(view)
                    controller.start()
                }
            },
            update = {
                // Read orientation so this block runs when the device rotates.
                if (configuration.orientation > 0) controller.updateRotation()
            }
        )
        if (showScanFrame) {
            ScanningFrameOverlay(Modifier.fillMaxSize())
        }
        CameraControls(
            state = state,
            onTorch = { controller.toggleTorch() },
            onSwitch = { controller.switchCamera() },
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp)
        )
        state.error?.let { message ->
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 12.dp, vertical = 64.dp)
            ) {
                InfoBanner(message, Icons.Rounded.Warning)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { controller.release() }
    }
}

@Composable
private fun CameraControls(
    state: CameraUiState,
    onTorch: () -> Unit,
    onSwitch: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ControlButton(
            onClick = onTorch,
            enabled = state.torchAvailable,
            contentDescription = if (state.torchOn) {
                "Turn flashlight off"
            } else {
                "Turn flashlight on"
            }
        ) {
            Icon(
                if (state.torchOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                contentDescription = null,
                tint = if (state.torchAvailable) Color.White else Color.White.copy(alpha = 0.4f)
            )
        }
        ControlButton(
            onClick = onSwitch,
            enabled = state.canSwitch,
            contentDescription = if (state.facing == LensFacing.BACK) {
                "Switch to front camera"
            } else {
                "Switch to rear camera"
            }
        ) {
            Icon(
                Icons.Rounded.Cameraswitch,
                contentDescription = null,
                tint = if (state.canSwitch) Color.White else Color.White.copy(alpha = 0.4f)
            )
        }
    }
}

@Composable
private fun ControlButton(
    onClick: () -> Unit,
    enabled: Boolean,
    contentDescription: String,
    content: @Composable () -> Unit
) {
    val label = contentDescription
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.55f),
        modifier = Modifier.size(48.dp)
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier
                .size(48.dp)
                .semantics { this.contentDescription = label }
        ) {
            content()
        }
    }
}

/**
 * Four animated corner brackets, a centred scanning region and a subtle moving
 * scan line. The overlay draws only; it never intercepts touch events, so the
 * camera controls stay usable and analysis is unaffected.
 */
@Composable
fun ScanningFrameOverlay(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "scan-frame")
    val pulse by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "corner-pulse"
    )
    val line by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "scan-line"
    )
    Canvas(
        modifier = modifier.semantics {
            contentDescription = "Scanning frame with animated corner brackets and scan line"
        }
    ) {
        val frameWidth = size.width * 0.76f
        val frameHeight = minOf(size.height * 0.72f, frameWidth * 1.25f)
        val left = (size.width - frameWidth) / 2f
        val top = (size.height - frameHeight) / 2f
        val right = left + frameWidth
        val bottom = top + frameHeight
        val corner = minOf(frameWidth, frameHeight) * 0.16f
        val stroke = 3.dp.toPx()
        val accent = TealAccent

        // Very light scrim outside the scanning region keeps the live preview visible.
        drawRect(Color.Black.copy(alpha = 0.10f), topLeft = Offset(0f, 0f), size = androidx.compose.ui.geometry.Size(left, size.height))
        drawRect(Color.Black.copy(alpha = 0.10f), topLeft = Offset(right, 0f), size = androidx.compose.ui.geometry.Size(size.width - right, size.height))

        val bracketColor = accent.copy(alpha = 0.55f + 0.45f * pulse)
        fun bracket(from: Offset, cornerPoint: Offset, to: Offset) {
            drawLine(bracketColor, from, cornerPoint, strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(bracketColor, cornerPoint, to, strokeWidth = stroke, cap = StrokeCap.Round)
        }
        bracket(Offset(left, top + corner), Offset(left, top), Offset(left + corner, top))
        bracket(Offset(right - corner, top), Offset(right, top), Offset(right, top + corner))
        bracket(Offset(right, bottom - corner), Offset(right, bottom), Offset(right - corner, bottom))
        bracket(Offset(left + corner, bottom), Offset(left, bottom), Offset(left, bottom - corner))

        val lineY = top + frameHeight * line
        drawLine(
            color = accent.copy(alpha = 0.18f),
            start = Offset(left, lineY),
            end = Offset(right, lineY),
            strokeWidth = 2.dp.toPx()
        )
        drawLine(
            color = accent.copy(alpha = 0.85f),
            start = Offset(left + frameWidth * 0.12f, lineY),
            end = Offset(right - frameWidth * 0.12f, lineY),
            strokeWidth = 1.5.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

/** Permission / hardware panel shared by every scanner. */
@Composable
fun CameraAccessPanel(
    permission: CameraPermissionState,
    onGranted: @Composable () -> Unit
) {
    when {
        !permission.hardwareAvailable -> CameraMessagePanel(
            icon = Icons.Rounded.NoPhotography,
            title = "Camera unsupported",
            message = "This device reports no usable camera hardware, so the camera-based " +
                "detectors cannot run. Other detectors (magnetic, network, Bluetooth) are still " +
                "available from the dashboard."
        )
        permission.granted -> onGranted()
        else -> CameraMessagePanel(
            icon = Icons.Rounded.Lock,
            title = "Camera access required",
            message = "LENSORA uses the real camera image to measure reflections. " +
                "Nothing is uploaded and no frames are stored.",
            primaryLabel = "Enable camera access",
            onPrimary = permission.request,
            secondaryLabel = if (permission.deniedOnce || permission.permanentlyDenied) {
                "Open app settings"
            } else {
                null
            },
            onSecondary = {
                permission.openSettings()
                permission.refresh()
            },
            footnote = when {
                permission.permanentlyDenied ->
                    "Permission is blocked. Enable Camera in Android settings, then return here; " +
                        "this screen refreshes automatically."
                permission.deniedOnce ->
                    "Camera was denied. You can retry, or allow Camera in Android settings."
                else ->
                    "Android will show its permission dialog when you tap the button."
            }
        )
    }
}

@Composable
private fun CameraMessagePanel(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    message: String,
    primaryLabel: String? = null,
    onPrimary: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    footnote: String? = null
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(8.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (primaryLabel != null && onPrimary != null) {
            Spacer(Modifier.height(16.dp))
            LensoraButton(primaryLabel, onClick = onPrimary)
        }
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton(secondaryLabel, onClick = onSecondary)
        }
        if (footnote != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                footnote,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
