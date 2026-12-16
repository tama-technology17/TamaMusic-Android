package com.tamamusic.data.update

import java.io.File

/**
 * App-internal storage for update artifacts. Staged APKs live under
 * `filesDir/updates`, never shared external storage.
 */
class FileUpdateFileStore(private val directory: File) {
    private val pendingFile: File
        get() = File(directory, "pending.json")

    fun targetApk(update: UpdateRelease): File =
        File(directory, "TamaMusic-${update.versionCode}.apk")

    fun loadPending(): PendingDownload? {
        val file = pendingFile
        if (!file.isFile) return null
        return runCatching { PendingDownloadCodec.decode(file.readText()) }.getOrNull()
    }

    fun savePending(pending: PendingDownload) {
        if (!directory.exists() && !directory.mkdirs()) return
        val temp = File(directory, "pending.json.tmp")
        runCatching {
            temp.writeText(PendingDownloadCodec.encode(pending))
            if (pendingFile.exists()) pendingFile.delete()
            if (!temp.renameTo(pendingFile)) {
                pendingFile.writeText(temp.readText())
                temp.delete()
            }
        }.onFailure { temp.delete() }
    }

    fun clearPending() {
        runCatching { pendingFile.delete() }
    }

    /** Deletes APK files left behind by older releases. */
    fun pruneOtherVersions(keepVersionCode: Long?) {
        val keepName = keepVersionCode?.let { "TamaMusic-$it.apk" }
        runCatching {
            directory.listFiles()?.forEach { file ->
                if (file.isFile && file.name.startsWith("TamaMusic-") &&
                    file.name.endsWith(".apk") && file.name != keepName
                ) {
                    file.delete()
                }
            }
        }
    }
}
