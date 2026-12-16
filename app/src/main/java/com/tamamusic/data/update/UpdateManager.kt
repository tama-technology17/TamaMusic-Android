package com.tamamusic.data.update

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Process-lifetime update state machine. Network checks, download polling,
 * verification and installation are serialized through one state flow so
 * leaving Settings never cancels an in-flight update.
 */
class UpdateManager(
    private val repository: UpdateRepository,
    private val downloader: UpdateDownloader,
    private val validator: ApkPackageValidator,
    private val installer: ApkInstaller,
    private val store: FileUpdateFileStore,
    private val installedVersion: () -> InstalledVersion,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val pollIntervalMs: Long = 400L,
) {
    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private val lock = kotlinx.coroutines.sync.Mutex()
    private var workerJob: Job? = null
    private var generation = 0L
    @Volatile
    private var activeDownloadId: Long? = null
    @Volatile
    private var activeUpdate: UpdateRelease? = null

    suspend fun checkForUpdates() {
        val current = _state.value
        if (current is UpdateUiState.Checking ||
            current is UpdateUiState.Downloading ||
            current is UpdateUiState.Verifying ||
            current is UpdateUiState.Ready ||
            current is UpdateUiState.PermissionRequired ||
            current is UpdateUiState.Installing
        ) {
            return
        }
        _state.value = UpdateUiState.Checking
        try {
            val result = withContext(ioDispatcher) { repository.check() }
            when (result) {
                is UpdateCheckResult.UpToDate -> {
                    activeUpdate = null
                    _state.value = UpdateUiState.UpToDate(result.current)
                }
                is UpdateCheckResult.Failed -> {
                    activeUpdate = null
                    _state.value = UpdateUiState.CheckFailed(result.error)
                }
                is UpdateCheckResult.Available -> {
                    val update = result.update
                    activeUpdate = update
                    val existing = store.targetApk(update)
                    val existingError = if (existing.isFile) {
                        withContext(ioDispatcher) {
                            validator.validate(existing, update, installedVersion())
                        }
                    } else {
                        null
                    }
                    if (existingError == null && existing.isFile) {
                        withContext(ioDispatcher) { store.pruneOtherVersions(update.versionCode) }
                        _state.value = UpdateUiState.Ready(update)
                    } else {
                        if (existing.exists()) {
                            withContext(ioDispatcher) { existing.delete() }
                        }
                        _state.value = UpdateUiState.Available(update)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            activeUpdate = null
            _state.value = UpdateUiState.CheckFailed(UpdateError.NO_CONNECTION)
        }
    }

    suspend fun startDownload() {
        val update = when (val current = _state.value) {
            is UpdateUiState.Available -> current.update
            is UpdateUiState.DownloadFailed -> current.update
            is UpdateUiState.ValidationFailed -> current.update
            else -> return
        }
        if (_state.value is UpdateUiState.Downloading) return
        activeUpdate = update
        _state.value = UpdateUiState.Downloading(update, 0L, update.sizeBytes)
        val gen = ++generation
        workerJob?.cancel()
        workerJob = scope.launch(ioDispatcher) {
            runDownload(update, gen)
        }
    }

    suspend fun cancelDownload() {
        val update = activeUpdate
            ?: (_state.value as? UpdateUiState.Downloading)?.update
            ?: return
        val gen = ++generation
        val job = workerJob
        workerJob = null
        job?.cancelAndJoin()
        if (generation == gen) {
            val id = activeDownloadId ?: store.loadPending()?.downloadId
            withContext(ioDispatcher) {
                if (id != null) runCatching { downloader.cancel(id) }
                runCatching { downloader.delete(downloader.stagingFile(update)) }
                runCatching { downloader.stagingFile(update).parentFile?.listFiles()?.forEach { file ->
                    if (file.name == "${downloader.stagingFile(update).name}.part") file.delete()
                } }
                store.clearPending()
            }
            activeDownloadId = null
            _state.value = UpdateUiState.DownloadFailed(update, UpdateError.CANCELLED)
        }
    }

    suspend fun install() {
        val update = when (val current = _state.value) {
            is UpdateUiState.Ready -> current.update
            is UpdateUiState.PermissionRequired -> current.update
            is UpdateUiState.InstallFailed -> current.update
            else -> return
        }
        if (_state.value is UpdateUiState.Installing) return
        activeUpdate = update
        val target = store.targetApk(update)
        if (!target.isFile) {
            _state.value = UpdateUiState.ValidationFailed(update, UpdateError.STORAGE_FAILED)
            return
        }
        val validationError = try {
            withContext(ioDispatcher) { validator.validate(target, update, installedVersion()) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            UpdateError.APK_INVALID
        }
        if (validationError != null) {
            withContext(ioDispatcher) {
                runCatching { target.delete() }
                runCatching { store.clearPending() }
            }
            _state.value = UpdateUiState.ValidationFailed(update, validationError)
            return
        }
        if (!installer.canRequestPackageInstalls()) {
            _state.value = UpdateUiState.PermissionRequired(update)
            return
        }
        _state.value = UpdateUiState.Installing(update)
        val startError = try {
            withContext(ioDispatcher) { installer.startInstall(target, update) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            UpdateError.INSTALL_FAILED
        }
        if (startError != null) {
            _state.value = UpdateUiState.InstallFailed(update, startError)
        }
    }

    fun requestInstallPermission(): Boolean {
        val update = activeUpdate ?: return false
        if (update.versionCode <= installedVersion().code) return false
        return installer.openInstallPermissionSettings()
    }

    fun onResume() {
        val current = _state.value as? UpdateUiState.PermissionRequired ?: return
        if (installer.canRequestPackageInstalls()) {
            scope.launch(ioDispatcher) { install() }
        }
    }

    fun onInstallResult(result: InstallResult) {
        val update = activeUpdate ?: return
        when (result) {
            InstallResult.PENDING_USER_ACTION -> {
                // Android's package installer confirmation is now on screen.
            }
            InstallResult.SUCCESS -> {
                _state.value = UpdateUiState.Installed(update)
                activeDownloadId = null
                scope.launch(ioDispatcher) {
                    runCatching { store.targetApk(update).delete() }
                    runCatching { downloader.delete(downloader.stagingFile(update)) }
                    runCatching { store.clearPending() }
                    runCatching { store.pruneOtherVersions(keepVersionCode = null) }
                }
            }
            else -> {
                val error = result.toUpdateError() ?: UpdateError.INSTALL_FAILED
                _state.value = UpdateUiState.InstallFailed(update, error)
            }
        }
    }

    fun restorePending() {
        if (_state.value !is UpdateUiState.Idle) return
        scope.launch(ioDispatcher) {
            val pending = store.loadPending() ?: return@launch
            val update = pending.update
            val installed = installedVersion()
            if (update.versionCode <= installed.code) {
                store.clearPending()
                downloader.delete(downloader.stagingFile(update))
                _state.value = UpdateUiState.UpToDate(installed)
                return@launch
            }
            activeUpdate = update
            val target = store.targetApk(update)
            if (target.isFile) {
                val error = validator.validate(target, update, installed)
                if (error == null) {
                    store.clearPending()
                    _state.value = UpdateUiState.Ready(update)
                } else {
                    target.delete()
                    store.clearPending()
                    downloader.delete(downloader.stagingFile(update))
                    _state.value = UpdateUiState.Available(update)
                }
                return@launch
            }
            val snapshot = downloader.snapshot(pending.downloadId, update)
            if (snapshot == null) {
                store.clearPending()
                downloader.delete(downloader.stagingFile(update))
                _state.value = UpdateUiState.Available(update)
                return@launch
            }
            val gen = ++generation
            activeDownloadId = pending.downloadId
            when (snapshot.status) {
                DownloadStatus.PENDING, DownloadStatus.RUNNING -> {
                    _state.value = UpdateUiState.Downloading(
                        update = update,
                        downloadedBytes = snapshot.downloadedBytes,
                        totalBytes = snapshot.totalBytes.takeIf { it > 0L } ?: update.sizeBytes,
                    )
                    observeDownload(pending.downloadId, update, snapshot, gen)
                }
                DownloadStatus.SUCCESSFUL -> completeDownload(pending.downloadId, update, snapshot, gen)
                DownloadStatus.FAILED -> failDownload(update, gen)
            }
        }
    }

    /** Clears an informational/error state so the next check starts fresh. */
    fun clearFinishedState() {
        when (_state.value) {
            is UpdateUiState.UpToDate,
            is UpdateUiState.CheckFailed,
            is UpdateUiState.DownloadFailed,
            is UpdateUiState.ValidationFailed,
            is UpdateUiState.InstallFailed,
            is UpdateUiState.Installed,
            is UpdateUiState.Available,
            is UpdateUiState.Ready,
            is UpdateUiState.PermissionRequired,
            -> {
                if (_state.value !is UpdateUiState.Downloading &&
                    _state.value !is UpdateUiState.Verifying &&
                    _state.value !is UpdateUiState.Installing
                ) {
                    _state.value = UpdateUiState.Idle
                }
            }
            else -> Unit
        }
    }

    private suspend fun runDownload(update: UpdateRelease, gen: Long) {
        val downloadId = try {
            downloader.enqueue(update)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (downloadId == null || downloadId < 0L) {
            if (generation == gen) {
                _state.value = UpdateUiState.DownloadFailed(update, UpdateError.DOWNLOAD_FAILED)
            }
            return
        }
        activeDownloadId = downloadId
        store.savePending(PendingDownload(downloadId, update))
        if (generation != gen) return
        _state.value = UpdateUiState.Downloading(update, 0L, update.sizeBytes)

        val first = downloader.snapshot(downloadId, update)
        if (first == null) {
            failDownload(update, gen)
            return
        }
        when (first.status) {
            DownloadStatus.PENDING, DownloadStatus.RUNNING -> observeDownload(downloadId, update, first, gen)
            DownloadStatus.SUCCESSFUL -> completeDownload(downloadId, update, first, gen)
            DownloadStatus.FAILED -> failDownload(update, gen)
        }
    }

    private suspend fun observeDownload(
        downloadId: Long,
        update: UpdateRelease,
        initial: DownloadSnapshot,
        gen: Long,
    ) {
        var snapshot = initial
        while (generation == gen && currentCoroutineContext().isActive) {
            when (snapshot.status) {
                DownloadStatus.PENDING, DownloadStatus.RUNNING -> {
                    _state.value = UpdateUiState.Downloading(
                        update = update,
                        downloadedBytes = snapshot.downloadedBytes,
                        totalBytes = snapshot.totalBytes.takeIf { it > 0L } ?: update.sizeBytes,
                    )
                    delay(pollIntervalMs)
                    if (generation != gen) return
                    val next = downloader.snapshot(downloadId, update)
                    if (next == null) {
                        failDownload(update, gen)
                        return
                    }
                    snapshot = next
                }
                DownloadStatus.SUCCESSFUL -> {
                    completeDownload(downloadId, update, snapshot, gen)
                    return
                }
                DownloadStatus.FAILED -> {
                    failDownload(update, gen)
                    return
                }
            }
        }
    }

    private suspend fun completeDownload(
        downloadId: Long,
        update: UpdateRelease,
        snapshot: DownloadSnapshot,
        gen: Long,
    ) {
        if (generation != gen) return
        activeDownloadId = null
        _state.value = UpdateUiState.Verifying(update)
        store.clearPending()

        val target = store.targetApk(update)
        val staging = snapshot.localFile ?: downloader.stagingFile(update)
        val moved = withContext(ioDispatcher) {
            runCatching {
                val parent = target.parentFile
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    return@runCatching false
                }
                if (target.exists()) target.delete()
                if (!staging.isFile) return@runCatching false
                if (staging.renameTo(target)) {
                    true
                } else {
                    staging.inputStream().use { input ->
                        target.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                    }
                    staging.delete()
                    target.isFile && target.length() == update.sizeBytes
                }
            }.getOrDefault(false)
        }
        if (!moved) {
            withContext(ioDispatcher) {
                runCatching { staging.delete() }
                runCatching { target.delete() }
            }
            if (generation == gen) {
                _state.value = UpdateUiState.DownloadFailed(update, UpdateError.STORAGE_FAILED)
            }
            return
        }
        val validationError = try {
            withContext(ioDispatcher) { validator.validate(target, update, installedVersion()) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            UpdateError.APK_INVALID
        }
        if (generation != gen) return
        if (validationError != null) {
            withContext(ioDispatcher) {
                runCatching { target.delete() }
                runCatching { downloader.delete(staging) }
                runCatching { store.clearPending() }
            }
            _state.value = UpdateUiState.ValidationFailed(update, validationError)
        } else {
            withContext(ioDispatcher) { store.pruneOtherVersions(update.versionCode) }
            _state.value = UpdateUiState.Ready(update)
        }
    }

    private suspend fun failDownload(update: UpdateRelease, gen: Long) {
        val id = activeDownloadId ?: store.loadPending()?.downloadId
        withContext(ioDispatcher) {
            if (id != null) runCatching { downloader.cancel(id) }
            runCatching { downloader.delete(downloader.stagingFile(update)) }
            runCatching { store.clearPending() }
        }
        activeDownloadId = null
        if (generation == gen) {
            _state.value = UpdateUiState.DownloadFailed(update, UpdateError.DOWNLOAD_FAILED)
        }
    }
}
