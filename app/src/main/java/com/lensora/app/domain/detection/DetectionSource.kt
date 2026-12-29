package com.lensora.app.domain.detection

enum class DetectionSource(val label: String, val kind: SourceKind, val iconName: String) {
    OPTICAL("Optical lens scan", SourceKind.CAMERA, "camera_alt"),
    INFRARED("Infrared analysis", SourceKind.CAMERA, "wb_incandescent"),
    AI("AI object detection", SourceKind.CAMERA, "smart_toy"),
    MAGNETIC("Magnetic field", SourceKind.SENSOR, "explore"),
    NETWORK("Wi-Fi network", SourceKind.NETWORK, "wifi"),
    BLUETOOTH("Bluetooth", SourceKind.RADIO, "bluetooth"),
    RF("RF hardware", SourceKind.RADIO, "sensors"),
    FUSION("Fusion engine", SourceKind.SYSTEM, "hub");

    enum class SourceKind { CAMERA, SENSOR, NETWORK, RADIO, SYSTEM }
}
