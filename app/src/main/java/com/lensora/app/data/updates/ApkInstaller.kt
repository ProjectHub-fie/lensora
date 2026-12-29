package com.lensora.app.data.updates

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest

/** Result of inspecting a downloaded APK before installing it. */
data class ApkVerification(
    val valid: Boolean,
    val packageName: String?,
    val versionName: String?,
    val versionCode: Long?,
    val signingSha256: String?,
    val installedSigningSha256: String?,
    val packageMatches: Boolean,
    val signaturesCompatible: Boolean,
    val newerThanInstalled: Boolean,
    val reason: String
)

/**
 * Verifies that a downloaded file is a well-formed APK, that it targets the
 * same application ID, that it is signed with the same certificate as the
 * installed app, and that it is actually newer. Nothing is installed unless all
 * checks pass.
 */
object ApkVerifier {

    fun verify(context: Context, file: File, requireNewer: Boolean = true): ApkVerification {
        if (!file.exists() || file.length() <= 0L) {
            return invalid("The downloaded file is empty")
        }
        val pm = context.packageManager
        val flags = archiveFlags()
        val archive = try {
            pm.getPackageArchiveInfo(file.absolutePath, flags)
        } catch (t: Throwable) {
            null
        } ?: return invalid("The downloaded file is not a valid APK")

        val installed = try {
            installedPackageInfo(context, flags)
        } catch (t: Throwable) {
            null
        }

        val packageMatches = archive.packageName == context.packageName
        val archiveCerts = certificateHashes(archive)
        val installedCerts = installed?.let { certificateHashes(it) }.orEmpty()
        val signaturesCompatible = archiveCerts.isNotEmpty() &&
            installedCerts.isNotEmpty() &&
            archiveCerts.any { it in installedCerts }

        val archiveVersionCode = versionCodeOf(archive)
        val installedVersionCode = installed?.let { versionCodeOf(it) } ?: 0L
        val newer = archiveVersionCode > installedVersionCode

        val reason = when {
            !packageMatches ->
                "Package ID ${archive.packageName} does not match LENSORA (${context.packageName})"
            !signaturesCompatible ->
                "Signing certificate is not compatible with the installed LENSORA app"
            requireNewer && !newer ->
                "Downloaded version ${archive.versionName} is not newer than the installed version"
            else -> "Verified: package ${archive.packageName}, version ${archive.versionName}"
        }
        return ApkVerification(
            valid = packageMatches && signaturesCompatible && (!requireNewer || newer),
            packageName = archive.packageName,
            versionName = archive.versionName,
            versionCode = archiveVersionCode,
            signingSha256 = archiveCerts.firstOrNull(),
            installedSigningSha256 = installedCerts.firstOrNull(),
            packageMatches = packageMatches,
            signaturesCompatible = signaturesCompatible,
            newerThanInstalled = newer,
            reason = reason
        )
    }

    private fun invalid(reason: String) = ApkVerification(
        valid = false,
        packageName = null,
        versionName = null,
        versionCode = null,
        signingSha256 = null,
        installedSigningSha256 = null,
        packageMatches = false,
        signaturesCompatible = false,
        newerThanInstalled = false,
        reason = reason
    )

    private fun archiveFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    private fun installedPackageInfo(context: Context, flags: Int): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(flags.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, flags)
        }

    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    private fun certificateHashes(info: PackageInfo): List<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            when {
                signingInfo == null -> emptyArray()
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                else -> signingInfo.signingCertificateHistory ?: emptyArray()
            }
        } else {
            @Suppress("DEPRECATION")
            info.signatures ?: emptyArray()
        }
        return signatures.map { sha256(it.toByteArray()) }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

sealed interface InstallLaunch {
    data object Started : InstallLaunch
    data object NeedPermission : InstallLaunch
    data class Failed(val reason: String) : InstallLaunch
}

/**
 * Launches Android's package installer for a verified APK through a FileProvider
 * content URI. The PackageInstaller session (with an explicit result receiver)
 * is used only as a fallback when no installer activity handles the intent.
 */
class ApkInstaller(private val context: Context) {

    private val authority: String get() = "${context.packageName}.fileprovider"

    @Suppress("DEPRECATION")
    fun canRequestInstalls(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun openUnknownSourcesSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri())
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri())
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun launchInstaller(apkFile: File, requestCode: Int = 1001): InstallLaunch {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            return InstallLaunch.Failed("The downloaded APK file is missing")
        }
        if (!canRequestInstalls()) return InstallLaunch.NeedPermission
        val uri = try {
            FileProvider.getUriForFile(context, authority, apkFile)
        } catch (t: Throwable) {
            return InstallLaunch.Failed("Could not expose the APK to the installer")
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val resolvers = context.packageManager.queryIntentActivities(intent, 0)
        if (resolvers.isEmpty()) {
            return installViaPackageInstaller(apkFile, uri, requestCode)
        }
        return try {
            context.startActivity(intent)
            InstallLaunch.Started
        } catch (t: Throwable) {
            installViaPackageInstaller(apkFile, uri, requestCode)
        }
    }

    private fun installViaPackageInstaller(
        apkFile: File,
        uri: Uri,
        requestCode: Int
    ): InstallLaunch {
        return try {
            // Explicit component: an implicit broadcast PendingIntent is not
            // delivered to a non-exported receiver on modern Android.
            val resultIntent = Intent(context, InstallResultReceiver::class.java)
                .setAction(INSTALL_RESULT_ACTION)
            val pending = android.app.PendingIntent.getBroadcast(
                context,
                requestCode,
                resultIntent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    android.app.PendingIntent.FLAG_MUTABLE
            )
            val params = android.content.pm.PackageInstaller.SessionParams(
                android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL
            )
            params.setAppPackageName(context.packageName)
            val installer = context.packageManager.packageInstaller
            val sessionId = installer.createSession(params)
            val session = installer.openSession(sessionId)
            try {
                val out = session.openWrite("LENSORA.apk", 0, apkFile.length())
                try {
                    val input = context.contentResolver.openInputStream(uri)
                        ?: return InstallLaunch.Failed("Could not read the downloaded APK")
                    input.use { it.copyTo(out, 64 * 1024) }
                    session.fsync(out)
                } finally {
                    out.close()
                }
                session.commit(pending.intentSender)
            } finally {
                session.close()
            }
            InstallLaunch.Started
        } catch (t: Throwable) {
            InstallLaunch.Failed(t.message?.take(120) ?: "Installer failed")
        }
    }

    private fun packageUri(): Uri = Uri.fromParts("package", context.packageName, null)

    companion object {
        const val INSTALL_RESULT_ACTION = "com.lensora.app.INSTALL_RESULT"
    }
}
