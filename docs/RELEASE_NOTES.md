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

# LENSORA 1.0.3 – Release notes

* **Detection truthfulness:** removed synthetic/fake readings and placeholder camera detections.
  Every displayed measurement now comes from camera frames, real network responses, Android
  sensors, Bluetooth discovery, or on-device LiteRT inference.
* **Optical scan:** real CameraX frame analysis with local contrast, scan-region and border
  rejection, lens-like geometry, temporal persistence, candidate coordinates and reasons.
* **IR scan:** real frame analysis that requires a magenta (blue + red) transient, rejects
  visible red-only remote light, reports IR-cut limitations, and provides a measured
  TV-remote sensitivity test.
* **AI recognition:** verified bundled SSD MobileNet COCO LiteRT model, runtime tensor-shape
  validation, real bounding boxes/confidence/inference time, and explicit unavailable/error states.
* **Network, magnetic and Bluetooth:** real local-network discovery, magnetometer samples and
  Bluetooth discovery; unknown devices and anomalies are not called cameras.
* **Camera interface:** shared CameraX preview with live preview, front/rear switching,
  flash control with support checks, and an animated teal scanning frame on both camera scanners.
* **Permissions:** explicit, lifecycle-safe CAMERA requests with first-denial/permanent-denial
  handling, Settings return refresh, and CameraX initialized only after a confirmed grant.
* **In-app updates:** real install-permission synchronization on ON_RESUME, APK package/signature/
  version verification, FileProvider installer launch, and installer result handling.
* **Evidence fusion:** correlated camera modules count once; LOW / MODERATE / HIGH / UNVERIFIED
  are investigation priorities, not proof of a hidden camera.

**Verified in this build**
* `testDebugUnitTest`: 47 tests, 0 failures.
* `lintRelease`: 0 errors.
* `assembleRelease`: signed APK built.
* No physical Android device was available; live camera, sensor, Bluetooth, installer and
  permission-dialog behavior still require hardware validation.

**Signing identity change**
* This build uses a new LENSORA release certificate (SHA-256
  `24877ca0dc1b13d4280c616c0e725a3d1bcc2f22cc39b7d76a23679f1b1f9a37`). The identity
  change is deliberate and authorized for 1.0.3.
* It cannot install over v1.0.0–v1.0.2 in place. Existing users must uninstall the old app
  before installing this APK. The in-app updater will reject the download because Android
  requires a matching certificate. Future releases use this new identity.
