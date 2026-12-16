package com.tamamusic.data.update

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRepositoryTest {

    private val installed = InstalledVersion(code = 14, name = "1.6.12")
    private val sha = "a".repeat(64)
    private val signer = "b".repeat(64)

    private val metadata = """
        {
          "versionCode": 15,
          "versionName": "1.6.13",
          "packageName": "com.tamamusic",
          "apkAsset": "TamaMusic-1.6.13.apk",
          "sizeBytes": 4643978,
          "sha256": "$sha",
          "signerSha256": "$signer"
        }
    """.trimIndent()

    private val escapedBody = "Perbaikan.\\n```tama-update\\n" +
        metadata.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") +
        "\\n```"

    private val releaseJson = """
        {
          "tag_name": "v1.6.13",
          "name": "TamaMusic 1.6.13",
          "body": "$escapedBody",
          "published_at": "2026-12-16T10:00:00Z",
          "html_url": "https://github.com/tama-technology17/TamaMusic-Android/releases/tag/v1.6.13",
          "assets": [
            {
              "name": "TamaMusic-1.6.13.apk",
              "size": 4643978,
              "browser_download_url": "https://github.com/tama-technology17/TamaMusic-Android/releases/download/v1.6.13/TamaMusic-1.6.13.apk",
              "digest": "sha256:$sha"
            }
          ]
        }
    """.trimIndent()

    private fun repository(
        results: List<ReleaseFetchResult>,
        signers: Set<String> = setOf(signer),
        sleeps: MutableList<Long> = mutableListOf(),
        current: InstalledVersion = installed,
    ): UpdateRepository {
        val remaining = ArrayDeque(results)
        return UpdateRepository(
            fetcher = LatestReleaseFetcher { remaining.removeFirst() },
            packageName = "com.tamamusic",
            installedVersion = { current },
            installedSignerDigests = { signers },
            retryDelayMs = 700L,
            sleep = { sleeps += it },
        )
    }

    @Test
    fun availableUpdateIsReturnedFromSuccessfulFetch() = runBlocking {
        val result = repository(listOf(ReleaseFetchResult.Success(releaseJson))).check()
        val update = (result as UpdateCheckResult.Available).update
        assertEquals(15L, update.versionCode)
        assertEquals("1.6.13", update.versionName)
    }

    @Test
    fun networkFailureIsRetriedOnceThenSucceeds() = runBlocking {
        val sleeps = mutableListOf<Long>()
        val result = repository(
            listOf(ReleaseFetchResult.NetworkError(timedOut = false), ReleaseFetchResult.Success(releaseJson)),
            sleeps = sleeps,
        ).check()
        assertTrue(result is UpdateCheckResult.Available)
        assertEquals(listOf(700L), sleeps)
    }

    @Test
    fun timeoutRetriedOnceThenReportsTimeout() = runBlocking {
        val sleeps = mutableListOf<Long>()
        val result = repository(
            listOf(
                ReleaseFetchResult.NetworkError(timedOut = true),
                ReleaseFetchResult.NetworkError(timedOut = true),
            ),
            sleeps = sleeps,
        ).check()
        assertEquals(UpdateCheckResult.Failed(UpdateError.TIMEOUT), result)
        assertEquals(listOf(700L), sleeps)
    }

    @Test
    fun serverErrorIsRetriedOnce() = runBlocking {
        val sleeps = mutableListOf<Long>()
        val result = repository(
            listOf(ReleaseFetchResult.HttpError(502), ReleaseFetchResult.HttpError(502)),
            sleeps = sleeps,
        ).check()
        assertEquals(UpdateCheckResult.Failed(UpdateError.SERVER_ERROR), result)
        assertEquals(listOf(700L), sleeps)
    }

    @Test
    fun missingReleaseIsNotRetried() = runBlocking {
        val sleeps = mutableListOf<Long>()
        val result = repository(listOf(ReleaseFetchResult.NotFound), sleeps = sleeps).check()
        assertEquals(UpdateCheckResult.Failed(UpdateError.NO_RELEASES), result)
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun rateLimitIsNotRetried() = runBlocking {
        val sleeps = mutableListOf<Long>()
        val result = repository(listOf(ReleaseFetchResult.RateLimited), sleeps = sleeps).check()
        assertEquals(UpdateCheckResult.Failed(UpdateError.RATE_LIMITED), result)
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun signerMismatchRejectsUpdateBeforeDownload() = runBlocking {
        val result = repository(
            listOf(ReleaseFetchResult.Success(releaseJson)),
            signers = setOf("c".repeat(64)),
        ).check()
        assertEquals(UpdateCheckResult.Failed(UpdateError.SIGNATURE_MISMATCH), result)
    }

    @Test
    fun upToDateDoesNotDependOnSigner() = runBlocking {
        val result = repository(
            listOf(ReleaseFetchResult.Success(releaseJson)),
            signers = emptySet(),
            current = InstalledVersion(15, "1.6.13"),
        ).check()
        assertEquals(UpdateCheckResult.UpToDate(InstalledVersion(15, "1.6.13")), result)
    }
}
