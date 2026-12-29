package com.lensora.app.data.detection

import javax.inject.Inject
import javax.inject.Singleton

data class RfStatus(
    val available: Boolean,
    val connected: Boolean,
    val message: String,
    val bands: List<String> = emptyList(),
    val signalStrength: Float? = null
)

/**
 * External RF hardware integration point.
 *
 * A standard Android phone cannot perform wideband RF spectrum analysis without
 * additional hardware. Until a compatible USB/serial RF device is attached this
 * module always reports itself as unavailable - honestly.
 */
@Singleton
class RfProbe @Inject constructor() {

    fun check(): RfStatus = RfStatus(
        available = false,
        connected = false,
        message = "External RF hardware required.",
        bands = emptyList(),
        signalStrength = null
    )

    /**
     * Future extension point: attach an external RF device (e.g. USB RTL-SDR)
     * and implement bandwidth/sampling here. Nothing is simulated.
     */
    fun attach(serialPort: String): RfStatus = check()
}
