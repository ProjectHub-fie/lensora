package com.lensora.app.data.detection

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.lensora.app.core.common.PrivacyLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

data class DiscoveredBluetoothDevice(
    val name: String?,
    val address: String?,
    val majorClass: String,
    val bonded: Boolean,
    val rssi: Int?
)

data class BluetoothScanResult(
    val devices: List<DiscoveredBluetoothDevice>,
    val statusMessage: String,
    val limitations: List<String>,
    val adapterAvailable: Boolean = true,
    val adapterEnabled: Boolean = true
)

/**
 * Classic Bluetooth discovery using the platform adapter. Device names and
 * addresses are read defensively (they throw SecurityException without
 * BLUETOOTH_CONNECT on Android 12+), and the result never claims that an empty
 * list means no hidden camera exists.
 */
@Singleton
class BluetoothScanner @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context
) {
    // Discovery permission is checked explicitly via canScan() before every call.
    @SuppressLint("MissingPermission")
    suspend fun scan(timeoutMs: Long): BluetoothScanResult = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(BluetoothManager::class.java)
        val adapter = manager?.adapter
        if (adapter == null) {
            return@withContext BluetoothScanResult(
                devices = emptyList(),
                statusMessage = "Bluetooth hardware is not available on this device.",
                limitations = listOf("No Bluetooth adapter present."),
                adapterAvailable = false,
                adapterEnabled = false
            )
        }
        if (!adapter.isEnabled) {
            return@withContext BluetoothScanResult(
                devices = emptyList(),
                statusMessage = "Bluetooth is turned off.",
                limitations = listOf("Enable Bluetooth in system settings to scan."),
                adapterAvailable = true,
                adapterEnabled = false
            )
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !locationEnabled()) {
            return@withContext BluetoothScanResult(
                devices = emptyList(),
                statusMessage = "Location services are off. Android 11 and older require them for " +
                    "Bluetooth discovery.",
                limitations = listOf("Turn on location services to discover nearby devices."),
                adapterAvailable = true,
                adapterEnabled = true
            )
        }

        val devices = LinkedHashMap<String, DiscoveredBluetoothDevice>()
        bondedDevices(adapter).forEach { device ->
            val key = device.address ?: return@forEach
            devices[key] = device
        }
        val finished = CompletableDeferred<Unit>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                when (intent?.action) {
                    BluetoothDevice.ACTION_FOUND -> {
                        val device = extractDevice(intent) ?: return
                        val info = toDevice(device, intent)
                        synchronized(devices) {
                            devices[device.address ?: "unknown-${devices.size}"] = info
                        }
                    }
                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                        if (!finished.isCompleted) finished.complete(Unit)
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Context.RECEIVER_NOT_EXPORTED
        } else {
            0
        }
        val registered = runCatching {
            context.registerReceiver(receiver, filter, flags)
        }.onFailure { PrivacyLog.w("Bluetooth receiver registration failed") }.isSuccess

        if (!registered) {
            return@withContext BluetoothScanResult(
                devices = synchronized(devices) { devices.values.toList() },
                statusMessage = "Bluetooth discovery could not start (receiver registration failed).",
                limitations = listOf("Verify the Bluetooth scan permissions were granted."),
                adapterAvailable = true,
                adapterEnabled = true
            )
        }
        val started = if (canScan()) {
            runCatching { adapter.startDiscovery() }.getOrDefault(false)
        } else {
            false
        }
        if (!started) {
            runCatching { context.unregisterReceiver(receiver) }
            return@withContext BluetoothScanResult(
                devices = synchronized(devices) { devices.values.toList() },
                statusMessage = "Bluetooth discovery could not start (permission or radio state).",
                limitations = listOf("Verify the Bluetooth scan permissions were granted."),
                adapterAvailable = true,
                adapterEnabled = true
            )
        }
        try {
            withTimeoutOrNull(timeoutMs) { finished.await() }
        } finally {
            if (canScan()) runCatching { adapter.cancelDiscovery() }
            runCatching { context.unregisterReceiver(receiver) }
        }
        val result = synchronized(devices) { devices.values.toList() }
        BluetoothScanResult(
            devices = result,
            statusMessage = if (result.isEmpty()) {
                "Discovery finished; no classic Bluetooth devices were found."
            } else {
                "Discovery finished; ${result.size} Bluetooth device(s) found."
            },
            limitations = listOf(
                "Bluetooth discovery only finds classic, discoverable devices.",
                "Most hidden cameras are not Bluetooth-discoverable; an empty list is expected " +
                    "and is not evidence that none exist."
            ),
            adapterAvailable = true,
            adapterEnabled = true
        )
    }

    @SuppressLint("MissingPermission")
    private fun bondedDevices(adapter: BluetoothAdapter): List<DiscoveredBluetoothDevice> =
        runCatching {
            adapter.bondedDevices?.map { toDevice(it, null) } ?: emptyList()
        }.getOrDefault(emptyList())

    @SuppressLint("MissingPermission")
    private fun toDevice(device: BluetoothDevice, intent: Intent?): DiscoveredBluetoothDevice {
        val name = runCatching { device.name }.getOrNull()
        val address = runCatching { device.address }.getOrNull()
        val major = runCatching { majorClassLabel(device.bluetoothClass) }.getOrDefault("Unknown")
        val bonded = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
        val rssi = intent?.let {
            runCatching {
                it.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt()
            }.getOrNull()?.takeIf { value -> value != Short.MIN_VALUE.toInt() }
        }
        return DiscoveredBluetoothDevice(name, address, major, bonded, rssi)
    }

    private fun extractDevice(intent: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

    /** Android 12+ gates discovery behind BLUETOOTH_SCAN; older versions do not. */
    private fun canScan(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_SCAN) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    private fun locationEnabled(): Boolean = runCatching {
        val manager = context.getSystemService(LocationManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            manager.isLocationEnabled
        } else {
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }.getOrDefault(false)

    private fun majorClassLabel(bluetoothClass: BluetoothClass?): String =
        when (bluetoothClass?.majorDeviceClass ?: 0) {
            BluetoothClass.Device.Major.AUDIO_VIDEO -> "Audio/Video"
            BluetoothClass.Device.Major.COMPUTER -> "Computer"
            BluetoothClass.Device.Major.PHONE -> "Phone"
            BluetoothClass.Device.Major.NETWORKING -> "Networking"
            BluetoothClass.Device.Major.WEARABLE -> "Wearable"
            BluetoothClass.Device.Major.TOY -> "Toy"
            BluetoothClass.Device.Major.HEALTH -> "Health"
            BluetoothClass.Device.Major.IMAGING -> "Imaging"
            BluetoothClass.Device.Major.PERIPHERAL -> "Peripheral"
            else -> "Unknown"
        }
}
