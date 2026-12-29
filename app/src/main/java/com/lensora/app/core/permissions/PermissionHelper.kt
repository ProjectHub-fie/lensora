package com.lensora.app.core.permissions

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

object LensoraPermissions {
    const val CAMERA = Manifest.permission.CAMERA

    val BLUETOOTH_SCAN = Manifest.permission.BLUETOOTH_SCAN
    val BLUETOOTH_CONNECT = Manifest.permission.BLUETOOTH_CONNECT
    val ACCESS_FINE_LOCATION = Manifest.permission.ACCESS_FINE_LOCATION

    fun bluetoothPermissionsForScan(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN, ACCESS_FINE_LOCATION)
        }

    /** Real, on-demand permission check - never a cached Compose value. */
    fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun allGranted(context: Context, permissions: Array<String>): Boolean =
        permissions.all { isGranted(context, it) }

    fun hasCameraHardware(context: Context): Boolean {
        val pm = context.packageManager
        return pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ||
            pm.hasSystemFeature(PackageManager.FEATURE_CAMERA)
    }

    /**
     * APK installation permission (Android 8+). This is completely separate from
     * the CAMERA runtime permission and must never be checked with it.
     */
    @Suppress("DEPRECATION")
    fun canRequestPackageInstalls(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun openAppSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Opens "Install unknown apps" for this package (Android 8+). */
    fun openInstallUnknownAppsSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.fromParts("package", context.packageName, null)
            )
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            )
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { openAppSettings(context) }
    }

    fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }
}

/**
 * Lifecycle-aware CAMERA permission state shared by every scanner.
 *
 * - Uses ContextCompat.checkSelfPermission for the truth.
 * - Requests through ActivityResultContracts.RequestPermission, only while the
 *   screen is RESUMED (launching from a cold LaunchedEffect before onResume is
 *   why the system dialog never appeared in the previous build).
 * - Re-checks on every ON_RESUME so returning from Android Settings refreshes
 *   the UI immediately.
 * - Tracks denials itself instead of relying only on
 *   shouldShowRequestPermissionRationale: after a denial the Open Settings
 *   action is always offered.
 */
data class CameraPermissionState(
    val granted: Boolean,
    val hardwareAvailable: Boolean,
    val deniedOnce: Boolean,
    val showRationale: Boolean,
    val permanentlyDenied: Boolean,
    val request: () -> Unit,
    val refresh: () -> Unit,
    val openSettings: () -> Unit
)

@Composable
fun rememberCameraPermissionState(autoRequest: Boolean = true): CameraPermissionState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { LensoraPermissions.findActivity(context) }

    var granted by remember { mutableStateOf(LensoraPermissions.isGranted(context, LensoraPermissions.CAMERA)) }
    var deniedOnce by rememberSaveable { mutableStateOf(false) }
    var showRationale by remember { mutableStateOf(false) }
    var requested by rememberSaveable { mutableStateOf(false) }

    fun refresh() {
        granted = LensoraPermissions.isGranted(context, LensoraPermissions.CAMERA)
        showRationale = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            LensoraPermissions.CAMERA
        )
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { result ->
        granted = result
        if (!result) deniedOnce = true
        showRationale = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            LensoraPermissions.CAMERA
        )
    }

    val currentLauncher by rememberUpdatedState(launcher)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Ask once per screen entry, but only after the Activity is really RESUMED.
    LaunchedEffect(autoRequest, granted) {
        if (!autoRequest || granted || requested) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!LensoraPermissions.isGranted(context, LensoraPermissions.CAMERA) && !requested) {
                requested = true
                currentLauncher.launch(LensoraPermissions.CAMERA)
            }
        }
    }

    val permanentlyDenied = deniedOnce && !granted && !showRationale
    return CameraPermissionState(
        granted = granted,
        hardwareAvailable = LensoraPermissions.hasCameraHardware(context),
        deniedOnce = deniedOnce,
        showRationale = showRationale,
        permanentlyDenied = permanentlyDenied,
        request = {
            requested = true
            currentLauncher.launch(LensoraPermissions.CAMERA)
        },
        refresh = { refresh() },
        openSettings = { LensoraPermissions.openAppSettings(context) }
    )
}

/**
 * Compose-friendly multi-permission request state (Bluetooth). Refreshes on
 * ON_RESUME so returning from Settings updates the button immediately.
 */
@Composable
fun rememberPermissionRequest(vararg permissions: String): PermissionRequest {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val key = permissions.joinToString()
    var result by remember(key) {
        mutableStateOf(permissions.associateWith { LensoraPermissions.isGranted(context, it) })
    }
    fun refresh() {
        result = permissions.associateWith { LensoraPermissions.isGranted(context, it) }
    }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted -> result = granted }

    DisposableEffect(lifecycleOwner, key) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                result = permissions.associateWith { LensoraPermissions.isGranted(context, it) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val list = arrayOf(*permissions)
    return PermissionRequest(
        grantedMap = result,
        request = { launcher.launch(list) },
        refresh = { refresh() },
        openSettings = { LensoraPermissions.openAppSettings(context) }
    )
}

data class PermissionRequest(
    val grantedMap: Map<String, Boolean>,
    val request: () -> Unit,
    val refresh: () -> Unit,
    val openSettings: () -> Unit
) {
    val allGranted: Boolean get() = grantedMap.isNotEmpty() && grantedMap.values.all { it }
}
