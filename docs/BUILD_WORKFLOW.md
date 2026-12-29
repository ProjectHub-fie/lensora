# LENSORA build and release workflow

`scripts/release_workflow.py` is the single entry point for building and publishing
LENSORA APKs. It never builds an AAB.

## Modes

| Mode | Purpose | Publication |
|---|---|---|
| `debug` | Quick development APK | Never |
| `release` | Fully validated signed APK | Never |
| `publish` | Fully validated signed APK plus GitHub release | Yes |

```bash
python3 scripts/release_workflow.py debug
python3 scripts/release_workflow.py release
python3 scripts/release_workflow.py publish
```

A signing-identity change is refused unless the operator explicitly authorizes it:

```bash
python3 scripts/release_workflow.py publish --allow-new-signing-identity
```

That override records a breaking-change warning in the build report, release metadata and
GitHub release body.

## Stage contract

Every stage ends in `PASS`, `FAIL` or `SKIPPED`. A failed required stage stops all later
stages; they are recorded as `SKIPPED` with the blocking stage name.

1. **Source Check** — required files, executable wrapper, merge-conflict markers, placeholder
   markers, tracked signing material, bundled model, clean tree for release builds.
2. **Dependency Validation** — Java/Gradle/AGP/Kotlin/KSP/Compose compatibility and real
   resolution of the runtime and test classpaths.
3. **Android Manifest Check** — CAMERA, Bluetooth, network and install permissions; application
   ID; version code/name; FileProvider authority, export and cache path.
4. **Kotlin / Compose Compilation** — `./gradlew clean` followed by `assembleRelease`
   (`assembleDebug` in debug mode).
5. **Unit Tests** — `./gradlew test`; fails on failures, errors, skipped tests or zero tests.
6. **Android Lint** — `./gradlew lint`; fails on lint errors and reports warnings separately.
7. **Release Build** — `./gradlew :app:assembleRelease`; verifies the APK exists.
8. **APK Validation** — zip integrity, required entries, package/version identity, permissions,
   merged FileProvider configuration, bundled model, and version comparison with the latest
   published release.
9. **Signature Verification** — `apksigner` v2 verification, debug-certificate rejection, and
   comparison with the latest published certificate. A mismatch fails unless explicitly
   authorized.
10. **Version Validation** — semantic tag, unpublished tag, increasing version code, release
    notes for publication, and source commit present on `origin/main`.
11. **Release APK** — copies the APK, writes its SHA-256 checksum and `release-metadata.json`.
12. **Update Module Publication** — creates a GitHub release, uploads the APK, checksum and
    metadata, then verifies the authenticated and unauthenticated latest-release feeds and
    re-downloads the APK to compare its checksum. Incomplete releases are deleted on failure.

## Outputs

The deliverable remains:

```text
app/build/outputs/apk/release/app-release.apk
```

Per-run logs and reports are preserved outside Gradle's build directory:

```text
.release-workflow/<timestamp>-<mode>/
├── BUILD_REPORT.txt
├── summary.json
├── run.log
├── logs/
├── app-release.apk
├── app-release.apk.sha256
└── release-metadata.json
```

`.release-workflow/latest` points at the most recent run. The directory is gitignored.

## Publication requirements

- `GITHUB_TOKEN` (or `LENSORA_GITHUB_TOKEN`) with repository contents write permission.
- The release repository must be public. LENSORA Check for Updates calls the unauthenticated
  GitHub `releases/latest` endpoint; a private feed cannot be read by the app.
- The release commit must already be on `origin/main`.
- The tag `v<versionName>` must not already exist.
- The certificate must match the previous release, or the identity-change flag must be supplied.

## Failure reporting

A failed run exits non-zero, prints the failing stage, exact command and captured error tail, and
writes the full log under `.release-workflow/latest/logs/`. Fix the cause and rerun the same
command; there is no hidden workflow state.
