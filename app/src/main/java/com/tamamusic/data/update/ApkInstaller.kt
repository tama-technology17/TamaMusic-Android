package com.tamamusic.data.update

import java.io.File

interface ApkPackageValidator {
    /** Returns null when the APK is safe to hand to Android's installer. */
    suspend fun validate(
        file: File,
        update: UpdateRelease,
        installed: InstalledVersion,
    ): UpdateError?
}

interface ApkInstaller {
    fun canRequestPackageInstalls(): Boolean
    fun openInstallPermissionSettings(): Boolean

    /** Starts a PackageInstaller session; null means commit was accepted. */
    suspend fun startInstall(apkFile: File, update: UpdateRelease): UpdateError?
}

enum class InstallResult {
    PENDING_USER_ACTION,
    SUCCESS,
    FAILED,
    BLOCKED,
    CANCELLED,
    INVALID,
    CONFLICT,
    STORAGE,
    INCOMPATIBLE,
    TIMEOUT,
}

/**
 * Maps PackageInstaller status codes without loading Android framework
 * constants, so JVM unit tests can verify the mapping directly.
 */
internal fun mapInstallStatus(status: Int): InstallResult = when (status) {
    -1 -> InstallResult.PENDING_USER_ACTION // STATUS_PENDING_USER_ACTION
    0 -> InstallResult.SUCCESS // STATUS_SUCCESS
    1 -> InstallResult.FAILED // STATUS_FAILURE
    2 -> InstallResult.BLOCKED // STATUS_FAILURE_BLOCKED
    3 -> InstallResult.CANCELLED // STATUS_FAILURE_ABORTED
    4 -> InstallResult.INVALID // STATUS_FAILURE_INVALID
    5 -> InstallResult.CONFLICT // STATUS_FAILURE_CONFLICT
    6 -> InstallResult.STORAGE // STATUS_FAILURE_STORAGE
    7 -> InstallResult.INCOMPATIBLE // STATUS_FAILURE_INCOMPATIBLE
    8 -> InstallResult.TIMEOUT // STATUS_FAILURE_TIMEOUT
    else -> InstallResult.FAILED
}

internal fun InstallResult.toUpdateError(): UpdateError? = when (this) {
    InstallResult.PENDING_USER_ACTION, InstallResult.SUCCESS -> null
    InstallResult.CANCELLED -> UpdateError.CANCELLED
    InstallResult.BLOCKED -> UpdateError.INSTALL_BLOCKED
    InstallResult.CONFLICT -> UpdateError.INSTALL_CONFLICT
    InstallResult.INCOMPATIBLE -> UpdateError.INSTALL_INCOMPATIBLE
    InstallResult.INVALID -> UpdateError.INSTALL_INVALID
    InstallResult.STORAGE -> UpdateError.INSTALL_STORAGE
    InstallResult.TIMEOUT -> UpdateError.INSTALL_TIMEOUT
    InstallResult.FAILED -> UpdateError.INSTALL_FAILED
}
