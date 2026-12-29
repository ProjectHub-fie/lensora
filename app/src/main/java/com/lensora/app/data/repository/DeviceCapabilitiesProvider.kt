package com.lensora.app.data.repository

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.SensorManager
import android.hardware.Sensor
import com.lensora.app.data.ai.LiteRtObjectDetector
import com.lensora.app.domain.detection.AiBackend
import com.lensora.app.domain.detection.DeviceCapabilities
import com.lensora.app.domain.detection.IrSensitivity
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DeviceCapabilitiesProvider @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context
) {
    private val memo by lazy { compute() }

    fun get(): DeviceCapabilities = memo

    private fun compute(): DeviceCapabilities {
        val pm = context.packageManager
        val camera = pm.hasSystemFeature(PackageManager.FEATURE_CAMERA) ||
                pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        val flash = pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val magnetometer = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null
        val bluetooth = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)
        val wifi = pm.hasSystemFeature(PackageManager.FEATURE_WIFI)
        val ai = if (camera) AiBackend.LITERT_CPU else AiBackend.UNAVAILABLE
        return DeviceCapabilities(
            hasCamera = camera,
            hasFlash = flash,
            hasMagnetometer = magnetometer,
            hasBluetooth = bluetooth,
            hasWifi = wifi,
            hasNetwork = true,
            irSensitivity = IrSensitivity.UNKNOWN,
            inferenceBackend = ai
        )
    }
}
