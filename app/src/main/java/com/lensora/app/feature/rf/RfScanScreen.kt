package com.lensora.app.feature.rf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lensora.app.feature.components.InfoBanner
import com.lensora.app.feature.components.ScanTopBar

@Composable
fun RfScanScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScanTopBar("RF spectrum", onBack)
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            InfoBanner("External RF hardware required.")
            Spacer(Modifier.height(16.dp))
            Text(
                "A standard Android phone cannot perform wideband RF spectrum analysis without additional hardware. " +
                    "This module is an integration point for an external RF device (e.g. a USB RTL-SDR receiver). " +
                    "No signal analysis is simulated.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "When compatible hardware is attached, this screen will show: hardware connection status, supported " +
                    "frequency bands, live signal strength and RF evidence reporting.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "Status: UNSUPPORTED - no compatible RF hardware detected.",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}
