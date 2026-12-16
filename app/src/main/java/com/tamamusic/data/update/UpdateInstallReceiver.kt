package com.tamamusic.data.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import com.tamamusic.TamaMusicApplication

/** Receives terminal PackageInstaller status and forwards it to UpdateManager. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTALL_RESULT) return
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE,
        )
        val result = mapInstallStatus(status)
        if (result == InstallResult.PENDING_USER_ACTION) {
            val confirmation = if (android.os.Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            if (confirmation != null) {
                confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(confirmation) }
            }
            return
        }
        val app = context.applicationContext as? TamaMusicApplication ?: return
        app.container.updateManager.onInstallResult(result)
    }

    companion object {
        const val ACTION_INSTALL_RESULT = "com.tamamusic.data.update.INSTALL_RESULT"
    }
}
