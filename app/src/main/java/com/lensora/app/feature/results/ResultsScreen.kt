package com.lensora.app.feature.results

import android.content.Intent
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.platform.LocalContext
import com.lensora.app.core.common.Formatters
import com.lensora.app.domain.detection.Finding
import com.lensora.app.domain.detection.InvestigationStatus
import com.lensora.app.feature.components.InfoBanner
import com.lensora.app.feature.components.ScanTopBar
import com.lensora.app.feature.components.SecondaryButton
import com.lensora.app.feature.components.TierPill
import com.lensora.app.feature.components.TonedButton

@Composable
fun ResultsScreen(
    sessionId: String,
    viewModel: ResultsViewModel = hiltViewModel(),
    onBack: () -> Unit
) {
    val ui by viewModel.ui.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(sessionId) { viewModel.load(sessionId) }

    LaunchedEffect(ui.deleted) {
        if (ui.deleted) onBack()
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScanTopBar("Investigation results", onBack)
        val session = ui.session
        if (session == null) {
            if (ui.loading) {
                com.lensora.app.feature.components.LoadingSpinner("Loading results…")
            } else {
                Column(Modifier.padding(16.dp)) {
                    InfoBanner("This investigation record no longer exists.")
                    Spacer(Modifier.height(12.dp))
                    SecondaryButton("Back", onClick = onBack)
                }
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TierPill(session.classification)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        session.classification.label + " investigation priority",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Not proof that a camera exists.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.outline
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Started ${Formatters.timestamp(session.startedAt)}  •  ${Formatters.duration(session.durationMs)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    session.summary,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (ui.message.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    InfoBanner(ui.message)
                }
                Spacer(Modifier.height(12.dp))
                Row {
                    TonedButton(
                        "Export PDF",
                        modifier = Modifier.weight(1f),
                        onClick = { viewModel.generateReport() }
                    )
                    Spacer(Modifier.width(10.dp))
                    SecondaryButton(
                        "Share",
                        modifier = Modifier.weight(1f),
                        enabled = ui.reportFile != null
                    ) {
                        val file = ui.reportFile ?: return@SecondaryButton
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            file
                        )
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "application/pdf"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(share, "Share LENSORA report"))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (session.findings.isEmpty()) {
                item {
                    InfoBanner("No findings recorded in this investigation.")
                }
            } else {
                item {
                    Text("Findings (${session.findings.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    Spacer(Modifier.height(8.dp))
                }
                items(session.findings) { finding ->
                    FindingCard(
                        finding = finding,
                        onStatus = { status -> viewModel.updateFindingStatus(finding.id, status) }
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
            item {
                Spacer(Modifier.height(12.dp))
                var notes by remember(session.id) { mutableStateOf(session.notes) }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it; viewModel.updateNotes(it) },
                    label = { Text("Investigation notes") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(16.dp))
                IconButton(
                    onClick = { viewModel.delete() },
                    modifier = Modifier.alignOnOwn()
                ) {
                    Icon(Icons.Rounded.Delete, "Delete record", tint = MaterialTheme.colorScheme.error)
                    Text("Delete this record", color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun Modifier.alignOnOwn(): Modifier = this

@Composable
private fun FindingCard(
    finding: Finding,
    onStatus: (InvestigationStatus) -> Unit
) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    finding.source.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    finding.investigationStatus.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Priority: ${finding.priority.label}",
                    style = MaterialTheme.typography.labelMedium,
                    color = priorityColor(finding),
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "Hardware: ${finding.hardwareStatus.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!finding.supportsCameraFinding) {
                Text(
                    "Context only - this observation cannot raise the investigation priority.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                finding.observation,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            finding.confidence?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Heuristic confidence ${(it * 100).toInt()}% (not detection proof)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            if (finding.explanation.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Why it was flagged: ${finding.explanation}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            finding.limitations?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Limitations: $it",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                StatusChip("Investigating", finding.investigationStatus == InvestigationStatus.INVESTIGATING) { onStatus(InvestigationStatus.INVESTIGATING) }
                StatusChip("Manually confirmed", finding.investigationStatus == InvestigationStatus.CONFIRMED) { onStatus(InvestigationStatus.CONFIRMED) }
                StatusChip("False pos.", finding.investigationStatus == InvestigationStatus.FALSE_POSITIVE) { onStatus(InvestigationStatus.FALSE_POSITIVE) }
                StatusChip("Dismissed", finding.investigationStatus == InvestigationStatus.DISMISSED) { onStatus(InvestigationStatus.DISMISSED) }
            }
        }
    }
}

@Composable
private fun priorityColor(finding: Finding): androidx.compose.ui.graphics.Color =
    when (finding.priority.name) {
        "STRONG" -> MaterialTheme.colorScheme.error
        "MODERATE" -> MaterialTheme.colorScheme.primary
        "WEAK" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.outline
    }

@Composable
private fun StatusChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label, style = MaterialTheme.typography.labelMedium) })
}
