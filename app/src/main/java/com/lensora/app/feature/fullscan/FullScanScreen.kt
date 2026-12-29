package com.lensora.app.feature.fullscan

import android.util.Size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lensora.app.core.permissions.LensoraPermissions
import com.lensora.app.core.permissions.rememberPermissionRequest
import com.lensora.app.data.camera.CameraFrameBus
import com.lensora.app.data.camera.LensoraCameraView
import com.lensora.app.data.camera.rememberCameraHostController
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.ModuleRunStatus
import com.lensora.app.domain.usecases.FullScanCoordinator
import com.lensora.app.feature.components.LensoraButton
import com.lensora.app.feature.components.ScanTopBar
import com.lensora.app.feature.components.icon
import com.lensora.app.feature.components.SecondaryButton
import com.lensora.app.feature.components.TonedButton

private fun statusColor(status: ModuleRunStatus): Color = when (status) {
    ModuleRunStatus.NOT_STARTED -> Color(0xFF7A8A94)
    ModuleRunStatus.RUNNING -> Color(0xFF2BD6B4)
    ModuleRunStatus.COMPLETED -> Color(0xFF66BB6A)
    ModuleRunStatus.SKIPPED -> Color(0xFF90A4AE)
    ModuleRunStatus.UNSUPPORTED -> Color(0xFF90A4AE)
    ModuleRunStatus.FAILED -> Color(0xFFEF5350)
    ModuleRunStatus.CANCELLED -> Color(0xFFB0BEC5)
    ModuleRunStatus.PAUSED -> Color(0xFFFFCA28)
}

@Composable
fun FullScanScreen(
    viewModel: FullScanViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onFinished: (String) -> Unit
) {
    val state by viewModel.state.collectAsState()
    val caps = viewModel.caps
    val bus = remember { CameraFrameBus() }
    val cameraPermission = rememberPermissionRequest(LensoraPermissions.CAMERA)
    val bluetoothPermission = rememberPermissionRequest(*LensoraPermissions.bluetoothPermissionsForScan())

    val cameraNeeded = caps.hasCamera
    val bluetoothNeeded = caps.hasBluetooth
    val ready = (!cameraNeeded || cameraPermission.allGranted) && (!bluetoothNeeded || bluetoothPermission.allGranted)

    val controller = rememberCameraHostController(bus, analysisResolution = Size(640, 480))

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScanTopBar("Full scan", onBack)
        Box(
            Modifier
                .weight(0.5f)
                .fillMaxWidth()
        ) {
            if (caps.hasCamera && cameraPermission.allGranted && state.phase == FullScanCoordinator.Phase.IDLE) {
                LensoraCameraView(controller, Modifier.fillMaxSize())
            } else if (caps.hasCamera && cameraPermission.allGranted) {
                LensoraCameraView(controller, Modifier.fillMaxSize())
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No rear camera available on this device.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Column(
            Modifier
                .weight(0.5f)
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                state.message.ifEmpty { "Check the areas you want to scan." },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            ModuleStatusList(state)
            Spacer(Modifier.height(12.dp))
            when (state.phase) {
                FullScanCoordinator.Phase.IDLE -> {
                    if (!cameraNeeded || cameraPermission.allGranted) {
                        if (!bluetoothNeeded || bluetoothPermission.allGranted) {
                            LensoraButton("Start full scan") {
                                viewModel.start(bus, cameraPermission.allGranted, bluetoothPermission.allGranted)
                            }
                        } else {
                            SecondaryButton("Grant Bluetooth permission") { bluetoothPermission.request() }
                        }
                    } else {
                        SecondaryButton("Grant camera permission") { cameraPermission.request() }
                    }
                }
                FullScanCoordinator.Phase.RUNNING -> {
                    Row(Modifier.fillMaxWidth()) {
                        TonedButton("Pause", modifier = Modifier.weight(1f), onClick = { viewModel.pause() })
                        Spacer(Modifier.width(10.dp))
                        SecondaryButton("Cancel", modifier = Modifier.weight(1f), onClick = { viewModel.cancel() })
                    }
                }
                FullScanCoordinator.Phase.PAUSED -> {
                    Row(Modifier.fillMaxWidth()) {
                        TonedButton("Resume", modifier = Modifier.weight(1f), onClick = { viewModel.resume() })
                        Spacer(Modifier.width(10.dp))
                        SecondaryButton("Cancel", modifier = Modifier.weight(1f), onClick = { viewModel.cancel() })
                    }
                }
                FullScanCoordinator.Phase.CANCELLED, FullScanCoordinator.Phase.FAILED -> {
                    SecondaryButton("Back to dashboard", onClick = onBack)
                }
                FullScanCoordinator.Phase.FINISHED -> Unit
            }
        }
    }
    LaunchedEffect(state.phase, state.sessionId) {
        if (state.phase == FullScanCoordinator.Phase.FINISHED) {
            state.sessionId?.let { onFinished(it) }
        }
    }
}

@Composable
private fun ModuleStatusList(state: FullScanCoordinator.State) {
    Column(Modifier.fillMaxWidth()) {
        DetectionSource.entries
            .filter { it != DetectionSource.FUSION }
            .forEach { source ->
                val status = state.moduleStatus[source] ?: ModuleRunStatus.NOT_STARTED
                val isCurrent = state.currentModule == source && status == ModuleRunStatus.RUNNING
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = source.icon(),
                        contentDescription = null,
                        tint = if (isCurrent) MaterialTheme.colorScheme.primary else statusColor(status),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        source.label,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        status.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor(status)
                    )
                }
            }
    }
}
