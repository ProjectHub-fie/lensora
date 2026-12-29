package com.lensora.app.domain.detection

enum class EvidenceType(val description: String) {
    OPTICAL_REFLECTION("Bright circular reflection candidate"),
    IR_EMISSION("Possible infrared emission source"),
    OBJECT_DETECTED("On-device object detection"),
    MAGNETIC_ANOMALY("Magnetic field deviation"),
    NETWORK_DEVICE("Local network device present"),
    IP_CAMERA_INDICATOR("Possible IP-camera indicator on a network device"),
    BLUETOOTH_DEVICE("Nearby Bluetooth device"),
    RF_SIGNAL("External RF signal reading"),
    NO_FINDING("No indicator detected"),
    HARDWARE_LIMITATION("Hardware limitation documented")
}
