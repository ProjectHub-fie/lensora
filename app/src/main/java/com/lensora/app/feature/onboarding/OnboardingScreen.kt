package com.lensora.app.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.lensora.app.feature.components.InfoBanner
import com.lensora.app.feature.components.LensoraButton
import com.lensora.app.feature.components.SecondaryButton
import kotlinx.coroutines.launch

private data class OnboardingPage(
    val title: String,
    val body: String,
    val highlight: String?
)

private val pages = listOf(
    OnboardingPage(
        "Welcome to LENSORA",
        "A professional, fully offline hidden-camera investigation tool.\n\n" +
            "LENSORA uses the real hardware on your phone - camera, magnetometer, " +
            "Bluetooth and Wi-Fi - to produce evidence-based investigation hints.",
        "See what shouldn't be seen."
    ),
    OnboardingPage(
        "What LENSORA does",
        "• Optical reflection analysis (CameraX)\n" +
            "• Infrared source analysis\n" +
            "• On-device AI object detection (LiteRT)\n" +
            "• Magnetic-field analysis\n" +
            "• Local Wi-Fi device discovery\n" +
            "• Bluetooth discovery\n" +
            "• RF hardware integration point",
        "Every result is an investigation priority - not proof."
    ),
    OnboardingPage(
        "Privacy & permissions",
        "LENSORA is offline-first. All scans, findings and reports stay on your device.\n\n" +
            "Permissions are requested only when a feature needs them:\n" +
            "• Camera - optical, IR and AI detection\n" +
            "• Bluetooth - discovery\n" +
            "• Wi-Fi - local network scans\n\n" +
            "No account, no internet, no analytics, no microphone.",
        "You stay in control of your data."
    )
)

@Composable
fun OnboardingScreen(
    viewModel: OnboardingViewModel = hiltViewModel(),
    onDone: () -> Unit
) {
    val pagerState = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp)) {
        Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "LENSORA",
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    pages[pagerState.currentPage].highlight.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) { index ->
            val page = pages[index]
            Column(
                Modifier.padding(top = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    page.title,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    page.body,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            pages.indices.forEach { i ->
                Box(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .size(if (i == pagerState.currentPage) 10.dp else 8.dp)
                        .background(
                            if (i == pagerState.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                            CircleShape
                        )
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (pagerState.currentPage < pages.size - 1) {
            LensoraButton("Next") {
                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Skip") {
                viewModel.complete()
                onDone()
            }
        } else {
            LensoraButton("Get started") {
                viewModel.complete()
                onDone()
            }
        }
    }
}
