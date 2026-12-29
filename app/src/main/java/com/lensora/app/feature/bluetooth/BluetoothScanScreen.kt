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
                "Finds classic, discoverable Bluetooth devices in range. Most hidden cameras are not " +
                    "Bluetooth-discoverable, so an empty result is normal and not evidence."
            )
            Spacer(Modifier.height(14.dp))
            when {
                !permission.allGranted -> SecondaryButton("Grant Bluetooth scan permission") { permission.request() }
                ui.running -> LoadingSpinner("Discovering nearby Bluetooth devices…")
                else -> LensoraButton("Start Bluetooth discovery") { viewModel.startScan() }
            }
            if (ui.message.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                InfoBanner(ui.message)
            }
            Spacer(Modifier.height(12.dp))
            if (ui.devices.isNotEmpty()) {
                Text("Devices found", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                Spacer(Modifier.height(8.dp))
                LazyColumn {
                    items(ui.devices) { d ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                d.name ?: "Unnamed device",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(d.majorClass, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(ui.finished, ui.sessionId) {
        if (ui.finished) ui.sessionId?.let { onFinished(it) }
    }
}
