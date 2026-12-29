package com.lensora.app.feature.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lensora.app.core.designsystem.LensoraTheme
import com.lensora.app.data.local.SettingsRepository
import com.lensora.app.data.local.ThemeMode
import com.lensora.app.data.local.UserSettings
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.feature.ai.AiScanScreen
import com.lensora.app.feature.bluetooth.BluetoothScanScreen
import com.lensora.app.feature.dashboard.DashboardScreen
import com.lensora.app.feature.fullscan.FullScanScreen
import com.lensora.app.feature.history.HistoryScreen
import com.lensora.app.feature.infrared.InfraredScanScreen
import com.lensora.app.feature.magnetic.MagneticScanScreen
import com.lensora.app.feature.network.NetworkScanScreen
import com.lensora.app.feature.onboarding.OnboardingScreen
import com.lensora.app.feature.optical.OpticalScanScreen
import com.lensora.app.feature.results.ResultsScreen
import com.lensora.app.feature.rf.RfScanScreen
import com.lensora.app.feature.settings.SettingsScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

object Routes {
    const val ONBOARDING = "onboarding"
    const val DASHBOARD = "dashboard"
    const val OPTICAL = "optical"
    const val INFRARED = "infrared"
    const val AI = "ai"
    const val MAGNETIC = "magnetic"
    const val NETWORK = "network"
    const val BLUETOOTH = "bluetooth"
    const val RF = "rf"
    const val FULL_SCAN = "fullscan"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val RESULTS = "results/{sessionId}"
    fun results(sessionId: String) = "results/$sessionId"
}

@HiltViewModel
class AppRootViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository
) : ViewModel() {
    val settings: StateFlow<UserSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
}

@Composable
fun LensoraApp(viewModel: AppRootViewModel = hiltViewModel()) {
    var settings by remember { mutableStateOf<UserSettings?>(null) }
    LaunchedEffect(Unit) {
        viewModel.settings.collect { settings = it }
    }
    val current = settings ?: return
    val darkTheme = when (current.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    LensoraTheme(darkTheme = darkTheme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val navController = rememberNavController()
            LensoraNavHost(navController, start = if (current.onboarded) Routes.DASHBOARD else Routes.ONBOARDING)
        }
    }
}

@Composable
fun LensoraNavHost(navController: NavHostController, start: String) {
    NavHost(navController = navController, startDestination = start) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(onDone = {
                navController.navigate(Routes.DASHBOARD) {
                    popUpTo(Routes.ONBOARDING) { inclusive = true }
                }
            })
        }
        composable(Routes.DASHBOARD) {
            DashboardScreen(
                onFullScan = { navController.navigate(Routes.FULL_SCAN) },
                onDetector = { source ->
                    val route = when (source) {
                        DetectionSource.OPTICAL -> Routes.OPTICAL
                        DetectionSource.INFRARED -> Routes.INFRARED
                        DetectionSource.AI -> Routes.AI
                        DetectionSource.MAGNETIC -> Routes.MAGNETIC
                        DetectionSource.NETWORK -> Routes.NETWORK
                        DetectionSource.BLUETOOTH -> Routes.BLUETOOTH
                        DetectionSource.RF -> Routes.RF
                        DetectionSource.FUSION -> Routes.FULL_SCAN
                    }
                    navController.navigate(route)
                },
                onHistory = { navController.navigate(Routes.HISTORY) },
                onSettings = { navController.navigate(Routes.SETTINGS) }
            )
        }
        composable(Routes.OPTICAL) {
            OpticalScanScreen(
                onBack = { navController.popBackStack() },
                onFinished = { id -> goResults(navController, id, Routes.OPTICAL) }
            )
        }
        composable(Routes.INFRARED) {
            InfraredScanScreen(
                onBack = { navController.popBackStack() },
                onFinished = { id -> goResults(navController, id, Routes.INFRARED) }
            )
        }
        composable(Routes.AI) {
            AiScanScreen(
                onBack = { navController.popBackStack() },
                onFinished = { id -> goResults(navController, id, Routes.AI) }
            )
        }
        composable(Routes.MAGNETIC) {
            MagneticScanScreen(
                onBack = { navController.popBackStack() },
                onFinished = { id -> goResults(navController, id, Routes.MAGNETIC) }
            )
        }
        composable(Routes.NETWORK) {
            NetworkScanScreen(
                onBack = { navController.popBackStack() },
                onFinished = { id -> goResults(navController, id, Routes.NETWORK) }
            )
        }
        composable(Routes.BLUETOOTH) {
            BluetoothScanScreen(
                onBack = { navController.popBackStack() },
                onFinished = { id -> goResults(navController, id, Routes.BLUETOOTH) }
            )
        }
        composable(Routes.RF) {
            RfScanScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.FULL_SCAN) {
            FullScanScreen(
                onBack = { navController.popBackStack() },
                onFinished = { id -> goResults(navController, id, Routes.FULL_SCAN) }
            )
        }
        composable(
            route = Routes.RESULTS,
            arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
        ) { entry ->
            val sessionId = entry.arguments?.getString("sessionId").orEmpty()
            ResultsScreen(
                sessionId = sessionId,
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.HISTORY) {
            HistoryScreen(
                onBack = { navController.popBackStack() },
                onOpen = { id -> navController.navigate(Routes.results(id)) }
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}

private fun goResults(navController: NavHostController, sessionId: String, from: String) {
    navController.navigate(Routes.results(sessionId)) {
        popUpTo(from) { inclusive = true }
    }
}
