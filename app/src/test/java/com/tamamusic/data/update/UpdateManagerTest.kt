package com.tamamusic.data.update

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManagerTest {

    private val installed = InstalledVersion(code = 14, name = "1.6.12")
    private val sha = "a".repeat(64)
    private val signer = "b".repeat(64)
    private val packageName = "com.tamamusic"

    private val update = UpdateRelease(
        versionCode = 15L,
        versionName = "1.6.13",
        packageName = packageName,
        apkAsset = "TamaMusic-1.6.13.apk",
        sizeBytes = 2_048L,
        sha256 = sha,
        signerSha256 = signer,
        changelog = "Perbaikan penting.",
        publishedAt = "2026-12-16T10:00:00Z",
        downloadUrl = "https://github.com/tama-technology17/TamaMusic-Android/releases/download/v1.6.13/TamaMusic-1.6.13.apk",
        htmlUrl = "https://github.com/tama-technology17/TamaMusic-Android/releases/tag/v1.6.13",
    )

    private fun releaseJson(): String {
        val metadata = buildJsonObject {
            put("versionCode", 15)
            put("versionName", "1.6.13")
            put("packageName", packageName)
            put("apkAsset", "TamaMusic-1.6.13.apk")
            put("sizeBytes", 2048)
            put("sha256", sha)
            put("signerSha256", signer)
        }.toString()
        val body = "Perbaikan penting.\n```tama-update\n$metadata\n```"
        return buildJsonObject {
            put("tag_name", "v1.6.13")
            put("name", "TamaMusic 1.6.13")
            put("body", body)
            put("published_at", "2026-12-16T10:00:00Z")
            put("html_url", "https://github.com/tama-technology17/TamaMusic-Android/releases/tag/v1.6.13")
            put(
                "assets",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("name", "TamaMusic-1.6.13.apk")
                            put("size", 2048)
                            put("browser_download_url", "https://github.com/tama-technology17/TamaMusic-Android/releases/download/v1.6.13/TamaMusic-1.6.13.apk")
                        },
                    )
                },
            )
        }.toString()
    }

    private class FakeDownloader(private val directory: File) : UpdateDownloader {
        @Volatile var enqueueId: Long? = 1L
        @Volatile var current: DownloadSnapshot =
            DownloadSnapshot(DownloadStatus.RUNNING, 50L, 2_048L)
        val enqueued = CopyOnWriteArrayList<Long>()
        val cancelled = CopyOnWriteArrayList<Long>()

        override fun enqueue(update: UpdateRelease): Long? {
            val id = enqueueId ?: return null
            enqueued += id
            return id
        }

        override fun snapshot(downloadId: Long, update: UpdateRelease): DownloadSnapshot? = current

        override fun cancel(downloadId: Long) {
            cancelled += downloadId
        }

        override fun stagingFile(update: UpdateRelease): File =
            File(directory, "TamaMusic-${update.versionCode}.apk.download")

        override fun delete(file: File) {
            file.delete()
        }
    }

    private class FakeValidator : ApkPackageValidator {
        @Volatile var nextError: UpdateError? = null
        val calls = AtomicInteger()

        override suspend fun validate(
            file: File,
            update: UpdateRelease,
            installed: InstalledVersion,
        ): UpdateError? {
            calls.incrementAndGet()
            return nextError
        }
    }

    private class FakeInstaller : ApkInstaller {
        @Volatile var canInstall = false
        @Volatile var openSettingsResult = true
        @Volatile var startError: UpdateError? = null
        val startCalls = AtomicInteger()
        val openCalls = AtomicInteger()

        override fun canRequestPackageInstalls(): Boolean = canInstall

        override fun openInstallPermissionSettings(): Boolean {
            openCalls.incrementAndGet()
            return openSettingsResult
        }

        override suspend fun startInstall(apkFile: File, update: UpdateRelease): UpdateError? {
            startCalls.incrementAndGet()
            return startError
        }
    }

    private class Harness(
        fetcher: LatestReleaseFetcher,
        private val installed: InstalledVersion,
        signers: Set<String>,
    ) {
        val directory: File = Files.createTempDirectory("tama-update-test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = FileUpdateFileStore(File(directory, "updates"))
        val downloader = FakeDownloader(File(directory, "staging"))
        val validator = FakeValidator()
        val installer = FakeInstaller()
        val manager = UpdateManager(
            repository = UpdateRepository(
                fetcher = fetcher,
                packageName = "com.tamamusic",
                installedVersion = { installed },
                installedSignerDigests = { signers },
                retryDelayMs = 1L,
                sleep = {},
            ),
            downloader = downloader,
            validator = validator,
            installer = installer,
            store = store,
            installedVersion = { installed },
            scope = scope,
            ioDispatcher = Dispatchers.IO,
            pollIntervalMs = 5L,
        )

        fun close() {
            scope.cancel()
            directory.deleteRecursively()
        }
    }

    private fun harness(fetcher: LatestReleaseFetcher): Harness = Harness(
        fetcher = fetcher,
        installed = installed,
        signers = setOf(signer),
    )

    private suspend fun awaitState(
        manager: UpdateManager,
        timeoutMs: Long = 2_000L,
        predicate: (UpdateUiState) -> Boolean,
    ): UpdateUiState = withTimeout(timeoutMs) {
        manager.state.first(predicate)
    }

    private suspend fun waitUntil(timeoutMs: Long = 2_000L, condition: suspend () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!condition()) delay(5)
        }
    }

    @Test
    fun checkReturnsAvailableRelease() = runBlocking {
        val h = harness(LatestReleaseFetcher { ReleaseFetchResult.Success(releaseJson()) })
        try {
            h.manager.checkForUpdates()
            val state = awaitState(h.manager) { it is UpdateUiState.Available } as UpdateUiState.Available
            assertEquals(update, state.update)
        } finally {
            h.close()
        }
    }

    @Test
    fun checkReturnsUpToDateWhenNoNewerVersion() = runBlocking {
        val h = Harness(
            fetcher = LatestReleaseFetcher { ReleaseFetchResult.Success(releaseJson()) },
            installed = InstalledVersion(15, "1.6.13"),
            signers = setOf(signer),
        )
        try {
            h.manager.checkForUpdates()
            val state = awaitState(h.manager) { it is UpdateUiState.UpToDate } as UpdateUiState.UpToDate
            assertEquals(InstalledVersion(15, "1.6.13"), state.current)
        } finally {
            h.close()
        }
    }

    @Test
    fun checkFailureIsReported() = runBlocking {
        val h = harness(LatestReleaseFetcher { ReleaseFetchResult.NotFound })
        try {
            h.manager.checkForUpdates()
            val state = awaitState(h.manager) { it is UpdateUiState.CheckFailed } as UpdateUiState.CheckFailed
            assertEquals(UpdateError.NO_RELEASES, state.error)
        } finally {
            h.close()
        }
    }

    @Test
    fun existingValidatedApkIsReusedOnCheck() = runBlocking {
        val h = harness(LatestReleaseFetcher { ReleaseFetchResult.Success(releaseJson()) })
        try {
            val target = h.store.targetApk(update)
            target.parentFile?.mkdirs()
            target.writeBytes(ByteArray(2_048))
            h.manager.checkForUpdates()
            awaitState(h.manager) { it is UpdateUiState.Ready }
            assertTrue(h.downloader.enqueued.isEmpty())
            assertTrue(h.validator.calls.get() >= 1)
        } finally {
            h.close()
        }
    }

    @Test
    fun downloadProgressThenReady() = runBlocking {
        val h = Harness(
            fetcher = LatestReleaseFetcher { ReleaseFetchResult.Success(releaseJson()) },
            installed = installed,
            signers = setOf(signer),
        )
        try {
            h.manager.checkForUpdates()
            awaitState(h.manager) { it is UpdateUiState.Available }

            h.manager.startDownload()
            val progress = awaitState(h.manager) {
                it is UpdateUiState.Downloading && it.downloadedBytes == 50L
            } as UpdateUiState.Downloading
            assertEquals(2_048L, progress.totalBytes)

            val staging = h.downloader.stagingFile(update).apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(2_048))
            }
            h.downloader.current = DownloadSnapshot(DownloadStatus.SUCCESSFUL, 2_048L, 2_048L, staging)

            awaitState(h.manager) { it is UpdateUiState.Ready }
            assertTrue(h.store.targetApk(update).isFile)
            assertFalse(staging.exists())
            assertNull(h.store.loadPending())
            assertEquals(1, h.validator.calls.get())
        } finally {
            h.close()
        }
    }

    @Test
    fun downloadFailureReportsErrorAndCleansPending() = runBlocking {
        val h = Harness(
            fetcher = LatestReleaseFetcher { ReleaseFetchResult.Success(releaseJson()) },
            installed = installed,
            signers = setOf(signer),
        )
        try {
            h.manager.checkForUpdates()
            awaitState(h.manager) { it is UpdateUiState.Available }
            h.downloader.current = DownloadSnapshot(DownloadStatus.FAILED, 10L, 2_048L)
            h.manager.startDownload()
            val failed = awaitState(h.manager) { it is UpdateUiState.DownloadFailed } as UpdateUiState.DownloadFailed
            assertEquals(UpdateError.DOWNLOAD_FAILED, failed.error)
            waitUntil {
                h.downloader.cancelled.contains(1L) && h.store.loadPending() == null
            }
        } finally {
            h.close()
        }
    }

    @Test
    fun validationFailureDeletesDownloadedApk() = runBlocking {
        val h = Harness(
            fetcher = LatestReleaseFetcher { ReleaseFetchResult.Success(releaseJson()) },
            installed = installed,
            signers = setOf(signer),
        )
        try {
            h.manager.checkForUpdates()
            awaitState(h.manager) { it is UpdateUiState.Available }
            val staging = h.downloader.stagingFile(update).apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(2_048))
            }
            h.downloader.current = DownloadSnapshot(DownloadStatus.SUCCESSFUL, 2_048L, 2_048L, staging)
            h.validator.nextError = UpdateError.CHECKSUM_MISMATCH

            h.manager.startDownload()
            val failed = awaitState(h.manager) { it is UpdateUiState.ValidationFailed } as UpdateUiState.ValidationFailed
            assertEquals(UpdateError.CHECKSUM_MISMATCH, failed.error)
            waitUntil {
                !staging.exists() && !h.store.targetApk(update).exists() && h.store.loadPending() == null
            }
        } finally {
            h.close()
        }
    }

    @Test
    fun cancelDownloadStopsWorkerAndCleansStaging() = runBlocking {
        val h = Harness(
            fetcher = LatestReleaseFetcher { ReleaseFetchResult.Success(releaseJson()) },
            installed = installed,
            signers = setOf(signer),
        )
        try {
            h.manager.checkForUpdates()
            awaitState(h.manager) { it is UpdateUiState.Available }
            h.downloader.current = DownloadSnapshot(DownloadStatus.RUNNING, 50L, 2_048L)
            h.manager.startDownload()
            awaitState(h.manager) { it is UpdateUiState.Downloading }
            val staging = h.downloader.stagingFile(update).apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(10))
            }

            h.manager.cancelDownload()
            val cancelled = h.manager.state.value as UpdateUiState.DownloadFailed
            assertEquals(UpdateError.CANCELLED, cancelled.error)
            waitUntil {
                h.downloader.cancelled.contains(1L) && !staging.exists() && h.store.loadPending() == null
            }
            delay(30)
            assertEquals(UpdateUiState.DownloadFailed(update, UpdateError.CANCELLED), h.manager.state.value)
            assertFalse(h.store.targetApk(update).exists())
        } finally {
            h.close()
        }
    }

    @Test
    fun installRequestsPermissionThenResumesAndReportsSuccess() = runBlocking {
        val h = Harness(
            fetcher = LatestReleaseFetcher { ReleaseFetchResult.Success(releaseJson()) },
            installed = installed,
            signers = setOf(signer),
        )
        try {
            h.manager.checkForUpdates()
            awaitState(h.manager) { it is UpdateUiState.Available }
            val staging = h.downloader.stagingFile(update).apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(2_048))
            }
            h.downloader.current = DownloadSnapshot(DownloadStatus.SUCCESSFUL, 2_048L, 2_048L, staging)
            h.manager.startDownload()
            awaitState(h.manager) { it is UpdateUiState.Ready }

            h.installer.canInstall = false
            h.manager.install()
            awaitState(h.manager) { it is UpdateUiState.PermissionRequired }
            assertEquals(0, h.installer.startCalls.get())

            assertTrue(h.manager.requestInstallPermission())
            assertEquals(1, h.installer.openCalls.get())

            h.installer.canInstall = true
            h.manager.onResume()
            awaitState(h.manager) { it is UpdateUiState.Installing }
            assertEquals(1, h.installer.startCalls.get())

            h.manager.onInstallResult(InstallResult.SUCCESS)
            assertTrue(h.manager.state.value is UpdateUiState.Installed)
            waitUntil { !h.store.targetApk(update).exists() }
        } finally {
            h.close()
        }
    }

    @Test
    fun installFailureKeepsApkForRetry() = runBlocking {
        val h = Harness(
            fetcher = LatestReleaseFetcher { ReleaseFetchResult.Success(releaseJson()) },
            installed = installed,
            signers = setOf(signer),
        )
        try {
            h.manager.checkForUpdates()
            awaitState(h.manager) { it is UpdateUiState.Available }
            val staging = h.downloader.stagingFile(update).apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(2_048))
            }
            h.downloader.current = DownloadSnapshot(DownloadStatus.SUCCESSFUL, 2_048L, 2_048L, staging)
            h.manager.startDownload()
            awaitState(h.manager) { it is UpdateUiState.Ready }

            h.installer.canInstall = true
            h.installer.startError = UpdateError.INSTALL_CONFLICT
            h.manager.install()
            val failed = awaitState(h.manager) { it is UpdateUiState.InstallFailed } as UpdateUiState.InstallFailed
            assertEquals(UpdateError.INSTALL_CONFLICT, failed.error)
            assertTrue(h.store.targetApk(update).isFile)

            h.installer.startError = null
            h.manager.install()
            awaitState(h.manager) { it is UpdateUiState.Installing }
            assertEquals(2, h.installer.startCalls.get())

            h.manager.onInstallResult(InstallResult.CANCELLED)
            val cancelled = h.manager.state.value as UpdateUiState.InstallFailed
            assertEquals(UpdateError.CANCELLED, cancelled.error)
        } finally {
            h.close()
        }
    }

    @Test
    fun revalidationBeforeInstallRejectsChangedApk() = runBlocking {
        val h = Harness(
            fetcher = LatestReleaseFetcher { ReleaseFetchResult.Success(releaseJson()) },
            installed = installed,
            signers = setOf(signer),
        )
        try {
            h.manager.checkForUpdates()
            awaitState(h.manager) { it is UpdateUiState.Available }
            val staging = h.downloader.stagingFile(update).apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(2_048))
            }
            h.downloader.current = DownloadSnapshot(DownloadStatus.SUCCESSFUL, 2_048L, 2_048L, staging)
            h.manager.startDownload()
            awaitState(h.manager) { it is UpdateUiState.Ready }

            h.validator.nextError = UpdateError.SIGNATURE_MISMATCH
            h.installer.canInstall = true
            h.manager.install()
            val failed = awaitState(h.manager) { it is UpdateUiState.ValidationFailed } as UpdateUiState.ValidationFailed
            assertEquals(UpdateError.SIGNATURE_MISMATCH, failed.error)
            assertEquals(0, h.installer.startCalls.get())
            assertFalse(h.store.targetApk(update).exists())
        } finally {
            h.close()
        }
    }

    @Test
    fun restorePendingResumesRunningDownload() = runBlocking {
        val h = Harness(
            fetcher = LatestReleaseFetcher { ReleaseFetchResult.Success(releaseJson()) },
            installed = installed,
            signers = setOf(signer),
        )
        try {
            h.store.savePending(PendingDownload(42L, update))
            h.downloader.current = DownloadSnapshot(DownloadStatus.RUNNING, 10L, 2_048L)
            h.manager.restorePending()
            awaitState(h.manager) {
                it is UpdateUiState.Downloading && it.downloadedBytes == 10L
            }
            val staging = h.downloader.stagingFile(update).apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(2_048))
            }
            h.downloader.current = DownloadSnapshot(DownloadStatus.SUCCESSFUL, 2_048L, 2_048L, staging)
            awaitState(h.manager) { it is UpdateUiState.Ready }
            assertTrue(h.downloader.enqueued.isEmpty())
            assertTrue(h.store.targetApk(update).isFile)
            assertNull(h.store.loadPending())
        } finally {
            h.close()
        }
    }

    @Test
    fun androidInstallStatusCodesMapToResults() {
        assertEquals(InstallResult.PENDING_USER_ACTION, mapInstallStatus(-1))
        assertEquals(InstallResult.SUCCESS, mapInstallStatus(0))
        assertEquals(InstallResult.FAILED, mapInstallStatus(1))
        assertEquals(InstallResult.BLOCKED, mapInstallStatus(2))
        assertEquals(InstallResult.CANCELLED, mapInstallStatus(3))
        assertEquals(InstallResult.INVALID, mapInstallStatus(4))
        assertEquals(InstallResult.CONFLICT, mapInstallStatus(5))
        assertEquals(InstallResult.STORAGE, mapInstallStatus(6))
        assertEquals(InstallResult.INCOMPATIBLE, mapInstallStatus(7))
        assertEquals(InstallResult.TIMEOUT, mapInstallStatus(8))
        assertEquals(InstallResult.FAILED, mapInstallStatus(99))
    }
}
