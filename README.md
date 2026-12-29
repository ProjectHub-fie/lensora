# LENSORA

**See what shouldn't be seen.**

LENSORA is a professional, **offline-first** hidden-camera investigation application for Android.
It combines independent, real hardware detectors — CameraX optical reflection analysis, infrared
analysis, on-device LiteRT AI object detection, magnetometer analysis, local Wi-Fi discovery and
Bluetooth discovery — with an evidence-based fusion engine that produces explainable
investigation priorities.

All scanning, storage and PDF report generation happen **on-device**. There is no backend,
no account, no mandatory internet, no analytics and no fake detection results.

---

## What it does (and what it does not)

| Detector | Real implementation |
|---|---|
| Optical lens scan | Real-time CameraX analysis: adaptive (Otsu) threshold → connected components → radial-compactness circularity → temporal stability |
| Infrared analysis | Colour-signature scoring for bright blue/red (IR-leak) spots + compatibility notes about IR-cut filters |
| AI object detection | `InterpreterApi` (LiteRT 2.5.0) running the bundled SSD MobileNet COCO model with real bounding boxes & confidence |
| Magnetic field | Live magnetometer X/Y/Z + magnitude, baseline calibration, deviation survey |
| Wi-Fi network | Local-subnet TCP probes of common camera ports, HTTP banner/title keyword hints, documented MAC limitations |
| Bluetooth | Classic discovery of nearby discoverable devices (API-gated permissions, no location on API 31+) |
| RF spectrum | **External hardware required** — shown honestly when none is attached |

**Important disclaimers (enforced in the product):**
* Every result is an *investigation priority*, never proof that a hidden camera exists.
* Correlated detectors (optical / infrared / AI all share the phone camera) are counted as **one**
  independent evidence category — their scores are never added.
* No simulated detections, no fake scanning animation presented as detection.

## Result classifications
* **LOW** – no significant camera indicators found.
* **MODERATE** – one or more indicators require manual inspection.
* **HIGH** – multiple independent indicators warrant investigation.
* **UNVERIFIED** – insufficient evidence for a useful classification.

## Repository structure

```
app/src/main/java/com/lensora/app/
├── core/            common, designsystem (theme), database (Room), permissions
├── data/            local (DataStore settings), repository, ai (LiteRT), camera, detection, reports (PDF)
├── di/              Hilt modules
├── domain/          detection models, scoring, usecases (fusion, full-scan coordinator)
├── feature/         onboarding, dashboard, fullscan, optical, infrared, ai,
│                    magnetic, network, bluetooth, rf, results, history, settings
├── model/           camera_detector (pure, unit-tested CV algorithms)
└── MainActivity.kt
```

## Build

Requirements: JDK 17–23, Android SDK (compileSdk 35), Gradle 8.11.1 (wrapper included).

The supported build entry point is the staged workflow:

```bash
python3 scripts/release_workflow.py debug      # quick debug APK, never published
python3 scripts/release_workflow.py release    # validated signed release APK
python3 scripts/release_workflow.py publish    # validated APK + GitHub release
```

`make debug`, `make release`, and `make publish` are shortcuts. See
[`docs/BUILD_WORKFLOW.md`](docs/BUILD_WORKFLOW.md) for the stage contract.

Manual Gradle commands remain available:

```bash
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease        # app/build/outputs/apk/release/app-release.apk
./gradlew test                   # JVM unit tests
```

### Release signing
Signing credentials are **not** committed. Create `keystore.properties` (gitignored):

```
storeFile=keystore/lensora-release.keystore
storePassword=<password>
keyAlias=<alias>
keyPassword=<password>
```

Generate a keystore once:

```bash
keytool -genkeypair -v -keystore keystore/lensora-release.keystore -alias lensora \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass <password> -keypass <password> \
  -dname "CN=LENSORA, OU=LENSORA, O=LENSORA, L=City, ST=State, C=US"
```

If `keystore.properties` is absent, the release build falls back to the debug signing config.
The workflow rejects a debug certificate for release builds and compares the release certificate
with the latest published release. A certificate change requires
`--allow-new-signing-identity`; the release notes then carry a breaking-change warning.

### Install

```bash
adb install app/build/outputs/apk/debug/app-debug.apk
# or on device: copy APK and allow "Install unknown apps"
```

## Permissions (least-privilege)

* `CAMERA` – requested only when opening optical / infrared / AI scanning.
* `BLUETOOTH_SCAN` + `BLUETOOTH_CONNECT` (API 31+; legacy `BLUETOOTH`/`BLUETOOTH_ADMIN` +
  coarse-free `ACCESS_FINE_LOCATION` on API 24–30) – requested only for Bluetooth discovery.
* `INTERNET` / `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` – local network discovery
  (TCP connects to hosts on the same subnet only).
* `NEARBY_WIFI_DEVICES` (`neverForLocation`) – modern Wi-Fi info.
* **No** microphone, contacts, SMS, or background location.

## AI model

* Bundled model: **SSD MobileNet v1 – COCO (quantized)** from the official TensorFlow Lite
  object-detection examples, `app/src/main/assets/models/detect.tflite` (~4 MB).
* License: the model artifact ships under **Apache-2.0**; COCO annotations are **CC BY 4.0**.
* The model is a generic COCO object detector — it is **not** a dedicated hidden-camera
  classifier. This limitation is surfaced in the UI and in generated reports.

## Testing

47 JVM unit tests cover: bright-blob detector (circle detection / dark scenes / bar rejection /
Otsu), infrared colour detector, RGB→gray + resize, temporal stability, evidence fusion
(correlated dedup, independent categories, unverified fallback), confidence calibration, and
PDF report content.

**Real-device verification** (required for release confidence, not run in this sandbox):
IP cameras, hidden-camera-style lenses, reflective objects, IR emitters, IR-cut-off phones,
routers, Bluetooth devices, magnetic sources, and devices with missing hardware.

## Known limitations

* Optical/IR/AI share one camera, so they are one independent evidence category by design.
* Most rear cameras have IR-cut filters; an ordinary phone camera cannot detect every IR source.
* Android blocks ARP/MAC lookups; network manufacturer identification is not available.
* Bluetooth finds only classic, discoverable devices; most hidden cameras are silent on it.
* RF spectrum analysis requires external hardware (integration point only).
* The bundled AI model is generic COCO, not a camera classifier.

## License

LENSORA source is provided for evaluation. Third-party libraries are under their respective
licenses (Apache-2.0 for AndroidX / Hilt / Kotlin / Room / DataStore / Compose).
