package com.lensora.app.feature.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lensora.app.BuildConfig
import com.lensora.app.data.ai.LiteRtObjectDetector
import com.lensora.app.data.local.Sensitivity
import com.lensora.app.data.local.ThemeMode
import com.lensora.app.feature.components.InfoBanner
import com.lensora.app.feature.components.LensoraButton
import com.lensora.app.feature.components.ScanTopBar
import com.lensora.app.feature.components.SectionHeader
import com.lensora.app.feature.components.SecondaryButton

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel(),
    onBack: () -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    val update by viewModel.update.collectAsState()
    val context = LocalContext.current
    var showLicense by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showClear by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Returning from "Install unknown apps" must clear "Need permission".
                viewModel.refreshInstallPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScanTopBar("Settings", onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            SectionHeader("Appearance")
            LabeledSegmentedRow(
                label = "Theme",
                options = listOf(ThemeMode.SYSTEM.label, ThemeMode.DARK.label, ThemeMode.LIGHT.label),
                index = ThemeMode.entries.indexOf(settings.themeMode).coerceAtLeast(0)
            ) { i ->
                viewModel.setTheme(ThemeMode.entries[i])
            }

            SectionHeader("Detection")
            LabeledSegmentedRow(
                label = "Optical sensitivity",
                options = Sensitivity.entries.map { it.label },
                index = Sensitivity.entries.indexOf(settings.opticalSensitivity).coerceAtLeast(0)
            ) { i -> viewModel.setSensitivity(Sensitivity.entries[i]) }
            Spacer(Modifier.height(8.dp))
            LabeledSlider(
                label = "AI inference: every ${settings.aiInferenceEveryNFrames}. frame",
                value = settings.aiInferenceEveryNFrames.toFloat(),
                range = 1f..10f,
                steps = 8,
                onValue = { viewModel.setAiFrequency(it.toInt()) }
            )
            LabeledSlider(
                label = "AI threads: ${settings.aiThreads}",
                value = settings.aiThreads.toFloat(),
                range = 1f..4f,
                steps = 2,
                onValue = { viewModel.setAiThreads(it.toInt()) }
            )
            LabeledSegmentedRow(
                label = "Camera resolution",
                options = listOf("640×480", "1280×720"),
                index = if (settings.cameraResolution == "1280x720") 1 else 0
            ) { i -> viewModel.setCameraResolution(if (i == 0) "640x480" else "1280x720") }
            Spacer(Modifier.height(8.dp))
            LabeledSlider(
                label = "Magnetic threshold: ${settings.magneticThresholdU.toInt()} µT",
                value = settings.magneticThresholdU,
                range = 5f..100f,
                steps = 18,
                onValue = { viewModel.setMagneticThreshold(it) }
            )
            LabeledSlider(
                label = "Network host timeout: ${settings.networkScanTimeoutMs / 1000}s",
                value = settings.networkScanTimeoutMs / 1000f,
                range = 1f..5f,
                steps = 7,
                onValue = { viewModel.setNetworkTimeout((it * 1000).toLong()) }
            )
            LabeledSlider(
                label = "Bluetooth timeout: ${settings.bluetoothScanTimeoutMs / 1000}s",
                value = settings.bluetoothScanTimeoutMs / 1000f,
                range = 5f..30f,
                steps = 24,
                onValue = { viewModel.setBluetoothTimeout((it * 1000).toLong()) }
            )

            SectionHeader("Permissions")
            SecondaryButton("Manage app permissions") {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    )
                )
            }

            SectionHeader("Software updates")
            Text(
                "Installed version: ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            SecondaryButton(if (update.checking) "Checking…" else "Check for updates", enabled = !update.checking) {
                viewModel.checkForUpdates()
            }
            if (update.message != null) {
                Spacer(Modifier.height(8.dp))
                InfoBanner(update.message!!)
            }
            if (update.error != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    update.error!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (update.downloading) {
                Spacer(Modifier.height(8.dp))
                Text("Downloading…", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            if (update.updateAvailable) {
                Spacer(Modifier.height(8.dp))
                LensoraButton("Download & install ${update.latestVersion}", enabled = !update.downloading && !update.checking) {
                    viewModel.downloadAndInstall()
                }
            }
            if (update.needInstallPermission) {
                Spacer(Modifier.height(8.dp))
                InfoBanner("Need permission: allow LENSORA to install apps.", Icons.Rounded.Lock)
                Spacer(Modifier.height(8.dp))
                SecondaryButton("Allow installing apps") { viewModel.openUnknownSourcesSettings() }
                Spacer(Modifier.height(6.dp))
                SecondaryButton("Re-check permission") { viewModel.refreshInstallPermission() }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Android will return to this screen automatically. The permission state is " +
                        "re-checked with PackageManager.canRequestPackageInstalls() on every resume, " +
                        "so the warning disappears as soon as the setting is on.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (update.downloadSha256 != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Verified package: ${update.verifiedPackage}  •  SHA-256 ${update.downloadSha256}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Updates are fetched from the LENSORA release feed only when you tap 'Check for updates'.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))

            SectionHeader("Data & privacy")
            InfoBanner(
                "All scans, findings and reports are stored only on this device. " +
                    "No analytics, no tracking, no uploads. You can delete everything below."
            )
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Delete all history") { showClear = true }

            SectionHeader("Licensing & about")
            SecondaryButton("Open-source licenses & AI model") { showLicense = true }
            Spacer(Modifier.height(10.dp))
            SecondaryButton("About LENSORA") { showAbout = true }
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "LENSORA ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "Offline-first • No account required",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showClear) {
        AlertDialog(
            onDismissRequest = { showClear = false },
            title = { Text("Delete all history?") },
            text = { Text("All locally stored scan records will be permanently removed.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearHistory { showClear = false }
                }) { Text("Delete all") }
            },
            dismissButton = {
                TextButton(onClick = { showClear = false }) { Text("Cancel") }
            }
        )
    }
    if (showLicense) {
        AlertDialog(
            onDismissRequest = { showLicense = false },
            title = { Text("Licenses") },
            text = {
                Text(
                    "Open-source libraries used by LENSORA are licensed under the Apache License 2.0: " +
                        "AndroidX (Jetpack Compose, Room, CameraX, Lifecycle, Navigation), Dagger Hilt, " +
                        "Kotlin Coroutines, DataStore.\n\n" +
                        "AI model: $LITE_RT_MODEL_DESC\n${LiteRtObjectDetector.MODEL_LICENSE}"
                )
            },
            confirmButton = { TextButton(onClick = { showLicense = false }) { Text("Close") } }
        )
    }
    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("About LENSORA") },
            text = {
                Text(
                    "LENSORA is an evidence-based, offline-first hidden-camera investigation aid.\n\n" +
                        "It does not guarantee detection. All results are investigation priorities " +
                        "that require manual inspection. No fake findings are ever generated."
                )
            },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("Close") } }
        )
    }
}

private const val LITE_RT_MODEL_DESC = "SSD MobileNet v1 COCO (quantized) from the official TensorFlow Lite object-detection examples"

@Composable
private fun LabeledSegmentedRow(label: String, options: List<String>, index: Int, onSelect: (Int) -> Unit) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(
                selected = i == index,
                onClick = { onSelect(i) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size)
            ) {
                Text(option, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onValue: (Float) -> Unit) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Slider(value = value, onValueChange = onValue, valueRange = range, steps = steps)
    Spacer(Modifier.height(8.dp))
}
