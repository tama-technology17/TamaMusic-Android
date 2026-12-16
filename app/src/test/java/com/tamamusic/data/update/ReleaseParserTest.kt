package com.tamamusic.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseParserTest {

    private val installed = InstalledVersion(code = 14, name = "1.6.12")
    private val sha = "a".repeat(64)
    private val signer = "b".repeat(64)

    private fun metadata(
        versionCode: Long = 15,
        versionName: String = "1.6.13",
        packageName: String = "com.tamamusic",
        apkAsset: String = "TamaMusic-1.6.13.apk",
        sizeBytes: Long = 4_643_978L,
        sha256: String = sha,
        signerSha256: String = signer,
    ): String = """
        {
          "versionCode": $versionCode,
          "versionName": "$versionName",
          "packageName": "$packageName",
          "apkAsset": "$apkAsset",
          "sizeBytes": $sizeBytes,
          "sha256": "$sha256",
          "signerSha256": "$signerSha256"
        }
    """.trimIndent()

    private fun releaseJson(
        body: String = "Perbaikan penting.\n\n```tama-update\n${metadata()}\n```",
        assetName: String = "TamaMusic-1.6.13.apk",
        assetSize: Long = 4_643_978L,
        digest: String? = "sha256:$sha",
        downloadUrl: String = "https://github.com/tama-technology17/TamaMusic-Android/releases/download/v1.6.13/TamaMusic-1.6.13.apk",
        publishedAt: String = "2026-12-16T10:00:00Z",
        includeAsset: Boolean = true,
    ): String {
        val asset = if (includeAsset) {
            """
            {
              "name": "$assetName",
              "size": $assetSize,
              "browser_download_url": "$downloadUrl"${if (digest != null) ",\n\"digest\": \"$digest\"" else ""}
            }
            """.trimIndent()
        } else {
            ""
        }
        return """
            {
              "tag_name": "v1.6.13",
              "name": "TamaMusic 1.6.13",
              "body": ${jsonString(body)},
              "published_at": "$publishedAt",
              "html_url": "https://github.com/tama-technology17/TamaMusic-Android/releases/tag/v1.6.13",
              "assets": [$asset]
            }
        """.trimIndent()
    }

    private fun jsonString(value: String): String =
        "\"" + value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n") + "\""

    @Test
    fun parsesMetadataBlockAndStripsItFromChangelog() {
        val result = ReleaseParser.parseLatestRelease(releaseJson(), installed, "com.tamamusic")

        val update = (result as UpdateCheckResult.Available).update
        assertEquals(15L, update.versionCode)
        assertEquals("1.6.13", update.versionName)
        assertEquals("com.tamamusic", update.packageName)
        assertEquals("TamaMusic-1.6.13.apk", update.apkAsset)
        assertEquals(4_643_978L, update.sizeBytes)
        assertEquals(sha, update.sha256)
        assertEquals(signer, update.signerSha256)
        assertEquals("Perbaikan penting.", update.changelog)
        assertEquals("2026-12-16T10:00:00Z", update.publishedAt)
        assertEquals("https://github.com/tama-technology17/TamaMusic-Android/releases/tag/v1.6.13", update.htmlUrl)
        assertTrue(update.downloadUrl.endsWith("TamaMusic-1.6.13.apk"))
    }

    @Test
    fun equalOrLowerVersionCodeIsUpToDate() {
        val equal = ReleaseParser.parseLatestRelease(
            releaseJson(body = "```tama-update\n${metadata(versionCode = 14)}\n```"),
            installed,
            "com.tamamusic",
        )
        assertEquals(UpdateCheckResult.UpToDate(installed), equal)

        val lower = ReleaseParser.parseLatestRelease(
            releaseJson(body = "```tama-update\n${metadata(versionCode = 13)}\n```"),
            installed,
            "com.tamamusic",
        )
        assertEquals(UpdateCheckResult.UpToDate(installed), lower)
    }

    @Test
    fun tagNameIsNeverUsedAsVersion() {
        val json = releaseJson().replace("v1.6.13", "v99.0.0").replace(
            metadata(),
            metadata(versionCode = 15),
        )
        val result = ReleaseParser.parseLatestRelease(json, installed, "com.tamamusic")
        assertEquals(15L, (result as UpdateCheckResult.Available).update.versionCode)
    }

    @Test
    fun missingMetadataBlockIsInvalid() {
        val result = ReleaseParser.parseLatestRelease(
            releaseJson(body = "Hanya changelog tanpa metadata."),
            installed,
            "com.tamamusic",
        )
        assertEquals(UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE), result)
    }

    @Test
    fun multipleMetadataBlocksAreInvalid() {
        val body = "```tama-update\n${metadata()}\n```\n\n```tama-update\n${metadata()}\n```"
        val result = ReleaseParser.parseLatestRelease(releaseJson(body = body), installed, "com.tamamusic")
        assertEquals(UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE), result)
    }

    @Test
    fun malformedMetadataJsonIsInvalid() {
        val result = ReleaseParser.parseLatestRelease(
            releaseJson(body = "```tama-update\n{not-json\n```"),
            installed,
            "com.tamamusic",
        )
        assertEquals(UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE), result)
    }

    @Test
    fun wrongPackageNameIsRejected() {
        val result = ReleaseParser.parseLatestRelease(
            releaseJson(body = "```tama-update\n${metadata(packageName = "com.other.app")}\n```"),
            installed,
            "com.tamamusic",
        )
        assertEquals(UpdateCheckResult.Failed(UpdateError.PACKAGE_MISMATCH), result)
    }

    @Test
    fun missingApkAssetIsRejected() {
        val result = ReleaseParser.parseLatestRelease(
            releaseJson(includeAsset = false),
            installed,
            "com.tamamusic",
        )
        assertEquals(UpdateCheckResult.Failed(UpdateError.APK_MISSING), result)
    }

    @Test
    fun assetSizeMismatchIsRejected() {
        val result = ReleaseParser.parseLatestRelease(
            releaseJson(assetSize = 100L),
            installed,
            "com.tamamusic",
        )
        assertEquals(UpdateCheckResult.Failed(UpdateError.SIZE_MISMATCH), result)
    }

    @Test
    fun assetDigestMismatchIsRejected() {
        val result = ReleaseParser.parseLatestRelease(
            releaseJson(digest = "sha256:" + "c".repeat(64)),
            installed,
            "com.tamamusic",
        )
        assertEquals(UpdateCheckResult.Failed(UpdateError.CHECKSUM_MISMATCH), result)
    }

    @Test
    fun absentAssetDigestIsAcceptedWhenMetadataChecksumExists() {
        val result = ReleaseParser.parseLatestRelease(releaseJson(digest = null), installed, "com.tamamusic")
        assertTrue(result is UpdateCheckResult.Available)
    }

    @Test
    fun invalidChecksumFormatIsRejected() {
        val result = ReleaseParser.parseLatestRelease(
            releaseJson(body = "```tama-update\n${metadata(sha256 = "xyz")}\n```", digest = null),
            installed,
            "com.tamamusic",
        )
        assertEquals(UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE), result)
    }

    @Test
    fun nonHttpsOrUntrustedDownloadHostIsRejected() {
        val http = ReleaseParser.parseLatestRelease(
            releaseJson(downloadUrl = "http://github.com/org/repo/releases/download/v1/app.apk"),
            installed,
            "com.tamamusic",
        )
        assertEquals(UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE), http)

        val evil = ReleaseParser.parseLatestRelease(
            releaseJson(downloadUrl = "https://evil.example/app.apk"),
            installed,
            "com.tamamusic",
        )
        assertEquals(UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE), evil)
    }

    @Test
    fun malformedRootJsonIsInvalid() {
        val result = ReleaseParser.parseLatestRelease("not json", installed, "com.tamamusic")
        assertEquals(UpdateCheckResult.Failed(UpdateError.INVALID_RELEASE), result)
        assertNull((result as UpdateCheckResult.Failed).error.takeIf { it == UpdateError.NO_CONNECTION })
    }
}
