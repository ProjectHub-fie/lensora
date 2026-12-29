package com.lensora.app.feature.network

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
                "Probes only hosts on your own subnet with plain TCP connects. MAC addresses are " +
                    "usually blocked by Android and are never guessed. An unknown device is listed " +
                    "as unknown, not as a camera."
            )
            Spacer(Modifier.height(12.dp))
            if (ui.running) {
                LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text(
                    "Probing local hosts ${(ui.progress * 100).toInt()}%",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LensoraButton("Start network discovery") { viewModel.startScan() }
            }
            if (ui.localIp != null) {
                Spacer(Modifier.height(10.dp))
                Card(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "This device: ${ui.localIp}  •  ${ui.subnet}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${ui.scannedHosts} hosts probed  •  ${ui.reachableHosts} reachable  •  " +
                                "${ui.hosts.count { it.isIndicator }} with camera indicators",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (ui.message.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                InfoBanner(ui.message)
            }
            Spacer(Modifier.height(12.dp))
            if (ui.hosts.isNotEmpty()) {
                Text(
                    "Reachable devices",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn {
                    items(ui.hosts) { host ->
                        Card(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            )
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        host.ip,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        host.indicatorLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (host.isIndicator) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "Ports: ${host.ports}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    host.detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (host.reasons.isNotEmpty()) {
                                    Text(
                                        host.reasons.joinToString("; "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (!ui.running && ui.scannedHosts > 0) {
                InfoBanner("No reachable devices responded on this subnet.")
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
