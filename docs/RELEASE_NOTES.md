# LENSORA 1.0.0 – Release notes

* First public build. Native Android, Kotlin, Jetpack Compose, Material 3.
* Offline-first: no backend, no account, local Room + DataStore, bundled model.
* Optical / infrared / AI camera analysis with real on-device processing.
* Magnetometer, Wi-Fi and Bluetooth detectors; RF shown as "external hardware required".
* Evidence fusion produces LOW / MODERATE / HIGH / UNVERIFIED priorities with explanations.
* Local scan history with search, filter, sort, delete; PDF report export & share.
* Dark / light / system themes; sensitivity and inference configuration.
* 23 JVM unit tests passing; debug + signed release APK produced.

## Permissions
Camera, Bluetooth (scan/connect), local network info. No microphone / contacts / SMS / location-on-33+.

## Verified in this build
* Gradle `assembleDebug` / `assembleRelease` complete successfully.
* Debug and signed release APKs generated.
* Unit tests pass (0 failures).

## Not verified here (needs a physical device)
Live camera frames, magnetometer stream, a routable Wi-Fi/Bluetooth environment, PDF rendering,
and release APK installation/functionality on hardware.
