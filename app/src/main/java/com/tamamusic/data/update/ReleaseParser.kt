package com.tamamusic.data.update

import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Parses the public GitHub Releases `latest` payload. The explicit
 * `versionCode` lives in a fenced `tama-update` JSON block inside the release
 * body; the tag name is never interpreted as a version.
 */
object ReleaseParser {
    private val metadataBlock = Regex(
        """```tama-update[ \t]*\r?\n(.*?)\r?\n```""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val sha256Pattern = Regex("^[0-9a-fA-F]{64}$")
    private const val CHECKSUM_PREFIX = "sha256:"

    fun parseLatestRelease(
        json: String,
        installed: InstalledVersion,
        packageName: String,
    ): UpdateCheckResult {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject
            ?: return UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE)
        val body = root.stringOrNull("body").orEmpty()
        val blocks = metadataBlock.findAll(body).toList()
        if (blocks.size != 1) return UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE)

        val metadata = runCatching { Json.parseToJsonElement(blocks[0].groupValues[1].trim()) }
            .getOrNull() as? JsonObject
            ?: return UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE)

        val versionCode = metadata.longOrNull("versionCode")?.takeIf { it > 0L }
            ?: return UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE)
        val versionName = metadata.stringOrNull("versionName")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE)
        val metadataPackage = metadata.stringOrNull("packageName")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE)
        if (metadataPackage != packageName) {
            return UpdateCheckResult.Failed(UpdateError.PACKAGE_MISMATCH)
        }
        val apkAsset = metadata.stringOrNull("apkAsset")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE)
        val sizeBytes = metadata.longOrNull("sizeBytes")?.takeIf { it > 0L }
            ?: return UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE)
        val sha256 = metadata.stringOrNull("sha256")
            ?.takeIf { sha256Pattern.matches(it) }
            ?.lowercase()
            ?: return UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE)
        val signerSha256 = metadata.stringOrNull("signerSha256")
            ?.takeIf { sha256Pattern.matches(it) }
            ?.lowercase()
            ?: return UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE)

        val assets = (root["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val asset = assets.firstOrNull { it.stringOrNull("name") == apkAsset }
            ?: return UpdateCheckResult.Failed(UpdateError.APK_MISSING)
        val assetSize = asset.longOrNull("size")
        if (assetSize != null && assetSize > 0L && assetSize != sizeBytes) {
            return UpdateCheckResult.Failed(UpdateError.SIZE_MISMATCH)
        }
        val downloadUrl = asset.stringOrNull("browser_download_url")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return UpdateCheckResult.Failed(UpdateError.APK_MISSING)
        if (!isTrustedGithubHttpsUrl(downloadUrl)) {
            return UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE)
        }
        val assetDigest = asset.stringOrNull("digest")?.trim()?.takeIf { it.isNotEmpty() }
        if (assetDigest != null) {
            if (!assetDigest.startsWith(CHECKSUM_PREFIX, ignoreCase = true)) {
                return UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE)
            }
            val digestHex = assetDigest.substring(CHECKSUM_PREFIX.length).trim().lowercase()
            if (!sha256Pattern.matches(digestHex)) {
                return UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE)
            }
            if (digestHex != sha256) {
                return UpdateCheckResult.Failed(UpdateError.CHECKSUM_MISMATCH)
            }
        }

        if (versionCode <= installed.code) return UpdateCheckResult.UpToDate(installed)

        val update = UpdateRelease(
            versionCode = versionCode,
            versionName = versionName,
            packageName = metadataPackage,
            apkAsset = apkAsset,
            sizeBytes = sizeBytes,
            sha256 = sha256,
            signerSha256 = signerSha256,
            changelog = body.removeRange(blocks[0].range).trim(),
            publishedAt = root.stringOrNull("published_at"),
            downloadUrl = downloadUrl,
            htmlUrl = root.stringOrNull("html_url"),
        )
        return UpdateCheckResult.Available(update)
    }

    private fun isTrustedGithubHttpsUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase() ?: return false
        return host == "github.com" ||
            host == "api.github.com" ||
            host.endsWith(".githubusercontent.com")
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
