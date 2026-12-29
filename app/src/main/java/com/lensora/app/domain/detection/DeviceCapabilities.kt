package com.lensora.app.domain.detection

data class DeviceCapabilities(
    val hasCamera: Boolean = false,
    val hasFlash: Boolean = false,
    val hasMagnetometer: Boolean = false,
    val hasBluetooth: Boolean = false,
    val hasWifi: Boolean = false,
    val hasNetwork: Boolean = false,
    val irSensitivity: IrSensitivity = IrSensitivity.UNKNOWN,
    val inferenceBackend: AiBackend = AiBackend.LITERT_CPU
)

enum class IrSensitivity(val label: String) {
    UNKNOWN("Untested"),
    TESTED_SENSITIVE("IR-sensitive (front camera typically)"),
    TESTED_BLOCKED("IR-filtered (rear camera)"),
    CANT_TEST("Cannot test on this device")
}

enum class AiBackend(val label: String) {
    LITERT_CPU("LiteRT (CPU)"),
    UNAVAILABLE("Not available")
}
