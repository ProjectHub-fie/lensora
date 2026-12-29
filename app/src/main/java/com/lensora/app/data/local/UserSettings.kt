package com.lensora.app.data.local

enum class ThemeMode(val label: String) { SYSTEM("System"), DARK("Dark"), LIGHT("Light") }

enum class Sensitivity(val label: String, val level: Int) {
    LOW("Low", 1), MEDIUM("Medium", 2), HIGH("High", 3)
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val opticalSensitivity: Sensitivity = Sensitivity.MEDIUM,
    val aiInferenceEveryNFrames: Int = 3,
    val aiThreads: Int = 2,
    val cameraResolution: String = "640x480",
    val magneticThresholdU: Float = 25f,
    val networkScanTimeoutMs: Long = 2500L,
    val bluetoothScanTimeoutMs: Long = 12000L,
    val rfSerialPort: String = "",
    val onboarded: Boolean = false
)
