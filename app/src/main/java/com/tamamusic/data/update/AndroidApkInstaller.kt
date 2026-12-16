package com.tamamusic.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Streams the validated APK into a PackageInstaller session and commits it. */
class AndroidApkInstaller(context: Context) : ApkInstaller {
    private val appContext = context.applicationContext

    override fun canRequestPackageInstalls(): Boolean =
        appContext.packageManager.canRequestPackageInstalls()

    override fun openInstallPermissionSettings(): Boolean = runCatching {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
        true
    }.getOrDefault(false)

    override suspend fun startInstall(
        apkFile: File,
        update: UpdateRelease,
    ): UpdateError? = withContext(Dispatchers.IO) {
        val installer = appContext.packageManager.packageInstaller
        val sessionId = try {
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL,
            ).apply {
                setSize(apkFile.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setInstallReason(android.content.pm.PackageManager.INSTALL_REASON_USER)
                }
            }
            installer.createSession(params)
        } catch (_: IOException) {
            return@withContext UpdateError.INSTALL_STORAGE
        } catch (_: SecurityException) {
            return@withContext UpdateError.INSTALL_BLOCKED
        } catch (_: Exception) {
            return@withContext UpdateError.INSTALL_FAILED
        }

        var session: PackageInstaller.Session? = null
        try {
            session = installer.openSession(sessionId)
            session.openWrite("base.apk", 0L, apkFile.length()).use { out ->
                apkFile.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                    }
                }
                session.fsync(out)
            }
            val callback = Intent(appContext, UpdateInstallReceiver::class.java)
                .setAction(UpdateInstallReceiver.ACTION_INSTALL_RESULT)
                .setPackage(appContext.packageName)
            val pendingIntent = android.app.PendingIntent.getBroadcast(
                appContext,
                sessionId,
                callback,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    android.app.PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pendingIntent.intentSender)
            null
        } catch (_: IOException) {
            runCatching { installer.abandonSession(sessionId) }
            UpdateError.INSTALL_STORAGE
        } catch (_: SecurityException) {
            runCatching { installer.abandonSession(sessionId) }
            UpdateError.INSTALL_BLOCKED
        } catch (_: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            UpdateError.INSTALL_FAILED
        } finally {
            runCatching { session?.close() }
        }
    }
}
