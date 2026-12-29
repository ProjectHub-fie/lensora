package com.lensora.app.feature.bluetooth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lensora.app.core.permissions.LensoraPermissions
import com.lensora.app.core.permissions.rememberPermissionRequest
import com.lensora.app.feature.components.InfoBanner
import com.lensora.app.feature.components.LensoraButton
import com.lensora.app.feature.components.LoadingSpinner
import com.lensora.app.feature.components.ScanTopBar
import com.lensora.app.feature.components.SecondaryButton

@Composable
fun BluetoothScanScreen(
    viewModel: BluetoothScanViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onFinished: (String) -> Unit
) {
    val ui by viewModel.ui.collectAsState()
    val permission = rememberPermissionRequest(*LensoraPermissions.bluetoothPermissionsForScan())
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScanTopBar("Bluetooth", onBack)
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            InfoBanner(
                "Finds classic, discoverable Bluetooth devices. Most hidden cameras are not " +
                    "discoverable, so an empty result is normal and is not evidence that none exist."
            )
            Spacer(Modifier.height(12.dp))
            when {
                !permission.allGranted -> {
                    SecondaryButton("Grant Bluetooth scan permission") { permission.request() }
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton("Open app settings") { permission.openSettings() }
                }
                ui.running -> LoadingSpinner("Discovering nearby Bluetooth devices…")
                else -> LensoraButton("Start Bluetooth discovery") { viewModel.startScan() }
            }
            if (!ui.adapterAvailable) {
                Spacer(Modifier.height(10.dp))
                InfoBanner("Bluetooth is unsupported on this device. Status: UNSUPPORTED.")
            } else if (!ui.adapterEnabled) {
                Spacer(Modifier.height(10.dp))
                InfoBanner("Bluetooth is turned off. Enable it in Android settings to scan.")
            }
            if (ui.message.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                InfoBanner(ui.message)
            }
            Spacer(Modifier.height(12.dp))
            if (ui.devices.isNotEmpty()) {
                Text(
                    "Devices found (${ui.devices.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn {
                    items(ui.devices) { device ->
                        Card(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        device.name ?: "Unnamed device",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        device.majorClass,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    buildString {
                                        device.address?.let { append("$it  ") }
                                        if (device.bonded) append("paired  ")
                                        device.rssi?.let { append("RSSI $it dBm") }
                                    }.ifBlank { "No address exposed (Android privacy)" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            if (ui.limitations.isNotEmpty() && !ui.running) {
                Spacer(Modifier.height(10.dp))
                ui.limitations.forEach { limitation ->
                    Text(
                        "• $limitation",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
    LaunchedEffect(ui.finished, ui.sessionId) {
        if (ui.finished) ui.sessionId?.let { onFinished(it) }
    }
}
