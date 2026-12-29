package com.lensora.app.data.detection

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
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
    val limitations: List<String>
)

/**
 * Classic Bluetooth discovery using the platform BluetoothAdapter. Not every
 * hidden camera is Bluetooth-discoverable; this is best-effort discovery of
 * classic, discoverable peripherals in range.
 */
@Singleton
class BluetoothScanner @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context
) {
    suspend fun scan(timeoutMs: Long): BluetoothScanResult = withContext(Dispatchers.IO) {
        val adapter = runCatching { BluetoothAdapter.getDefaultAdapter() }.getOrNull()
        if (adapter == null) {
            return@withContext BluetoothScanResult(
                devices = emptyList(),
                statusMessage = "Bluetooth hardware is not available on this device.",
                limitations = listOf("No Bluetooth adapter present.")
            )
        }
        if (!adapter.isEnabled) {
            return@withContext BluetoothScanResult(
                devices = emptyList(),
                statusMessage = "Bluetooth is turned off.",
                limitations = listOf("Enable Bluetooth in system settings to scan.")
            )
        }

        val devices = LinkedHashMap<String, DiscoveredBluetoothDevice>()
        val finished = CompletableDeferred<Unit>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                when (action) {
                    BluetoothDevice.ACTION_FOUND -> {
                        @Suppress("DEPRECATION")
                        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        } else {
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                        }
                        if (device != null) {
                            val rssi = runCatching { intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt() }.getOrNull()
                            val info = DiscoveredBluetoothDevice(
                                name = device.name,
                                address = device.address,
                                majorClass = majorClassLabel(device.bluetoothClass),
                                bonded = device.bondState == BluetoothDevice.BOND_BONDED,
                                rssi = rssi
                            )
                            synchronized(devices) { devices[device.address ?: "$rssi"] = info }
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
        runCatching {
            context.registerReceiver(receiver, filter, flags)
        }.onFailure {
            PrivacyLog.w("Bluetooth receiver registration failed")
        }
        val discoveryStarted = adapter.startDiscovery()
        if (!discoveryStarted) {
            runCatching { context.unregisterReceiver(receiver) }
            return@withContext BluetoothScanResult(
                devices = devices.values.toList(),
                statusMessage = "Bluetooth discovery could not start (permission or radio state).",
                limitations = listOf("Verify scan permissions were granted.")
            )
        }
        try {
            withTimeoutOrNull(timeoutMs) { finished.await() }
        } finally {
            runCatching { adapter.cancelDiscovery() }
            runCatching { context.unregisterReceiver(receiver) }
        }
        val result = synchronized(devices) { devices.values.toList() }
        val status = if (result.isEmpty()) {
            "Discovery finished; no classic Bluetooth devices found."
        } else {
            "Discovery finished; ${result.size} Bluetooth device(s) found."
        }
        BluetoothScanResult(
            devices = result,
            statusMessage = status,
            limitations = listOf(
                "Bluetooth discovery only finds devices in classic discoverable mode.",
                "Most hidden cameras are not Bluetooth-discoverable; absence of results is expected."
            )
        )
    }

    private fun majorClassLabel(bluetoothClass: BluetoothClass?): String {
        val m = bluetoothClass?.majorDeviceClass ?: 0
        return when (m) {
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
}
