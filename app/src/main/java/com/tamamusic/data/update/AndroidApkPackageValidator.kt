package com.tamamusic.data.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.core.content.pm.PackageInfoCompat

/** Real APK validation against size, SHA-256, package, version and signer. */
class AndroidApkPackageValidator(
    context: Context,
) : ApkPackageValidator {
    private val appContext = context.applicationContext

    override suspend fun validate(
        file: File,
        update: UpdateRelease,
        installed: InstalledVersion,
    ): UpdateError? = withContext(Dispatchers.IO) {
        verifyApkFile(
            file = file,
            expectedSize = update.sizeBytes,
            expectedSha256 = update.sha256,
        )?.let { return@withContext it }

        val identity = readApkIdentity(file)
            ?: return@withContext UpdateError.APK_INVALID
        validateApkIdentity(
            identity = identity,
            update = update,
            installed = installed,
            installedSignerDigests = installedSignerDigests(appContext),
        )
    }

    private fun readApkIdentity(file: File): ApkIdentity? {
        val flags = signingFlags()
        val info = runCatching {
            appContext.packageManager.getPackageArchiveInfo(file.absolutePath, flags)
        }.getOrNull() ?: return null
        val packageName = info.packageName
        val versionName = info.versionName ?: return null
        if (versionName.isBlank()) return null
        return ApkIdentity(
            packageName = packageName,
            versionCode = PackageInfoCompat.getLongVersionCode(info),
            signerDigests = signerDigests(info),
        )
    }
}

internal fun signingFlags(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        @Suppress("DEPRECATION")
        PackageManager.GET_SIGNATURES
    }

internal fun installedVersion(context: Context): InstalledVersion {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    return InstalledVersion(
        code = PackageInfoCompat.getLongVersionCode(info),
        name = info.versionName ?: "",
    )
}

@Suppress("DEPRECATION")
private fun PackageInfo.signerSignatures(): Array<Signature>? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        signingInfo?.apkContentsSigners?.takeIf { it.isNotEmpty() }
            ?: signatures?.takeIf { it.isNotEmpty() }
    } else {
        signatures?.takeIf { it.isNotEmpty() }
    }

private fun signerDigests(info: PackageInfo): Set<String> =
    info.signerSignatures()
        ?.map { signature -> sha256Hex(signature.toByteArray()) }
        ?.toSet()
        .orEmpty()

internal fun installedSignerDigests(context: Context): Set<String> {
    val info = runCatching {
        context.packageManager.getPackageInfo(context.packageName, signingFlags())
    }.getOrNull() ?: return emptySet()
    return signerDigests(info)
}
