# Building LENSORA

## Prerequisites
* JDK 17+ (`JAVA_HOME` set)
* Android SDK with:
  * platform `android-35`
  * build-tools `35.0.0`
  * `ANDROID_HOME` / `local.properties` (`sdk.dir=...`)
* Gradle 8.11.1 (or use the Gradle wrapper)

## Commands
| Goal | Command |
|---|---|
| Compile checks | `./gradlew compileDebugKotlin` |
| Unit tests | `./gradlew testDebugUnitTest` |
| Debug APK | `./gradlew assembleDebug` |
| Release APK | `./gradlew assembleRelease` |
| Full clean build | `./gradlew clean assembleRelease` |

## Outputs
* `app/build/outputs/apk/debug/app-debug.apk`
* `app/build/outputs/apk/release/app-release.apk` (signed)

## Troubleshooting
* LiteRT metadata: Kotlin 2.0.21 compiles with `-Xskip-metadata-version-check`
  (already set) because the `litert-api` AAR is built with a newer Kotlin metadata version.
* Native "Unable to strip" messages are warnings, not errors.
