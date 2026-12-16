package com.tamamusic.data.update

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import java.io.File

enum class DownloadStatus {
    PENDING,
    RUNNING,
    SUCCESSFUL,
    FAILED,
}

data class DownloadSnapshot(
    val status: DownloadStatus,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val localFile: File? = null,
)

interface UpdateDownloader {
    fun enqueue(update: UpdateRelease): Long?
    fun snapshot(downloadId: Long, update: UpdateRelease): DownloadSnapshot?
    fun cancel(downloadId: Long)
    fun stagingFile(update: UpdateRelease): File
    fun delete(file: File)
}

/**
 * Uses Android's DownloadManager so the APK download survives the app being
 * backgrounded. Files stage in the app-specific external downloads directory
 * (no storage permission) and are moved to internal storage before install.
 */
class AndroidUpdateDownloader(context: Context) : UpdateDownloader {
    private val appContext = context.applicationContext
    private val downloadManager =
        appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    override fun enqueue(update: UpdateRelease): Long? {
        val staging = stagingFile(update)
        val parent = staging.parentFile
        if (parent == null || !parent.exists() && !parent.mkdirs()) return null
        runCatching { if (staging.exists()) staging.delete() }
        return runCatching {
            val request = DownloadManager.Request(Uri.parse(update.downloadUrl))
                .setMimeType("application/vnd.android.package-archive")
                .setTitle("TamaMusic ${update.versionName}")
                .setDescription("Mengunduh pembaruan TamaMusic")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalFilesDir(
                    appContext,
                    Environment.DIRECTORY_DOWNLOADS,
                    staging.name,
                )
            downloadManager.enqueue(request).takeIf { it >= 0L }
        }.getOrNull()
    }

    override fun snapshot(downloadId: Long, update: UpdateRelease): DownloadSnapshot? {
        val cursor = runCatching {
            downloadManager.query(DownloadManager.Query().setFilterById(downloadId))
        }.getOrNull() ?: return null
        return cursor.use {
            if (!it.moveToFirst()) return null
            val statusIndex = it.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val downloadedIndex = it.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val totalIndex = it.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val localUriIndex = it.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
            val status = if (statusIndex >= 0 && !it.isNull(statusIndex)) {
                when (it.getInt(statusIndex)) {
                    DownloadManager.STATUS_PENDING, DownloadManager.STATUS_PAUSED -> DownloadStatus.PENDING
                    DownloadManager.STATUS_RUNNING -> DownloadStatus.RUNNING
                    DownloadManager.STATUS_SUCCESSFUL -> DownloadStatus.SUCCESSFUL
                    else -> DownloadStatus.FAILED
                }
            } else {
                DownloadStatus.FAILED
            }
            val downloaded = if (downloadedIndex >= 0 && !it.isNull(downloadedIndex)) {
                it.getLong(downloadedIndex).coerceAtLeast(0L)
            } else {
                0L
            }
            val total = if (totalIndex >= 0 && !it.isNull(totalIndex)) {
                it.getLong(totalIndex).takeIf { value -> value > 0L } ?: update.sizeBytes
            } else {
                update.sizeBytes
            }
            val localFile = if (localUriIndex >= 0 && !it.isNull(localUriIndex)) {
                it.getString(localUriIndex)
                    ?.let { uri -> runCatching { Uri.parse(uri).path }.getOrNull() }
                    ?.let(::File)
            } else {
                null
            }
            DownloadSnapshot(
                status = status,
                downloadedBytes = downloaded,
                totalBytes = total,
                localFile = localFile ?: stagingFile(update),
            )
        }
    }

    override fun cancel(downloadId: Long) {
        runCatching { downloadManager.remove(downloadId) }
    }

    override fun stagingFile(update: UpdateRelease): File {
        val directory = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(appContext.filesDir, "update-staging").also { it.mkdirs() }
        return File(directory, stagingName(update))
    }

    override fun delete(file: File) {
        runCatching {
            if (file.exists()) file.delete()
            val part = File(file.parentFile, "${file.name}.part")
            if (part.exists()) part.delete()
        }
    }

    private fun stagingName(update: UpdateRelease): String =
        "TamaMusic-${update.versionCode}.apk.download"
}
