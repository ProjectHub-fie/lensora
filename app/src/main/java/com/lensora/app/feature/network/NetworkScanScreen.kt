package com.lensora.app.feature.network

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
import androidx.compose.material3.LinearProgressIndicator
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
import com.lensora.app.feature.components.InfoBanner
import com.lensora.app.feature.components.LensoraButton
import com.lensora.app.feature.components.ScanTopBar

@Composable
fun NetworkScanScreen(
    viewModel: NetworkScanViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onFinished: (String) -> Unit
) {
    val ui by viewModel.ui.collectAsState()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScanTopBar("Wi-Fi network", onBack)
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            InfoBanner(
                "Scans only your local subnet with plain TCP probes. MAC lookup is blocked by Android, " +
                    "so manufacturer data is unavailable - clearly documented instead of guessed."
            )
            Spacer(Modifier.height(14.dp))
            if (ui.running) {
                LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text("Probing local hosts ${(ui.progress * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LensoraButton("Start network discovery") { viewModel.startScan() }
            }
            if (ui.message.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                InfoBanner(ui.message)
            }
            Spacer(Modifier.height(12.dp))
            if (ui.hosts.isNotEmpty()) {
                Text("Reachable devices", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                Spacer(Modifier.height(8.dp))
                LazyColumn {
                    items(ui.hosts) { host ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(host.ip, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            Text(host.ports, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            host.detail,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(start = 0.dp)
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(ui.finished, ui.sessionId) {
        if (ui.finished) ui.sessionId?.let { onFinished(it) }
    }
}
