package com.lensora.app.feature.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lensora.app.core.common.Formatters
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.feature.components.DetectorCard
import com.lensora.app.feature.components.LensoraButton
import com.lensora.app.feature.components.SectionHeader
import com.lensora.app.feature.components.TierPill

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel = hiltViewModel(),
    onFullScan: () -> Unit,
    onDetector: (DetectionSource) -> Unit,
    onHistory: () -> Unit,
    onSettings: () -> Unit
) {
    val ui by viewModel.ui.collectAsState()
    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "LENSORA",
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "See what shouldn't be seen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onSettings) {
                    Icon(Icons.Rounded.Settings, "Settings", tint = MaterialTheme.colorScheme.onBackground)
                }
            }
        }
        item {
            Card(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
            ) {
                Column(Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.GppMaybe, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Text("Full Security Scan", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Runs every detector your hardware supports, fuses the evidence and produces an explainable report.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    LensoraButton("Start Full Scan", onClick = onFullScan)
                }
            }
        }
        item { SectionHeader("Individual detectors") }
        val detectorOrder = listOf(
            DetectionSource.OPTICAL,
            DetectionSource.INFRARED,
            DetectionSource.AI,
            DetectionSource.MAGNETIC,
            DetectionSource.NETWORK,
            DetectionSource.BLUETOOTH,
            DetectionSource.RF
        )
        val subtitles = mapOf(
            DetectionSource.OPTICAL to "Bright & circular reflection hints",
            DetectionSource.INFRARED to "IR-emitter colour signature",
            DetectionSource.AI to "On-device object detection",
            DetectionSource.MAGNETIC to "Magnetic deviation survey",
            DetectionSource.NETWORK to "Local subnet device discovery",
            DetectionSource.BLUETOOTH to "Nearby discoverable devices",
            DetectionSource.RF to "Needs external hardware"
        )
        detectorOrder.chunked(2).forEach { pair ->
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { source ->
                        val available = when (source) {
                            DetectionSource.OPTICAL, DetectionSource.INFRARED, DetectionSource.AI -> ui.caps.hasCamera
                            DetectionSource.MAGNETIC -> ui.caps.hasMagnetometer
                            DetectionSource.NETWORK -> ui.caps.hasWifi
                            DetectionSource.BLUETOOTH -> ui.caps.hasBluetooth
                            DetectionSource.RF -> false
                            DetectionSource.FUSION -> true
                        }
                        DetectorCard(
                            source = source,
                            subtitle = subtitles[source] ?: "",
                            available = available,
                            onClick = { onDetector(source) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        item {
            SectionHeader("Latest investigation")
            val session = ui.latestSession
            if (session == null) {
                Text(
                    "No scans yet. Run your first scan to see findings here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                Card(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TierPill(session.classification)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                Formatters.timestamp(session.startedAt),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            session.summary.ifEmpty { "Scan summary" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${session.findings.size} finding(s) • ${Formatters.duration(session.durationMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(16.dp))
            Card(
                Modifier.fillMaxWidth().clickableRow(onHistory),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Scan history (${ui.sessionCount})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun Modifier.clickableRow(onClick: () -> Unit): Modifier =
    clickable(onClick = onClick)
