package com.tamamusic.data.update

/** Installed application version as reported by Android's PackageManager. */
data class InstalledVersion(
    val code: Long,
    val name: String,
)

/** A published release that can be downloaded and installed in-app. */
data class UpdateRelease(
    val versionCode: Long,
    val versionName: String,
    val packageName: String,
    val apkAsset: String,
    val sizeBytes: Long,
    val sha256: String,
    val signerSha256: String,
    val changelog: String,
    val publishedAt: String?,
    val downloadUrl: String,
    val htmlUrl: String?,
)

/** Every failure the updater can show; UI maps these to Indonesian copy. */
enum class UpdateError {
    NO_CONNECTION,
    TIMEOUT,
    RATE_LIMITED,
    SERVER_ERROR,
    NO_RELEASES,
    INVALID_RELEASE,
    APK_MISSING,
    APK_INVALID,
    CHECKSUM_MISMATCH,
    SIZE_MISMATCH,
    PACKAGE_MISMATCH,
    SIGNATURE_MISMATCH,
    VERSION_INVALID,
    DOWNLOAD_FAILED,
    STORAGE_FAILED,
    CANCELLED,
    INSTALL_BLOCKED,
    INSTALL_CONFLICT,
    INSTALL_INCOMPATIBLE,
    INSTALL_INVALID,
    INSTALL_STORAGE,
    INSTALL_TIMEOUT,
    INSTALL_FAILED,
}

sealed interface UpdateCheckResult {
    data class Available(val update: UpdateRelease) : UpdateCheckResult
    data class UpToDate(val current: InstalledVersion) : UpdateCheckResult
    data class Failed(val error: UpdateError) : UpdateCheckResult
}

/** State rendered by the update dialog in Settings. */
sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val current: InstalledVersion) : UpdateUiState
    data class CheckFailed(val error: UpdateError) : UpdateUiState
    data class Available(val update: UpdateRelease) : UpdateUiState
    data class Downloading(
        val update: UpdateRelease,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : UpdateUiState
    data class Verifying(val update: UpdateRelease) : UpdateUiState
    data class Ready(val update: UpdateRelease) : UpdateUiState
    data class PermissionRequired(val update: UpdateRelease) : UpdateUiState
    data class Installing(val update: UpdateRelease) : UpdateUiState
    data class Installed(val update: UpdateRelease) : UpdateUiState
    data class DownloadFailed(val update: UpdateRelease, val error: UpdateError) : UpdateUiState
    data class ValidationFailed(val update: UpdateRelease, val error: UpdateError) : UpdateUiState
    data class InstallFailed(val update: UpdateRelease, val error: UpdateError) : UpdateUiState
}
