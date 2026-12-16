package com.tamamusic.data.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A DownloadManager job that must be reattached after process death. */
data class PendingDownload(
    val downloadId: Long,
    val update: UpdateRelease,
)

/** Minimal JSON codec for pending download state stored in app-internal storage. */
object PendingDownloadCodec {
    private const val VERSION = 1

    fun encode(pending: PendingDownload): String = buildJsonObject {
        put("version", VERSION)
        put("downloadId", pending.downloadId)
        put("update", updateToJson(pending.update))
    }.toString()

    fun decode(raw: String?): PendingDownload? {
        if (raw.isNullOrBlank()) return null
        val root = runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonObject ?: return null
        val downloadId = root.longOrNull("downloadId")?.takeIf { it >= 0L } ?: return null
        val update = root["update"] as? JsonObject ?: return null
        val parsed = updateFromJson(update) ?: return null
        return PendingDownload(downloadId = downloadId, update = parsed)
    }

    private fun updateToJson(update: UpdateRelease): JsonObject = buildJsonObject {
        put("versionCode", update.versionCode)
        put("versionName", update.versionName)
        put("packageName", update.packageName)
        put("apkAsset", update.apkAsset)
        put("sizeBytes", update.sizeBytes)
        put("sha256", update.sha256)
        put("signerSha256", update.signerSha256)
        put("changelog", update.changelog)
        update.publishedAt?.let { put("publishedAt", it) }
        put("downloadUrl", update.downloadUrl)
        update.htmlUrl?.let { put("htmlUrl", it) }
    }

    private fun updateFromJson(json: JsonObject): UpdateRelease? {
        val versionCode = json.longOrNull("versionCode")?.takeIf { it > 0L } ?: return null
        val versionName = json.stringOrNull("versionName")?.takeIf { it.isNotBlank() } ?: return null
        val packageName = json.stringOrNull("packageName")?.takeIf { it.isNotBlank() } ?: return null
        val apkAsset = json.stringOrNull("apkAsset")?.takeIf { it.isNotBlank() } ?: return null
        val sizeBytes = json.longOrNull("sizeBytes")?.takeIf { it > 0L } ?: return null
        val sha256 = json.stringOrNull("sha256")?.takeIf { it.length == 64 } ?: return null
        val signerSha256 = json.stringOrNull("signerSha256")?.takeIf { it.length == 64 } ?: return null
        val changelog = json.stringOrNull("changelog") ?: return null
        val downloadUrl = json.stringOrNull("downloadUrl")?.takeIf { it.isNotBlank() } ?: return null
        return UpdateRelease(
            versionCode = versionCode,
            versionName = versionName,
            packageName = packageName,
            apkAsset = apkAsset,
            sizeBytes = sizeBytes,
            sha256 = sha256,
            signerSha256 = signerSha256,
            changelog = changelog,
            publishedAt = json.stringOrNull("publishedAt"),
            downloadUrl = downloadUrl,
            htmlUrl = json.stringOrNull("htmlUrl"),
        )
    }

    private fun JsonObject.stringOrNull(name: String): String? {
        val primitive = this[name] as? JsonPrimitive ?: return null
        return if (primitive.isString) primitive.content else null
    }

    private fun JsonObject.longOrNull(name: String): Long? {
        val primitive = this[name] as? JsonPrimitive ?: return null
        if (primitive.isString) return null
        return primitive.content.toLongOrNull()
    }
}
