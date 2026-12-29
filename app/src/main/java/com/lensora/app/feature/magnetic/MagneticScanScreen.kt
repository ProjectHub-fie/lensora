package com.lensora.app.feature.magnetic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.lensora.app.feature.components.SecondaryButton

@Composable
fun MagneticScanScreen(
    viewModel: MagneticScanViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onFinished: (String) -> Unit
) {
    val ui by viewModel.ui.collectAsState()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScanTopBar("Magnetic field", onBack)
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            InfoBanner(
                "Reads the real magnetometer. Deviations come from motors, speakers, chargers and " +
                    "metal furniture at least as often as from electronics - never proof of a camera."
            )
            Spacer(Modifier.height(14.dp))

            if (!ui.available) {
                InfoBanner("This device has no magnetometer. Magnetic analysis is unavailable.")
                Spacer(Modifier.height(10.dp))
                Text(
                    "Status: UNSUPPORTED - sensor not present.",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val magnitude = ui.current?.magnitude ?: 0f
                        Text(
                            String.format(java.util.Locale.US, "%.1f", magnitude),
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "µT total magnitude (live)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { (magnitude / 150f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            AxisValue("X", ui.current?.x)
                            AxisValue("Y", ui.current?.y)
                            AxisValue("Z", ui.current?.z)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Sensor: ${ui.sensorName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Range ±${String.format(java.util.Locale.US, "%.0f", ui.sensorRange)} µT  •  " +
                                "Threshold ${ui.thresholdU.toInt()} µT",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Baseline: ${ui.baseline?.let { String.format(java.util.Locale.US, "%.1f µT", it) } ?: "measured during the survey"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (ui.sustainedAnomalies > 0) {
                            Text(
                                "Sustained deviations: ${ui.sustainedAnomalies}  •  peak " +
                                    String.format(java.util.Locale.US, "%.1f", ui.peakDeviation) +
                                    " µT above baseline",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                if (ui.running) {
                    LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Recording ${(ui.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    SecondaryButton(if (ui.sampling) "Stop live sampling" else "Start live sampling") {
                        viewModel.toggleSampling()
                    }
                    Spacer(Modifier.height(10.dp))
                    LensoraButton("Run 10s magnetic survey") { viewModel.runScan() }
                }
                if (ui.message.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    InfoBanner(ui.message)
                }
            }
        }
    }
    LaunchedEffect(ui.finished, ui.sessionId) {
        if (ui.finished) ui.sessionId?.let { onFinished(it) }
    }
}

@Composable
private fun AxisValue(label: String, value: Float?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            String.format(java.util.Locale.US, "%+.1f", value ?: 0f),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
