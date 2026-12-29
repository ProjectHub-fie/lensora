package com.lensora.app.core.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

object LensoraPermissions {
    const val CAMERA = Manifest.permission.CAMERA

    /** Bluetooth scan permission usable on API 31+ (never for location). */
    val BLUETOOTH_SCAN = Manifest.permission.BLUETOOTH_SCAN
    val BLUETOOTH_CONNECT = Manifest.permission.BLUETOOTH_CONNECT
    val ACCESS_FINE_LOCATION = Manifest.permission.ACCESS_FINE_LOCATION

    fun bluetoothPermissionsForScan(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN, ACCESS_FINE_LOCATION)
        }

    fun allGranted(context: Context, permissions: Array<String>): Boolean =
        permissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

    /** True when the permission is not granted and the system should not show again. */
    fun permanentlyDenied(context: Context, permission: String): Boolean {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val activity = context as? android.app.Activity
            if (activity != null && !activity.shouldShowRequestPermissionRationale(permission)) {
                return ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
            }
        }
        return false
    }
}

/**
 * Compose-friendly multi-permission request state.
 */
@Composable
fun rememberPermissionRequest(
    vararg permissions: String
): PermissionRequest {
    val context = androidx.compose.ui.platform.LocalContext.current
    var result by remember(permissions.joinToString()) {
        mutableStateOf<Map<String, Boolean>>(
            permissions.associateWith {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        )
    }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        result = granted
    }
    val perms: Array<String> = arrayOf(*permissions)
    return PermissionRequest(
        grantedMap = result,
        request = { launcher.launch(perms) },
        refresh = {
            result = permissions.associateWith {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        }
    )
}

data class PermissionRequest(
    val grantedMap: Map<String, Boolean>,
    val request: () -> Unit,
    val refresh: () -> Unit
) {
    val allGranted: Boolean get() = grantedMap.values.all { it }
}
