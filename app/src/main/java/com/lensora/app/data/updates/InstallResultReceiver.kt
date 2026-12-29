package com.lensora.app.data.updates

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast

/** Reports the outcome of an in-app LENSORA update. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val packageName = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME)
        if (packageName != null && packageName != context.packageName) return
        val message = when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> "LENSORA updated successfully."
            PackageInstaller.STATUS_PENDING_USER_ACTION -> "Confirm the installation on your screen."
            else -> "LENSORA update failed."
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }
}
