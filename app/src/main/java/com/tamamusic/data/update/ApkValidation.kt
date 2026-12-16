package com.tamamusic.data.update

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Package identity extracted from a downloaded APK archive. */
data class ApkIdentity(
    val packageName: String,
    val versionCode: Long,
    val signerDigests: Set<String>,
)

/**
 * Pure checks shared by the real updater and JVM tests. The APK is accepted
 * only when its exact bytes match the release metadata and its package,
 * version and signer match the installed application.
 */
internal fun validateApkIdentity(
    identity: ApkIdentity,
    update: UpdateRelease,
    installed: InstalledVersion,
    installedSignerDigests: Set<String>,
): UpdateError? {
    if (identity.packageName != update.packageName) return UpdateError.PACKAGE_MISMATCH
    if (identity.versionCode <= installed.code || identity.versionCode != update.versionCode) {
        return UpdateError.VERSION_INVALID
    }
    if (installedSignerDigests.isEmpty() || identity.signerDigests.isEmpty()) {
        return UpdateError.SIGNATURE_MISMATCH
    }
    if (identity.signerDigests != installedSignerDigests) return UpdateError.SIGNATURE_MISMATCH
    if (identity.signerDigests != setOf(update.signerSha256)) return UpdateError.SIGNATURE_MISMATCH
    return null
}

/** Returns null when the file exists, has the exact size and matches SHA-256. */
internal fun verifyApkFile(
    file: File,
    expectedSize: Long,
    expectedSha256: String,
): UpdateError? {
    if (!file.isFile || file.length() != expectedSize) return UpdateError.SIZE_MISMATCH
    val digest = try {
        sha256Hex(file)
    } catch (_: IOException) {
        return UpdateError.STORAGE_FAILED
    }
    return if (digest.equals(expectedSha256, ignoreCase = true)) null else UpdateError.CHECKSUM_MISMATCH
}

internal fun sha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    return digest.toHex()
}

private fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().toHex()
}

private fun ByteArray.toHex(): String {
    val hex = "0123456789abcdef"
    return buildString(size * 2) {
        for (byte in this@toHex) {
            val value = byte.toInt() and 0xFF
            append(hex[value shr 4])
            append(hex[value and 0x0F])
        }
    }
}
