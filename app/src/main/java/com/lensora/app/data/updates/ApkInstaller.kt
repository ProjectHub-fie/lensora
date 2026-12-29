package com.lensora.app.data.updates

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * Installs a downloaded LENSORA APK through the system PackageInstaller so the
 * update happens directly inside the app (user confirms once via the system UI).
 */
class ApkInstaller(private val context: Context) {

    private val authority: String get() = "${context.packageName}.fileprovider"

    /** True when the user has allowed the app to install packages. */
    @Suppress("DEPRECATION")
    fun canRequestInstalls(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true // pre-Android-O controls unknown sources globally
        }

    /** Points the user at the "install unknown apps" setting for LENSORA. */
    fun openUnknownSourcesSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /**
     * Starts a PackageInstaller session for [apkFile]. Returns true when the
     * session was created and committed; the system shows a confirmation dialog.
     */
    @Suppress("BlockingMethodInNonBlockingContext")
    fun install(apkFile: File, requestCode: Int): Boolean {
        if (!apkFile.exists() || apkFile.length() <= 0) return false
        val apkUri = FileProvider.getUriForFile(context, authority, apkFile)
        val pending = PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(INSTALL_RESULT_ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        try {
            val installer = context.packageManager.packageInstaller
            val sessionId = installer.createSession(params)
            val session = installer.openSession(sessionId)
            try {
                val out = session.openWrite("LENSORA.apk", 0, apkFile.length())
                context.contentResolver.openInputStream(apkUri)?.use { input -> input.copyTo(out) }
                session.fsync(out)
                out.close()
                session.commit(pending.intentSender)
            } finally {
                session.close()
            }
            return true
        } catch (_: Exception) {
            return false
        }
    }

    companion object {
        const val INSTALL_RESULT_ACTION = "com.lensora.app.INSTALL_RESULT"
    }
}
