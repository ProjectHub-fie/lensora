#!/usr/bin/env python3
"""LENSORA staged APK build and release workflow.

Modes:
  debug    quick debug APK, no publication
  release  fully validated signed release APK, no publication
  publish  fully validated signed release APK plus GitHub release publication

Every stage reports PASS, FAIL or SKIPPED. A failed required stage stops the
remaining stages. Full logs and a machine-readable summary are written under
.release-workflow/.
"""

from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import os
import re
import shlex
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Callable, Optional

ROOT = Path(__file__).resolve().parents[1]
APP_DIR = ROOT / "app"
GRADLEW = ROOT / "gradlew"
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"

APP_ID = "com.lensora.app"
DEFAULT_REPO = "ProjectHub-fie/lensora"
REQUIRED_PERMISSIONS = {
    "android.permission.CAMERA",
    "android.permission.REQUEST_INSTALL_PACKAGES",
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.ACCESS_WIFI_STATE",
    "android.permission.BLUETOOTH",
    "android.permission.BLUETOOTH_ADMIN",
    "android.permission.BLUETOOTH_SCAN",
    "android.permission.BLUETOOTH_CONNECT",
    "android.permission.ACCESS_FINE_LOCATION",
    "android.permission.NEARBY_WIFI_DEVICES",
}

PASS = "PASS"
FAIL = "FAIL"
SKIPPED = "SKIPPED"


@dataclass
class StageFailure(Exception):
    message: str
    command: Optional[str] = None
    output: Optional[str] = None


@dataclass
class StageResult:
    name: str
    status: str
    detail: str
    duration: float
    command: Optional[str] = None
    exit_code: Optional[int] = None
    log_file: Optional[Path] = None
    override: Optional[str] = None


@dataclass
class BuildContext:
    mode: str
    version_name: Optional[str] = None
    version_code: Optional[int] = None
    package_name: Optional[str] = None
    apk_path: Optional[Path] = None
    sha256: Optional[str] = None
    apk_size: Optional[int] = None
    certificate_sha256: Optional[str] = None
    certificate_dn: Optional[str] = None
    git_commit: Optional[str] = None
    previous_tag: Optional[str] = None
    previous_version_name: Optional[str] = None
    previous_version_code: Optional[int] = None
    previous_apk: Optional[Path] = None
    previous_certificate: Optional[str] = None
    notes: Optional[str] = None
    metadata: Optional[dict[str, Any]] = None
    release_url: Optional[str] = None
    test_summary: dict[str, int] = field(default_factory=dict)
    lint_summary: dict[str, int] = field(default_factory=dict)
    signing_identity_override: Optional[str] = None


class GitHubError(Exception):
    def __init__(self, status: int, body: str):
        super().__init__(f"GitHub API HTTP {status}: {body[:500]}")
        self.status = status
        self.body = body


class Workflow:
    STAGES = [
        "Source Check",
        "Dependency Validation",
        "Android Manifest Check",
        "Kotlin / Compose Compilation",
        "Unit Tests",
        "Android Lint",
        "Release Build",
        "APK Validation",
        "Signature Verification",
        "Version Validation",
        "Release APK",
        "Update Module Publication",
    ]

    REQUIRED_BY_MODE = {
        "debug": {
            "Source Check",
            "Dependency Validation",
            "Android Manifest Check",
            "Kotlin / Compose Compilation",
            "Unit Tests",
        },
        "release": set(STAGES[:11]),
        "publish": set(STAGES),
    }

    SKIP_BY_MODE = {
        "debug": {
            "Android Lint": "debug mode is a quick build; lint is not required",
            "Release Build": "debug mode builds app-debug.apk in Compilation",
            "APK Validation": "release APK validation is not part of debug mode",
            "Signature Verification": "release signature verification is not part of debug mode",
            "Version Validation": "release version validation is not part of debug mode",
            "Release APK": "debug APK is not a release artifact",
            "Update Module Publication": "debug builds are never published",
        },
        "release": {
            "Update Module Publication": "release mode does not publish; use publish mode",
        },
        "publish": {},
    }

    def __init__(self, args: argparse.Namespace):
        self.args = args
        self.mode = args.mode
        self.repo = args.repo or os.environ.get("LENSORA_UPDATE_REPO") or DEFAULT_REPO
        self.token = (
            args.token
            or os.environ.get("LENSORA_GITHUB_TOKEN")
            or os.environ.get("GITHUB_TOKEN")
            or os.environ.get("GH_TOKEN")
        )
        self.allow_new_identity = args.allow_new_signing_identity
        self.allow_dirty = args.allow_dirty
        self.notes_file = (
            Path(args.notes_file).resolve() if args.notes_file else ROOT / "docs" / "RELEASE_NOTES.md"
        )
        self.ctx = BuildContext(mode=self.mode)
        self.ctx.git_commit = self._git("rev-parse", "HEAD", check=False).strip() or None
        self._load_gradle_config()

        stamp = dt.datetime.now(dt.timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        self.run_dir = ROOT / ".release-workflow" / f"{stamp}-{self.mode}"
        self.logs_dir = self.run_dir / "logs"
        self.run_dir.mkdir(parents=True, exist_ok=True)
        self.logs_dir.mkdir(parents=True, exist_ok=True)
        self.run_log = self.run_dir / "run.log"
        self.results: list[StageResult] = []
        self.failed_stage: Optional[str] = None
        self.current_log: Optional[Path] = None
        self.current_command: Optional[str] = None
        self.current_exit_code: Optional[int] = None
        self.tools: dict[str, str] = {}
        self.started = dt.datetime.now(dt.timezone.utc)

    # ------------------------------------------------------------------ utils

    def _git(self, *args: str, check: bool = False) -> str:
        try:
            process = subprocess.run(
                ["git", *args], cwd=ROOT, capture_output=True, text=True, timeout=60
            )
            if check and process.returncode != 0:
                raise StageFailure(
                    f"git {' '.join(args)} failed: {process.stderr.strip() or process.stdout.strip()}"
                )
            return process.stdout
        except (OSError, subprocess.SubprocessError) as exc:
            if check:
                raise StageFailure(f"git {' '.join(args)} failed: {exc}") from exc
            return ""

    def _load_gradle_config(self) -> None:
        path = APP_DIR / "build.gradle.kts"
        if not path.exists():
            return
        text = path.read_text(encoding="utf-8")
        match = re.search(r'applicationId\s*=\s*"([^"]+)"', text)
        self.ctx.package_name = match.group(1) if match else None
        match = re.search(r"versionCode\s*=\s*(\d+)", text)
        self.ctx.version_code = int(match.group(1)) if match else None
        match = re.search(r'versionName\s*=\s*"([^"]+)"', text)
        self.ctx.version_name = match.group(1) if match else None

    def log(self, message: str = "") -> None:
        line = message if message.endswith("\n") else message + "\n"
        with self.run_log.open("a", encoding="utf-8") as handle:
            handle.write(line)
        if self.current_log is not None:
            with self.current_log.open("a", encoding="utf-8") as handle:
                handle.write(line)

    def run_command(
        self,
        cmd: list[str],
        timeout: int = 1800,
        cwd: Path = ROOT,
        check: bool = True,
    ) -> tuple[int, str]:
        command = " ".join(shlex.quote(str(part)) for part in cmd)
        self.current_command = command
        self.log(f"$ {command}")
        started = time.monotonic()
        try:
            process = subprocess.run(
                cmd,
                cwd=cwd,
                capture_output=True,
                text=True,
                timeout=timeout,
                env=os.environ.copy(),
            )
            output = (process.stdout or "") + (process.stderr or "")
            exit_code = process.returncode
        except FileNotFoundError as exc:
            output = str(exc)
            exit_code = 127
        except subprocess.TimeoutExpired as exc:
            output = (exc.stdout or "") + (exc.stderr or "")
            if isinstance(output, bytes):
                output = output.decode("utf-8", "replace")
            output += f"\nTimed out after {timeout}s"
            exit_code = 124
        except Exception as exc:  # pragma: no cover - defensive
            output = str(exc)
            exit_code = 1
        self.current_exit_code = exit_code
        if output:
            self.log(output)
        self.log(f"[exit {exit_code}, {time.monotonic() - started:.1f}s]")
        if check and exit_code != 0:
            raise StageFailure(
                f"Command failed with exit code {exit_code}: {command}",
                command=command,
                output=tail(output),
            )
        return exit_code, output

    def api(
        self,
        method: str,
        url: str,
        *,
        token: Optional[str] = None,
        data: Optional[bytes] = None,
        content_type: Optional[str] = None,
        accept: str = "application/vnd.github+json",
        timeout: int = 60,
    ) -> bytes:
        headers = {"Accept": accept, "User-Agent": "LENSORA-release-workflow"}
        if token:
            headers["Authorization"] = f"Bearer {token}"
        if content_type:
            headers["Content-Type"] = content_type
        request = urllib.request.Request(url, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(request, timeout=timeout) as response:
                return response.read()
        except urllib.error.HTTPError as exc:
            raise GitHubError(exc.code, exc.read().decode("utf-8", "replace")) from exc
        except urllib.error.URLError as exc:
            raise StageFailure(f"Network request failed for {url}: {exc.reason}") from exc

    def api_json(self, method: str, url: str, **kwargs: Any) -> Any:
        body = self.api(method, url, **kwargs)
        if not body:
            return None
        return json.loads(body.decode("utf-8"))

    def download(self, url: str, target: Path, token: Optional[str] = None) -> Path:
        target.parent.mkdir(parents=True, exist_ok=True)
        headers = {"Accept": "application/octet-stream", "User-Agent": "LENSORA-release-workflow"}
        if token:
            headers["Authorization"] = f"Bearer {token}"
        request = urllib.request.Request(url, headers=headers)
        try:
            with urllib.request.urlopen(request, timeout=120) as response:
                with target.open("wb") as handle:
                    shutil.copyfileobj(response, handle)
        except urllib.error.HTTPError as exc:
            raise GitHubError(exc.code, exc.read().decode("utf-8", "replace")) from exc
        except urllib.error.URLError as exc:
            raise StageFailure(f"Download failed for {url}: {exc.reason}") from exc
        return target

    # ----------------------------------------------------------------- stages

    def stage_source_check(self) -> tuple[str, Optional[str]]:
        required = [
            "settings.gradle.kts",
            "build.gradle.kts",
            "app/build.gradle.kts",
            "app/src/main/AndroidManifest.xml",
            "app/src/main/java/com/lensora/app/MainActivity.kt",
            "app/src/main/assets/models/detect.tflite",
            "app/src/main/assets/models/labelmap.txt",
            "gradle/libs.versions.toml",
            "gradle/wrapper/gradle-wrapper.properties",
            "gradlew",
        ]
        missing = [name for name in required if not (ROOT / name).exists()]
        if missing:
            raise StageFailure("Missing required project files: " + ", ".join(missing))

        if not os.access(GRADLEW, os.X_OK):
            raise StageFailure("gradlew is not executable")

        source_roots = [
            APP_DIR / "src" / "main",
            ROOT / "gradle",
            ROOT / "build.gradle.kts",
            ROOT / "settings.gradle.kts",
            ROOT / "app" / "build.gradle.kts",
        ]
        scan_files: list[Path] = []
        for item in source_roots:
            if item.is_file():
                scan_files.append(item)
            elif item.is_dir():
                scan_files.extend(
                    path
                    for path in item.rglob("*")
                    if path.is_file() and path.suffix in {".kt", ".kts", ".xml", ".toml", ".pro"}
                )

        conflicts: list[str] = []
        placeholders: list[str] = []
        placeholder_patterns = [
            re.compile(r"\bTODO\b"),
            re.compile(r"\bFIXME\b"),
            re.compile(r"NotImplementedError"),
            re.compile(r"\bPLACEHOLDER\b"),
            re.compile(r"\bFAKE\b"),
            re.compile(r"\bMOCK\b"),
            re.compile(r"System\.out\.print"),
        ]
        for path in scan_files:
            try:
                text = path.read_text(encoding="utf-8", errors="replace")
            except OSError:
                continue
            for line_no, line in enumerate(text.splitlines(), 1):
                if "<<<<<<<" in line or ">>>>>>>" in line or line.strip() == "=======":
                    conflicts.append(f"{path.relative_to(ROOT)}:{line_no}")
                for pattern in placeholder_patterns:
                    if pattern.search(line):
                        placeholders.append(
                            f"{path.relative_to(ROOT)}:{line_no}: {line.strip()[:120]}"
                        )
                        break
        if conflicts:
            raise StageFailure(
                "Unresolved merge-conflict markers found: " + ", ".join(conflicts[:20])
            )
        if placeholders:
            raise StageFailure(
                "Placeholder or debug markers found in release source: "
                + " | ".join(placeholders[:10])
            )

        tracked_secrets = self._git(
            "ls-files", "--", "*.jks", "*.keystore", "keystore.properties", "local.properties"
        ).strip()
        if tracked_secrets:
            raise StageFailure("Signing/local credential files are tracked: " + tracked_secrets)

        model = ROOT / "app/src/main/assets/models/detect.tflite"
        if model.stat().st_size < 1_000_000:
            raise StageFailure("Bundled AI model is unexpectedly small or empty")
        labels = ROOT / "app/src/main/assets/models/labelmap.txt"
        if labels.stat().st_size < 100:
            raise StageFailure("Bundled AI label map is unexpectedly small or empty")

        dirty = self._git("status", "--porcelain").strip()
        if dirty and self.mode in {"release", "publish"}:
            if not self.allow_dirty:
                raise StageFailure(
                    "Working tree is not clean for a release build. Commit or stash changes, "
                    "or pass --allow-dirty for a non-publishable local build."
                )
            self.log("WARNING: continuing with a dirty working tree because --allow-dirty was set")

        kotlin_files = list((APP_DIR / "src" / "main").rglob("*.kt"))
        if not kotlin_files:
            raise StageFailure("No Kotlin sources found under app/src/main")

        detail = (
            f"{len(kotlin_files)} Kotlin files; required files present; "
            f"no merge conflicts or placeholders; model {model.stat().st_size} bytes"
        )
        if dirty:
            detail += "; working tree dirty (allowed)"
        return detail, None

    def stage_dependency_validation(self) -> tuple[str, Optional[str]]:
        _, java_output = self.run_command(["java", "-version"], timeout=60, check=False)
        java_match = re.search(r'version "(\d+)(?:\.(\d+))?', java_output)
        if not java_match:
            raise StageFailure("Could not determine Java version")
        java_major = int(java_match.group(1))
        if java_major < 17 or java_major > 23:
            raise StageFailure(
                f"Java {java_major} is outside the supported range 17-23 for Gradle 8.11.1"
            )

        wrapper_text = (ROOT / "gradle/wrapper/gradle-wrapper.properties").read_text(
            encoding="utf-8"
        )
        wrapper_match = re.search(r"gradle-(\d+\.\d+(?:\.\d+)?)-", wrapper_text)
        if not wrapper_match:
            raise StageFailure("Could not read the Gradle wrapper distribution version")
        gradle_version = wrapper_match.group(1)
        if version_tuple(gradle_version) < (8, 11, 1):
            raise StageFailure(
                f"Gradle {gradle_version} is older than the AGP 8.9.3 minimum (8.11.1)"
            )

        catalog = (ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8")
        versions = {
            key: match.group(1)
            for key in ("agp", "kotlin", "ksp", "composeBom")
            if (match := re.search(rf'^{key}\s*=\s*"([^"]+)"', catalog, re.MULTILINE))
        }
        missing = {"agp", "kotlin", "ksp", "composeBom"} - set(versions)
        if missing:
            raise StageFailure("Missing version catalog entries: " + ", ".join(sorted(missing)))
        if not versions["agp"].startswith("8.9"):
            raise StageFailure(
                f"AGP {versions['agp']} is not the validated 8.9.x line for this project"
            )
        if not versions["ksp"].startswith(versions["kotlin"] + "-"):
            raise StageFailure(
                f"KSP {versions['ksp']} does not match Kotlin {versions['kotlin']}"
            )
        app_gradle = (APP_DIR / "build.gradle.kts").read_text(encoding="utf-8")
        if not re.search(r"compose\s*=\s*true", app_gradle):
            raise StageFailure("Compose build feature is not enabled")
        if "alias(libs.plugins.kotlin.compose)" not in app_gradle:
            raise StageFailure("Kotlin Compose compiler plugin is not applied")
        if "compileSdk = 35" not in app_gradle:
            raise StageFailure("compileSdk is not 35")

        config = "debugRuntimeClasspath" if self.mode == "debug" else "releaseRuntimeClasspath"
        self.run_command(
            [
                str(GRADLEW),
                ":app:dependencies",
                "--configuration",
                config,
                "--console=plain",
            ],
            timeout=900,
        )
        test_config = (
            "debugUnitTestRuntimeClasspath"
            if self.mode == "debug"
            else "releaseUnitTestRuntimeClasspath"
        )
        _, dep_output = self.run_command(
            [
                str(GRADLEW),
                ":app:dependencies",
                "--configuration",
                test_config,
                "--console=plain",
            ],
            timeout=900,
        )
        if "FAILED" in dep_output or "Could not resolve" in dep_output:
            raise StageFailure(f"Dependency resolution failed in {test_config}")

        detail = (
            f"Java {java_major}, Gradle {gradle_version}, AGP {versions['agp']}, "
            f"Kotlin {versions['kotlin']}, KSP {versions['ksp']}, "
            f"Compose BOM {versions['composeBom']}; {config} resolved"
        )
        return detail, None

    def stage_manifest_check(self) -> tuple[str, Optional[str]]:
        manifest_path = APP_DIR / "src/main/AndroidManifest.xml"
        try:
            tree = ET.parse(manifest_path)
        except ET.ParseError as exc:
            raise StageFailure(f"AndroidManifest.xml is not valid XML: {exc}") from exc
        root = tree.getroot()

        permissions = {
            node.get(ANDROID_NS + "name")
            for node in root.findall("uses-permission")
            if node.get(ANDROID_NS + "name")
        }
        missing = REQUIRED_PERMISSIONS - permissions
        if missing:
            raise StageFailure("Manifest is missing permissions: " + ", ".join(sorted(missing)))

        app_gradle = (APP_DIR / "build.gradle.kts").read_text(encoding="utf-8")
        namespace = re.search(r'namespace\s*=\s*"([^"]+)"', app_gradle)
        application_id = re.search(r'applicationId\s*=\s*"([^"]+)"', app_gradle)
        if not namespace or namespace.group(1) != APP_ID:
            raise StageFailure(f"Gradle namespace is not {APP_ID}")
        if not application_id or application_id.group(1) != APP_ID:
            raise StageFailure(f"Gradle applicationId is not {APP_ID}")
        if self.ctx.version_code is None or self.ctx.version_code <= 0:
            raise StageFailure("versionCode is missing or invalid")
        if not self.ctx.version_name or not re.fullmatch(r"\d+\.\d+\.\d+", self.ctx.version_name):
            raise StageFailure(f"versionName is not a semantic version: {self.ctx.version_name}")

        application = root.find("application")
        if application is None:
            raise StageFailure("Manifest has no <application> element")
        if application.get(ANDROID_NS + "debuggable") == "true":
            raise StageFailure("Source manifest sets android:debuggable=true")

        providers = [
            node
            for node in application.findall("provider")
            if node.get(ANDROID_NS + "name") == "androidx.core.content.FileProvider"
        ]
        if len(providers) != 1:
            raise StageFailure("Manifest must contain exactly one androidx FileProvider")
        provider = providers[0]
        authority = provider.get(ANDROID_NS + "authorities")
        if authority not in {"${applicationId}.fileprovider", f"{APP_ID}.fileprovider"}:
            raise StageFailure(f"Unexpected FileProvider authority: {authority}")
        if provider.get(ANDROID_NS + "exported") != "false":
            raise StageFailure("FileProvider must not be exported")
        if provider.get(ANDROID_NS + "grantUriPermissions") != "true":
            raise StageFailure("FileProvider must grant URI permissions")
        meta = [
            node
            for node in provider.findall("meta-data")
            if node.get(ANDROID_NS + "name") == "android.support.FILE_PROVIDER_PATHS"
        ]
        if len(meta) != 1 or meta[0].get(ANDROID_NS + "resource") != "@xml/file_paths":
            raise StageFailure("FileProvider must reference @xml/file_paths")

        paths_file = APP_DIR / "src/main/res/xml/file_paths.xml"
        if not paths_file.exists():
            raise StageFailure("res/xml/file_paths.xml is missing")
        paths_text = paths_file.read_text(encoding="utf-8")
        if "<cache-path" not in paths_text:
            raise StageFailure("file_paths.xml does not expose the cache directory for APK installs")

        detail = (
            f"{APP_ID} v{self.ctx.version_name} ({self.ctx.version_code}); "
            f"{len(permissions)} permissions; FileProvider configured"
        )
        return detail, None

    def stage_compilation(self) -> tuple[str, Optional[str]]:
        self.run_command([str(GRADLEW), "clean"], timeout=600)
        task = "assembleDebug" if self.mode == "debug" else "assembleRelease"
        self.run_command([str(GRADLEW), task, "--console=plain"], timeout=1800)
        if self.mode == "debug":
            apk = APP_DIR / "build/outputs/apk/debug/app-debug.apk"
            if not apk.exists() or apk.stat().st_size == 0:
                raise StageFailure("assembleDebug did not produce app-debug.apk")
            self.ctx.apk_path = apk
            return f"assembleDebug produced {apk.relative_to(ROOT)}", None
        return "assembleRelease completed", None

    def stage_unit_tests(self) -> tuple[str, Optional[str]]:
        self.run_command([str(GRADLEW), "test", "--console=plain"], timeout=1800)
        result_dirs = [
            APP_DIR / "build/test-results/testDebugUnitTest",
            APP_DIR / "build/test-results/testReleaseUnitTest",
        ]
        tests = failures = errors = skipped = 0
        found = 0
        for directory in result_dirs:
            if not directory.exists():
                continue
            for xml_file in directory.glob("TEST-*.xml"):
                found += 1
                try:
                    suite = ET.parse(xml_file).getroot()
                except ET.ParseError:
                    continue
                tests += int(suite.get("tests", 0))
                failures += int(suite.get("failures", 0))
                errors += int(suite.get("errors", 0))
                skipped += int(suite.get("skipped", 0))
        if found == 0:
            raise StageFailure("No JVM unit-test result XML files were produced")
        if tests == 0:
            raise StageFailure("Unit-test run produced zero tests")
        if failures or errors:
            raise StageFailure(f"Unit tests failed: {failures} failures, {errors} errors")
        if skipped:
            raise StageFailure(f"Unit tests were skipped: {skipped}; a release cannot be validated")
        self.ctx.test_summary = {
            "tests": tests,
            "failures": failures,
            "errors": errors,
            "skipped": skipped,
        }
        return f"{tests} JVM tests passed; 0 failures, 0 errors, 0 skipped", None

    def stage_lint(self) -> tuple[str, Optional[str]]:
        self.run_command([str(GRADLEW), "lint", "--console=plain"], timeout=1800)
        reports = [
            APP_DIR / "build/reports/lint-results-release.xml",
            APP_DIR / "build/reports/lint-results-debug.xml",
        ]
        existing = [path for path in reports if path.exists()]
        if not existing:
            raise StageFailure("lint did not produce any lint-results XML report")
        errors = warnings = 0
        warning_ids: dict[str, int] = {}
        for report in existing:
            try:
                root = ET.parse(report).getroot()
            except ET.ParseError as exc:
                raise StageFailure(f"Could not parse {report}: {exc}") from exc
            for issue in root.findall("issue"):
                severity = issue.get("severity", "")
                if severity == "Error":
                    errors += 1
                elif severity == "Warning":
                    warnings += 1
                    issue_id = issue.get("id", "unknown")
                    warning_ids[issue_id] = warning_ids.get(issue_id, 0) + 1
        if errors:
            top = ", ".join(
                f"{key}={value}"
                for key, value in sorted(warning_ids.items(), key=lambda item: -item[1])[:5]
            )
            raise StageFailure(
                f"Lint reported {errors} error(s) and {warnings} warning(s). Warnings: {top}"
            )
        self.ctx.lint_summary = {"errors": errors, "warnings": warnings}
        top = ", ".join(
            f"{key}={value}"
            for key, value in sorted(warning_ids.items(), key=lambda item: -item[1])[:5]
        )
        return f"0 errors; {warnings} warnings" + (f" ({top})" if top else ""), None

    def stage_release_build(self) -> tuple[str, Optional[str]]:
        self.run_command(
            [str(GRADLEW), ":app:assembleRelease", "--console=plain"], timeout=1800
        )
        apk = APP_DIR / "build/outputs/apk/release/app-release.apk"
        if not apk.exists():
            raise StageFailure(f"Release APK not found at {apk.relative_to(ROOT)}")
        if apk.stat().st_size == 0:
            raise StageFailure("Release APK is empty")
        self.ctx.apk_path = apk
        return f"{apk.relative_to(ROOT)} ({apk.stat().st_size} bytes)", None

    def stage_apk_validation(self) -> tuple[str, Optional[str]]:
        if self.ctx.apk_path is None:
            raise StageFailure("No release APK path was produced")
        self._find_android_tools()
        apk = self.ctx.apk_path
        if not apk.exists():
            raise StageFailure(f"APK does not exist: {apk}")
        if apk.stat().st_size < 500_000:
            raise StageFailure(f"APK is unexpectedly small: {apk.stat().st_size} bytes")

        try:
            with zipfile.ZipFile(apk) as archive:
                bad = archive.testzip()
                if bad:
                    raise StageFailure(f"APK zip entry failed CRC validation: {bad}")
                names = set(archive.namelist())
        except zipfile.BadZipFile as exc:
            raise StageFailure(f"APK is not a valid zip archive: {exc}") from exc
        for required_entry in ("AndroidManifest.xml", "classes.dex", "resources.arsc"):
            if required_entry not in names:
                raise StageFailure(f"APK is missing required entry: {required_entry}")
        if "assets/models/detect.tflite" not in names:
            raise StageFailure("APK does not contain the bundled AI model")
        if "assets/models/labelmap.txt" not in names:
            raise StageFailure("APK does not contain the AI label map")

        badging = self._aapt(["dump", "badging", str(apk)])
        package_match = re.search(
            r"package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging
        )
        if not package_match:
            raise StageFailure("aapt could not parse package identity from the APK")
        package_name, version_code_text, version_name = package_match.groups()
        if package_name != APP_ID:
            raise StageFailure(f"APK package is {package_name}, expected {APP_ID}")
        if version_code_text != str(self.ctx.version_code):
            raise StageFailure(
                f"APK versionCode {version_code_text} does not match Gradle {self.ctx.version_code}"
            )
        if version_name != self.ctx.version_name:
            raise StageFailure(
                f"APK versionName {version_name} does not match Gradle {self.ctx.version_name}"
            )
        self.ctx.package_name = package_name

        permissions_output = self._aapt(["dump", "permissions", str(apk)])
        permissions = set(re.findall(r"uses-permission: name='([^']+)'", permissions_output))
        missing = REQUIRED_PERMISSIONS - permissions
        if missing:
            raise StageFailure("APK is missing permissions: " + ", ".join(sorted(missing)))

        manifest_tree = self._aapt(["dump", "xmltree", str(apk), "AndroidManifest.xml"])
        authority = f"{APP_ID}.fileprovider"
        if f'android:authorities(0x01010018)="{authority}"' not in manifest_tree:
            raise StageFailure(f"APK FileProvider authority is not {authority}")
        if "android:debuggable" in manifest_tree:
            raise StageFailure("APK manifest contains android:debuggable")
        if 'android:name(0x01010003)="androidx.core.content.FileProvider"' not in manifest_tree:
            raise StageFailure("APK does not contain the androidx FileProvider")
        if 'android:exported(0x01010010)=(type 0x12)0x0' not in manifest_tree:
            raise StageFailure("APK FileProvider exported flag is not false")

        previous = self._load_previous_release()
        if previous is not None:
            previous_code = previous["version_code"]
            previous_name = previous["version_name"]
            if self.ctx.version_code is None or self.ctx.version_code <= previous_code:
                raise StageFailure(
                    f"versionCode {self.ctx.version_code} is not greater than the "
                    f"published {previous['tag']} versionCode {previous_code}"
                )
            if not is_newer_version(previous_name, self.ctx.version_name or ""):
                raise StageFailure(
                    f"versionName {self.ctx.version_name} is not newer than the "
                    f"published {previous_name}"
                )
            self.ctx.previous_tag = previous["tag"]
            self.ctx.previous_version_name = previous_name
            self.ctx.previous_version_code = previous_code
            self.ctx.previous_apk = previous["apk_path"]
            comparison = (
                f"versionCode {self.ctx.version_code} > {previous_code}; "
                f"versionName {self.ctx.version_name} > {previous_name}"
            )
        else:
            comparison = "no previous published release; first-release baseline"

        detail = (
            f"{package_name} v{version_name} ({version_code_text}), "
            f"{apk.stat().st_size} bytes, permissions and FileProvider verified; {comparison}"
        )
        return detail, None

    def stage_signature_verification(self) -> tuple[str, Optional[str]]:
        if self.ctx.apk_path is None:
            raise StageFailure("No APK available for signature verification")
        self._find_android_tools()
        apksigner = self.tools["apksigner"]
        exit_code, output = self.run_command(
            [apksigner, "verify", "--verbose", "--print-certs", str(self.ctx.apk_path)],
            timeout=300,
        )
        if exit_code != 0:
            raise StageFailure("apksigner rejected the APK", output=tail(output))
        if "Verified using v2 scheme (APK Signature Scheme v2): true" not in output:
            raise StageFailure("APK is not signed with APK Signature Scheme v2")
        digest_match = re.search(r"Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]+)", output)
        dn_match = re.search(r"Signer #1 certificate DN:\s*(.+)", output)
        if not digest_match:
            raise StageFailure("Could not read the APK signing certificate")
        self.ctx.certificate_sha256 = digest_match.group(1).lower()
        self.ctx.certificate_dn = dn_match.group(1).strip() if dn_match else ""
        if "Android Debug" in (self.ctx.certificate_dn or ""):
            raise StageFailure("Release APK is signed with the Android debug certificate")

        previous_cert = None
        if self.ctx.previous_apk and self.ctx.previous_apk.exists():
            _, previous_output = self.run_command(
                [apksigner, "verify", "--print-certs", str(self.ctx.previous_apk)],
                timeout=300,
                check=False,
            )
            match = re.search(
                r"Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]+)", previous_output
            )
            if match:
                previous_cert = match.group(1).lower()
                self.ctx.previous_certificate = previous_cert

        if previous_cert is None:
            detail = (
                f"APK signed with v2; certificate {self.ctx.certificate_sha256[:16]}…; "
                "no previous published certificate to compare"
            )
            return detail, None

        if previous_cert == self.ctx.certificate_sha256:
            detail = (
                f"APK signature valid; certificate matches published "
                f"{self.ctx.previous_tag} ({previous_cert[:16]}…)"
            )
            return detail, None

        if self.allow_new_identity:
            self.ctx.signing_identity_override = (
                f"New signing identity explicitly authorized by the operator. "
                f"Previous {self.ctx.previous_tag}: {previous_cert}; "
                f"current: {self.ctx.certificate_sha256}. "
                "Existing installs cannot update in place."
            )
            return (
                "Signature valid, but certificate differs from the published release "
                f"({previous_cert[:16]}… vs {self.ctx.certificate_sha256[:16]}…); "
                "identity change explicitly authorized",
                self.ctx.signing_identity_override,
            )

        raise StageFailure(
            "Signing certificate does not match the published release. "
            f"Published {self.ctx.previous_tag}: {previous_cert}; "
            f"current: {self.ctx.certificate_sha256}. "
            "Restore the original keystore or pass --allow-new-signing-identity "
            "with explicit authorization."
        )

    def stage_version_validation(self) -> tuple[str, Optional[str]]:
        if not self.ctx.version_name or self.ctx.version_code is None:
            raise StageFailure("Version information is missing")
        tag = f"v{self.ctx.version_name}"
        if not re.fullmatch(r"v\d+\.\d+\.\d+", tag):
            raise StageFailure(f"Release tag is not semantic: {tag}")
        existing = self._get_release_by_tag(tag)
        if existing is not None:
            raise StageFailure(
                f"Release {tag} already exists at {existing.get('html_url')}; "
                "bump versionCode and versionName before publishing"
            )
        if self.ctx.previous_version_code is not None:
            if self.ctx.version_code <= self.ctx.previous_version_code:
                raise StageFailure(
                    f"versionCode {self.ctx.version_code} is not greater than "
                    f"{self.ctx.previous_version_code}"
                )
        if self.mode == "publish":
            notes = self._extract_notes(self.ctx.version_name)
            if not notes:
                raise StageFailure(
                    f"No release-notes section for {self.ctx.version_name} found in "
                    f"{self.notes_file}"
                )
            self.ctx.notes = notes
            if not self._is_head_on_remote():
                raise StageFailure(
                    "HEAD is not on origin/main. Push the release commit before publishing "
                    "so the release tag points at the built source."
                )
        detail = f"tag {tag}; versionCode {self.ctx.version_code} is valid and unpublished"
        if self.ctx.previous_version_code is not None:
            detail += f" (previous {self.ctx.previous_version_code})"
        return detail, None

    def stage_release_apk(self) -> tuple[str, Optional[str]]:
        if self.ctx.apk_path is None:
            raise StageFailure("No release APK to stage")
        self.ctx.sha256 = sha256_file(self.ctx.apk_path)
        self.ctx.apk_size = self.ctx.apk_path.stat().st_size
        staged_apk = self.run_dir / "app-release.apk"
        shutil.copy2(self.ctx.apk_path, staged_apk)
        staged_sha = sha256_file(staged_apk)
        if staged_sha != self.ctx.sha256:
            raise StageFailure("Staged APK checksum does not match the built APK")

        checksum_path = self.ctx.apk_path.with_suffix(".apk.sha256")
        checksum_path.write_text(
            f"{self.ctx.sha256}  {self.ctx.apk_path.name}\n", encoding="utf-8"
        )
        (self.run_dir / "app-release.apk.sha256").write_text(
            f"{self.ctx.sha256}  app-release.apk\n", encoding="utf-8"
        )

        metadata = {
            "app": "LENSORA",
            "applicationId": self.ctx.package_name,
            "versionName": self.ctx.version_name,
            "versionCode": self.ctx.version_code,
            "apk": "app-release.apk",
            "sha256": self.ctx.sha256,
            "sizeBytes": self.ctx.apk_size,
            "signingCertificateSha256": self.ctx.certificate_sha256,
            "signingCertificateDn": self.ctx.certificate_dn,
            "gitCommit": self.ctx.git_commit,
            "gitTag": f"v{self.ctx.version_name}",
            "builtAt": dt.datetime.now(dt.timezone.utc).isoformat(),
            "workflowMode": self.mode,
            "unitTests": self.ctx.test_summary,
            "lint": self.ctx.lint_summary,
            "signingIdentityChange": self.ctx.signing_identity_override,
        }
        self.ctx.metadata = metadata
        metadata_path = self.run_dir / "release-metadata.json"
        metadata_path.write_text(json.dumps(metadata, indent=2) + "\n", encoding="utf-8")
        (self.ctx.apk_path.parent / "release-metadata.json").write_text(
            json.dumps(metadata, indent=2) + "\n", encoding="utf-8"
        )
        detail = (
            f"app-release.apk {self.ctx.apk_size} bytes; SHA-256 {self.ctx.sha256[:16]}…; "
            "metadata and checksum written"
        )
        return detail, None

    def stage_publication(self) -> tuple[str, Optional[str]]:
        if self.mode != "publish":
            raise StageFailure("Publication called outside publish mode")
        if self.ctx.metadata is None or self.ctx.apk_path is None:
            raise StageFailure("Release metadata or APK is missing")
        if not self.token:
            raise StageFailure(
                "GITHUB_TOKEN or LENSORA_GITHUB_TOKEN is required to publish the release"
            )
        repo_info = self._repo_info()
        if repo_info.get("private"):
            raise StageFailure(
                "The update repository is private. LENSORA Check for Updates uses an "
                "unauthenticated GitHub Releases request, so a private feed cannot be "
                "read. Make the update feed public or configure a public distribution."
            )

        tag = f"v{self.ctx.version_name}"
        body = self._publication_body()
        payload = json.dumps(
            {
                "tag_name": tag,
                "target_commitish": "main",
                "name": f"LENSORA {self.ctx.version_name}",
                "body": body,
                "draft": False,
                "prerelease": False,
            }
        ).encode("utf-8")
        release = self.api_json(
            "POST",
            f"https://api.github.com/repos/{self.repo}/releases",
            token=self.token,
            data=payload,
            content_type="application/json",
        )
        release_id = release["id"]
        release_url = release["html_url"]
        created = True
        try:
            assets = [
                (self.ctx.apk_path, "application/vnd.android.package-archive"),
                (self.run_dir / "app-release.apk.sha256", "text/plain"),
                (self.run_dir / "release-metadata.json", "application/json"),
            ]
            for asset_path, content_type in assets:
                upload_url = (
                    f"https://uploads.github.com/repos/{self.repo}/releases/{release_id}/assets"
                    f"?name={urllib.parse.quote(asset_path.name)}"
                )
                self.log(f"Uploading {asset_path.name} ({asset_path.stat().st_size} bytes)")
                self.api(
                    "POST",
                    upload_url,
                    token=self.token,
                    data=asset_path.read_bytes(),
                    content_type=content_type,
                    accept="application/vnd.github+json",
                    timeout=300,
                )

            published = self._get_release_by_tag(tag)
            if published is None:
                raise StageFailure(f"Published release {tag} could not be read back")
            asset_names = {asset["name"]: asset for asset in published.get("assets", [])}
            for expected in ("app-release.apk", "app-release.apk.sha256", "release-metadata.json"):
                if expected not in asset_names:
                    raise StageFailure(f"Published release is missing asset {expected}")

            latest = self.api_json(
                "GET",
                f"https://api.github.com/repos/{self.repo}/releases/latest",
                token=self.token,
            )
            if latest.get("tag_name") != tag:
                raise StageFailure(
                    f"GitHub latest release is {latest.get('tag_name')}, expected {tag}"
                )
            public_latest = self.api_json(
                "GET", f"https://api.github.com/repos/{self.repo}/releases/latest"
            )
            if public_latest.get("tag_name") != tag:
                raise StageFailure(
                    "The release is not visible through the unauthenticated feed used by "
                    "Check for Updates"
                )

            apk_asset = asset_names["app-release.apk"]
            downloaded = self.download(
                apk_asset["browser_download_url"],
                self.run_dir / "published-app-release.apk",
                token=self.token,
            )
            published_sha = sha256_file(downloaded)
            if published_sha != self.ctx.sha256:
                raise StageFailure(
                    "Published APK checksum does not match the validated artifact: "
                    f"{published_sha} vs {self.ctx.sha256}"
                )
            self.ctx.release_url = release_url
            detail = (
                f"Published {tag} with APK, checksum and metadata; "
                f"latest feed verified; SHA-256 {published_sha[:16]}…"
            )
            created = False
            return detail, None
        except Exception:
            if created:
                self.log("Publication verification failed; deleting the incomplete release")
                try:
                    self.api(
                        "DELETE",
                        f"https://api.github.com/repos/{self.repo}/releases/{release_id}",
                        token=self.token,
                    )
                except Exception as cleanup_error:  # pragma: no cover - best effort
                    self.log(f"Cleanup failed: {cleanup_error}")
            raise

    # ------------------------------------------------------------- stage glue

    def execute(self, name: str, func: Callable[[], tuple[str, Optional[str]]]) -> None:
        index = self.STAGES.index(name) + 1
        print(f"[{index:02d}/{len(self.STAGES)}] {name} ... ", end="", flush=True)
        self.current_log = self.logs_dir / f"{index:02d}-{slug(name)}.log"
        self.current_command = None
        self.current_exit_code = None
        started = time.monotonic()
        try:
            detail, override = func()
            status = PASS
        except StageFailure as exc:
            status = FAIL
            detail = exc.message
            self.failed_stage = name
        except Exception as exc:  # pragma: no cover - defensive
            status = FAIL
            detail = f"Unexpected error: {exc}"
            self.failed_stage = name
        duration = time.monotonic() - started
        self.results.append(
            StageResult(
                name=name,
                status=status,
                detail=detail,
                duration=duration,
                command=self.current_command,
                exit_code=self.current_exit_code,
                log_file=self.current_log,
                override=override if status == PASS else None,
            )
        )
        print(f"{status} ({duration:.1f}s)")
        if status == FAIL:
            print(f"         {detail}")
            if self.current_command:
                print(f"         command: {self.current_command}")

    def run(self) -> int:
        print(f"LENSORA build workflow: mode={self.mode}, run={self.run_dir.name}")
        print(f"Repository: {self.repo}")
        self.log(f"mode={self.mode} repo={self.repo} commit={self.ctx.git_commit}")
        for name in self.STAGES:
            skip_reason = self.SKIP_BY_MODE.get(self.mode, {}).get(name)
            if skip_reason:
                self.results.append(
                    StageResult(name=name, status=SKIPPED, detail=skip_reason, duration=0.0)
                )
                print(f"[{self.STAGES.index(name) + 1:02d}/{len(self.STAGES)}] {name} ... SKIPPED")
                continue
            if self.failed_stage:
                self.results.append(
                    StageResult(
                        name=name,
                        status=SKIPPED,
                        detail=f"blocked by failed stage: {self.failed_stage}",
                        duration=0.0,
                    )
                )
                print(f"[{self.STAGES.index(name) + 1:02d}/{len(self.STAGES)}] {name} ... SKIPPED")
                continue
            func = self._stage_method(name)
            if func is None:
                raise RuntimeError(f"No implementation for stage {name}")
            self.execute(name, func)

        success = self._success()
        report = self._report(success)
        report_path = self.run_dir / "BUILD_REPORT.txt"
        report_path.write_text(report, encoding="utf-8")
        (self.run_dir / "summary.json").write_text(
            json.dumps(self._summary(success), indent=2) + "\n", encoding="utf-8"
        )
        self._update_latest()
        print()
        print(report)
        print(f"Logs: {self.run_dir}")
        return 0 if success else 1

    def _stage_method(self, name: str) -> Optional[Callable[[], tuple[str, Optional[str]]]]:
        return {
            "Source Check": self.stage_source_check,
            "Dependency Validation": self.stage_dependency_validation,
            "Android Manifest Check": self.stage_manifest_check,
            "Kotlin / Compose Compilation": self.stage_compilation,
            "Unit Tests": self.stage_unit_tests,
            "Android Lint": self.stage_lint,
            "Release Build": self.stage_release_build,
            "APK Validation": self.stage_apk_validation,
            "Signature Verification": self.stage_signature_verification,
            "Version Validation": self.stage_version_validation,
            "Release APK": self.stage_release_apk,
            "Update Module Publication": self.stage_publication,
        }.get(name)

    def _success(self) -> bool:
        if any(result.status == FAIL for result in self.results):
            return False
        required = self.REQUIRED_BY_MODE[self.mode]
        by_name = {result.name: result for result in self.results}
        return all(by_name.get(name) and by_name[name].status == PASS for name in required)

    def _summary(self, success: bool) -> dict[str, Any]:
        return {
            "mode": self.mode,
            "success": success,
            "startedAt": self.started.isoformat(),
            "finishedAt": dt.datetime.now(dt.timezone.utc).isoformat(),
            "repository": self.repo,
            "gitCommit": self.ctx.git_commit,
            "applicationId": self.ctx.package_name,
            "versionName": self.ctx.version_name,
            "versionCode": self.ctx.version_code,
            "sha256": self.ctx.sha256,
            "sizeBytes": self.ctx.apk_size,
            "signingCertificateSha256": self.ctx.certificate_sha256,
            "signingIdentityOverride": self.ctx.signing_identity_override,
            "releaseUrl": self.ctx.release_url,
            "stages": [
                {
                    "name": result.name,
                    "status": result.status,
                    "detail": result.detail,
                    "durationSeconds": round(result.duration, 3),
                    "command": result.command,
                    "exitCode": result.exit_code,
                    "log": str(result.log_file.relative_to(ROOT)) if result.log_file else None,
                    "override": result.override,
                }
                for result in self.results
            ],
        }

    def _report(self, success: bool) -> str:
        lines = [
            "LENSORA BUILD REPORT",
            "",
            f"Run: {self.run_dir.name}",
            f"Mode: {self.mode}",
            f"Started: {self.started.isoformat()}",
            "",
        ]
        width = max(len(result.name) for result in self.results) + 2
        for result in self.results:
            lines.append(f"{result.name + ':':<{width}} {result.status}")
        lines.extend(
            [
                "",
                f"FINAL STATUS: {'SUCCESS' if success else 'FAILURE'}",
                "",
                "Artifact:",
                str(self.ctx.apk_path.relative_to(ROOT)) if self.ctx.apk_path else "N/A",
                "",
                "Package:",
                self.ctx.package_name or "N/A",
                "",
                "Version:",
                f"{self.ctx.version_name} ({self.ctx.version_code})"
                if self.ctx.version_name
                else "N/A",
                "",
                "SHA-256:",
                self.ctx.sha256 or "N/A",
                "",
                "Signing certificate SHA-256:",
                self.ctx.certificate_sha256 or "N/A",
                "",
            ]
        )
        if self.ctx.release_url:
            lines.extend(["Release:", self.ctx.release_url, ""])
        lines.append("Stage details:")
        for result in self.results:
            lines.append(f"- {result.name}: {result.detail}")
            if result.override:
                lines.append(f"  Override: {result.override}")
            if result.command:
                lines.append(f"  Command: {result.command}")
            if result.log_file:
                lines.append(f"  Log: {result.log_file.relative_to(ROOT)}")
        failures = [result for result in self.results if result.status == FAIL]
        if failures:
            lines.extend(["", "Failure:"])
            for result in failures:
                lines.append(f"- {result.name}: {result.detail}")
                if result.command:
                    lines.append(f"  Failed command: {result.command}")
                if result.log_file and result.log_file.exists():
                    log_tail = tail(result.log_file.read_text(encoding="utf-8", errors="replace"))
                    lines.append("  Error output:")
                    lines.extend("    " + line for line in log_tail.splitlines()[-40:])
        return "\n".join(lines) + "\n"

    def _update_latest(self) -> None:
        latest = ROOT / ".release-workflow" / "latest"
        try:
            if latest.is_symlink() or latest.is_file():
                latest.unlink()
            elif latest.is_dir():
                shutil.rmtree(latest)
            os.symlink(self.run_dir, latest, target_is_directory=True)
        except OSError:
            (ROOT / ".release-workflow" / "LATEST.txt").write_text(
                str(self.run_dir) + "\n", encoding="utf-8"
            )

    # ------------------------------------------------------------- helpers

    def _find_android_tools(self) -> None:
        if self.tools:
            return
        sdk_candidates = [
            os.environ.get("ANDROID_HOME"),
            os.environ.get("ANDROID_SDK_ROOT"),
        ]
        local_properties = ROOT / "local.properties"
        if local_properties.exists():
            match = re.search(
                r"^sdk\.dir=(.+)$", local_properties.read_text(encoding="utf-8"), re.MULTILINE
            )
            if match:
                sdk_candidates.append(match.group(1).strip())
        sdk = next(
            (Path(path) for path in sdk_candidates if path and Path(path).is_dir()), None
        )
        if sdk is None:
            raise StageFailure(
                "Android SDK not found (ANDROID_HOME/ANDROID_SDK_ROOT/local.properties)"
            )
        build_tools = sorted(
            (path for path in (sdk / "build-tools").glob("*") if path.is_dir()),
            key=lambda path: version_tuple(path.name),
            reverse=True,
        )
        for directory in build_tools:
            aapt = directory / "aapt"
            apksigner = directory / "apksigner"
            if aapt.exists() and apksigner.exists():
                self.tools = {"aapt": str(aapt), "apksigner": str(apksigner)}
                return
        raise StageFailure("Android build-tools with aapt and apksigner were not found")

    def _aapt(self, args: list[str]) -> str:
        self._find_android_tools()
        _, output = self.run_command([self.tools["aapt"], *args], timeout=300)
        return output

    def _repo_info(self) -> dict[str, Any]:
        return self.api_json(
            "GET", f"https://api.github.com/repos/{self.repo}", token=self.token
        )

    def _get_release_by_tag(self, tag: str) -> Optional[dict[str, Any]]:
        try:
            return self.api_json(
                "GET",
                f"https://api.github.com/repos/{self.repo}/releases/tags/{tag}",
                token=self.token,
            )
        except GitHubError as exc:
            if exc.status == 404:
                return None
            raise StageFailure(f"Could not read release {tag}: {exc}") from exc

    def _load_previous_release(self) -> Optional[dict[str, Any]]:
        if self.ctx.previous_apk is not None and self.ctx.previous_version_code is not None:
            return {
                "tag": self.ctx.previous_tag,
                "version_name": self.ctx.previous_version_name,
                "version_code": self.ctx.previous_version_code,
                "apk_path": self.ctx.previous_apk,
            }
        try:
            release = self.api_json(
                "GET",
                f"https://api.github.com/repos/{self.repo}/releases/latest",
                token=self.token,
            )
        except GitHubError as exc:
            if exc.status == 404:
                return None
            raise StageFailure(
                f"Could not read the previous published release: {exc}. "
                "Set GITHUB_TOKEN for a private repository."
            ) from exc
        except StageFailure:
            raise
        if not release:
            return None
        tag = release.get("tag_name")
        asset = next(
            (
                item
                for item in release.get("assets", [])
                if item.get("name", "").endswith(".apk")
            ),
            None,
        )
        if not tag or asset is None:
            raise StageFailure(
                f"Previous release {tag or '(unknown)'} has no APK asset to compare against"
            )
        cache_dir = ROOT / ".release-workflow" / "cache" / tag
        cached = cache_dir / "app-release.apk"
        if not cached.exists() or cached.stat().st_size != asset.get("size"):
            self.log(f"Downloading previous release APK {tag} for compatibility checks")
            self.download(asset["browser_download_url"], cached, token=self.token)
        if cached.stat().st_size < 500_000:
            raise StageFailure(f"Previous release APK {tag} is unexpectedly small")
        badging = self._aapt(["dump", "badging", str(cached)])
        match = re.search(
            r"package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging
        )
        if not match:
            raise StageFailure(f"Could not parse previous release APK {tag}")
        if match.group(1) != APP_ID:
            raise StageFailure(
                f"Previous release package {match.group(1)} does not match {APP_ID}"
            )
        return {
            "tag": tag,
            "version_name": match.group(3),
            "version_code": int(match.group(2)),
            "apk_path": cached,
        }

    def _extract_notes(self, version: str) -> str:
        if not self.notes_file.exists():
            raise StageFailure(f"Release notes file not found: {self.notes_file}")
        text = self.notes_file.read_text(encoding="utf-8")
        pattern = re.compile(rf"^#\s+LENSORA\s+{re.escape(version)}\b.*$", re.MULTILINE)
        match = pattern.search(text)
        if not match:
            return ""
        rest = text[match.end() :]
        next_heading = re.search(r"^#\s+LENSORA\s+\S+", rest, re.MULTILINE)
        section = rest[: next_heading.start()] if next_heading else rest
        return (match.group(0) + "\n" + section).strip()

    def _is_head_on_remote(self) -> bool:
        self.run_command(["git", "fetch", "origin", "main"], timeout=120, check=False)
        code, _ = self.run_command(
            ["git", "merge-base", "--is-ancestor", "HEAD", "origin/main"],
            timeout=60,
            check=False,
        )
        return code == 0

    def _publication_body(self) -> str:
        assert self.ctx.metadata is not None
        notes = self.ctx.notes or ""
        signing_note = ""
        if self.ctx.signing_identity_override:
            signing_note = (
                "\n## Signing identity change\n\n"
                "This release is signed with a new LENSORA certificate. It cannot install "
                "over v1.0.0-v1.0.2 in place. Existing users must uninstall the old app "
                "before installing this APK. The in-app updater will reject the download "
                "because Android requires a matching signing certificate. Future releases "
                "will use this new identity.\n"
            )
        return (
            "This release was created by an AI agent (OpenHands) on behalf of the "
            "LENSORA project.\n\n"
            f"{notes}\n"
            f"{signing_note}\n"
            "## Artifact verification\n\n"
            f"- Package: `{self.ctx.package_name}`\n"
            f"- Version: `{self.ctx.version_name}` (`{self.ctx.version_code}`)\n"
            f"- SHA-256: `{self.ctx.sha256}`\n"
            f"- Certificate SHA-256: `{self.ctx.certificate_sha256}`\n"
            f"- Size: `{self.ctx.apk_size}` bytes\n"
            f"- Source commit: `{self.ctx.git_commit}`\n"
        )


def tail(text: str, limit: int = 6000) -> str:
    if len(text) <= limit:
        return text
    return "...\n" + text[-limit:]


def slug(value: str) -> str:
    return re.sub(r"[^a-z0-9]+", "-", value.lower()).strip("-")


def version_tuple(value: str) -> tuple[int, ...]:
    return tuple(int(part) for part in re.findall(r"\d+", value)[:4])


def is_newer_version(current: str, latest: str) -> bool:
    a = [int(part) if part.isdigit() else 0 for part in current.split(".")]
    b = [int(part) if part.isdigit() else 0 for part in latest.split(".")]
    for index in range(max(len(a), len(b))):
        x = a[index] if index < len(a) else 0
        y = b[index] if index < len(b) else 0
        if x != y:
            return y > x
    return False


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="LENSORA staged APK build and release workflow",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=(
            "Examples:\n"
            "  python3 scripts/release_workflow.py debug\n"
            "  python3 scripts/release_workflow.py release\n"
            "  python3 scripts/release_workflow.py publish --allow-new-signing-identity\n"
        ),
    )
    parser.add_argument("mode", choices=["debug", "release", "publish"])
    parser.add_argument("--repo", help="GitHub repository for releases (owner/name)")
    parser.add_argument("--token", help="GitHub token (prefer GITHUB_TOKEN env)")
    parser.add_argument("--notes-file", help="Release notes Markdown file")
    parser.add_argument(
        "--allow-new-signing-identity",
        action="store_true",
        help="Explicitly authorize a signing-certificate change; records a breaking-change warning",
    )
    parser.add_argument(
        "--allow-dirty",
        action="store_true",
        help="Allow a dirty tree for a local release build (never publish with this)",
    )
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    if args.mode == "publish" and args.allow_dirty:
        print("publish mode refuses --allow-dirty", file=sys.stderr)
        return 2
    workflow = Workflow(args)
    return workflow.run()


if __name__ == "__main__":
    sys.exit(main())
