package com.tamamusic.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingDownloadCodecTest {

    private val update = UpdateRelease(
        versionCode = 15L,
        versionName = "1.6.13",
        packageName = "com.tamamusic",
        apkAsset = "TamaMusic-1.6.13.apk",
        sizeBytes = 4_643_978L,
        sha256 = "a".repeat(64),
        signerSha256 = "b".repeat(64),
        changelog = "Perbaikan\n- item",
        publishedAt = "2026-12-16T10:00:00Z",
        downloadUrl = "https://github.com/tama-technology17/TamaMusic-Android/releases/download/v1.6.13/TamaMusic-1.6.13.apk",
        htmlUrl = "https://github.com/tama-technology17/TamaMusic-Android/releases/tag/v1.6.13",
    )

    @Test
    fun roundTripPreservesPendingDownload() {
        val pending = PendingDownload(downloadId = 42L, update = update)
        val decoded = PendingDownloadCodec.decode(PendingDownloadCodec.encode(pending))
        assertEquals(pending, decoded)
    }

    @Test
    fun nullOptionalFieldsRoundTrip() {
        val pending = PendingDownload(7L, update.copy(publishedAt = null, htmlUrl = null, changelog = ""))
        assertEquals(pending, PendingDownloadCodec.decode(PendingDownloadCodec.encode(pending)))
    }

    @Test
    fun malformedPayloadReturnsNull() {
        assertNull(PendingDownloadCodec.decode("not-json"))
        assertNull(PendingDownloadCodec.decode("{}"))
        assertNull(PendingDownloadCodec.decode("""{"downloadId": 1}"""))
        assertNull(PendingDownloadCodec.decode("""{"downloadId": "x", "update": {}}"""))
    }
}
