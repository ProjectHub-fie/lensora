package com.lensora.app.data.detection

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

data class MagneticSample(
    val x: Float,
    val y: Float,
    val z: Float,
    val magnitude: Float,
    val timestampMs: Long
)

/** Real identification of the magnetometer that produced the readings. */
data class MagneticSensorInfo(
    val name: String,
    val vendor: String,
    val maxRange: Float,
    val resolution: Float,
    val powerMilliAmp: Float
)

@Singleton
class MagnetometerSampler @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context
) {
    private val sensorManager: SensorManager by lazy {
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    }

    private val _samples = MutableSharedFlow<MagneticSample>(extraBufferCapacity = 256, replay = 1)
    val samples: SharedFlow<MagneticSample> = _samples

    private var listener: SensorEventListener? = null

    fun isAvailable(): Boolean = sensor() != null

    fun sensorInfo(): MagneticSensorInfo {
        val sensor = sensor()
        return MagneticSensorInfo(
            name = sensor?.name ?: "Unavailable",
            vendor = sensor?.vendor ?: "Unavailable",
            maxRange = sensor?.maximumRange ?: 0f,
            resolution = sensor?.resolution ?: 0f,
            powerMilliAmp = sensor?.power ?: 0f
        )
    }

    fun start(samplingPeriodUs: Int = SensorManager.SENSOR_DELAY_GAME) {
        if (listener != null) return
        val sensor = sensor() ?: return
        val newListener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type != Sensor.TYPE_MAGNETIC_FIELD) return
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val magnitude = sqrt(x * x + y * y + z * z)
                _samples.tryEmit(MagneticSample(x, y, z, magnitude, System.currentTimeMillis()))
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        listener = newListener
        sensorManager.registerListener(newListener, sensor, samplingPeriodUs)
    }

    fun stop() {
        listener?.let { sensorManager.unregisterListener(it) }
        listener = null
    }

    private fun sensor(): Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
}
