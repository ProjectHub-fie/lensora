package com.lensora.app.feature.camera

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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

private fun cameraPermissionGranted(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

private fun shouldShowRationale(context: Context): Boolean {
    val activity = context as? android.app.Activity ?: return false
    return ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
}

private fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
    )
}

@Composable
private fun CameraPermissionPanel(
    permanentlyDenied: Boolean,
    requestDenied: Boolean,
    onRequest: () -> Unit
) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Rounded.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.height(48.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "Camera access required",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "LENSORA needs camera access to inspect possible hidden camera lenses and analyze infrared light where supported.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        LensoraButton("Grant Camera Permission", onClick = onRequest)
        if (permanentlyDenied) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Open App Settings", onClick = { openAppSettings(context) })
            Spacer(Modifier.height(8.dp))
            Text(
                "Permission was permanently denied. Allow camera access in Settings, then return to this screen.",
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else if (requestDenied) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Open App Settings", onClick = { openAppSettings(context) })
            Spacer(Modifier.height(8.dp))
            Text(
                "If the permission dialog no longer appears, use Open App Settings to enable camera access.",
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Spacer(Modifier.height(8.dp))
            Text(
                "The preview starts automatically once the permission is granted.",
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CameraErrorPanel(message: String, onRetry: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Rounded.VideocamOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.height(48.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        SecondaryButton("Retry", onClick = onRetry)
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
    val context = LocalContext.current
    val ui by viewModel.ui.collectAsState()

    var hasCameraPermission by remember {
        mutableStateOf(cameraPermissionGranted(context))
    }
    var requestDenied by remember { mutableStateOf(false) }
    var permanentlyDenied by remember { mutableStateOf(false) }
    var autoAsked by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        requestDenied = !granted
        permanentlyDenied = !granted && !shouldShowRationale(context)
    }

    // Ask for CAMERA automatically the first time the screen opens, so the
    // dialog always appears when the user taps a scanner.
    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !autoAsked) {
            autoAsked = true
            requestDenied = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Re-check permission when returning to the screen (e.g. from Android
    // Settings) and after background/foreground transitions.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = cameraPermissionGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ScanTopBar(title, onBack)
        if (hasCameraPermission) {
            val bus = remember { CameraFrameBus() }
            LaunchedEffect(Unit) { viewModel.attachBus(bus) }
            val controller = rememberCameraHostController(bus, analysisResolution = Size(640, 480))
            val torchOn by controller.torchOn.collectAsState()
            val torchAvailable by controller.torchAvailable.collectAsState()
            val cameraError by controller.cameraError.collectAsState()

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                LensoraCameraView(controller, Modifier.fillMaxSize())
                OverlayCanvas(ui.overlays)
                if (cameraError != null) {
                    CameraErrorPanel(cameraError!!, onRetry = { controller.retry() })
                }
                if (ui.message.isNotEmpty() && !ui.capturing && cameraError == null) {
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
        } else {
            CameraPermissionPanel(
                permanentlyDenied = permanentlyDenied,
                requestDenied = requestDenied,
                onRequest = {
                    autoAsked = true
                    permissionLauncher.launch(Manifest.permission.CAMERA)
                }
            )
        }
    }
    LaunchedEffect(ui.finished, ui.sessionId) {
        if (ui.finished) ui.sessionId?.let { onFinished(it) }
    }
}
