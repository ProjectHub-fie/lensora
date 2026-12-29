package com.lensora.app.data.updates

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast

/** Reports the outcome of an in-app LENSORA update. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val packageName = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME)
        if (packageName != null && packageName != context.packageName) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // The system hands back the confirmation activity here; without
            // starting it the install silently stalls.
            val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(confirm) }
            }
            return
        }
        val message = when (status) {
            PackageInstaller.STATUS_SUCCESS -> "LENSORA updated successfully."
            else -> "LENSORA update failed."
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }
}
