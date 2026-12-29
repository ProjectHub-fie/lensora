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

# LENSORA 1.0.1 – Release notes

* **Fixed launch crash** on fresh installs: `MainActivity` is now `@AndroidEntryPoint` so
  Hilt can build the screen ViewModels (previously the app closed immediately after opening).
* **New – in-app updates** (Settings → Software updates): on-demand check against the LENSORA
  GitHub release feed, version comparison, and direct download + install through the system
  `PackageInstaller` (no background network; "allow unknown apps" flow supported; API 24/25 guarded).
* Same signing key throughout, so updates can overwrite the previous build.

**Verified in this build**
* `assembleDebug` / `assembleRelease` / `testDebugUnitTest` all pass (23 tests, 0 failures).
* `app-release.apk`: com.lensora.app v1.0.1 (versionCode 2), minSdk 24 / target 35, R8-minified,
  signed with the LENSORA certificate.
* GitHub releases v1.0.0 (now fixed) and v1.0.1 both host the signed APK.
* Not verified here (needs physical device): live camera frames, package-installer dialog UX.
