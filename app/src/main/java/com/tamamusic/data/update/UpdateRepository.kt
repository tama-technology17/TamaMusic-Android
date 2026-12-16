package com.tamamusic.data.update

import kotlinx.coroutines.delay

sealed interface ReleaseFetchResult {
    data class Success(val json: String) : ReleaseFetchResult
    data object NotFound : ReleaseFetchResult
    data object RateLimited : ReleaseFetchResult
    data class HttpError(val status: Int) : ReleaseFetchResult
    data class NetworkError(val timedOut: Boolean) : ReleaseFetchResult
}

fun interface LatestReleaseFetcher {
    suspend fun fetch(): ReleaseFetchResult
}

/**
 * Checks GitHub Releases against the installed version. Retries transient
 * failures once, never retries 4xx answers, and verifies that the release was
 * signed with the same certificate as the installed app before offering it.
 */
class UpdateRepository(
    private val fetcher: LatestReleaseFetcher,
    private val packageName: String,
    private val installedVersion: () -> InstalledVersion,
    private val installedSignerDigests: () -> Set<String>,
    private val retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun check(): UpdateCheckResult {
        val installed = installedVersion()
        val result = fetchWithRetry()
        return when (result) {
            is ReleaseFetchResult.Success -> {
                val parsed = ReleaseParser.parseLatestRelease(result.json, installed, packageName)
                if (parsed is UpdateCheckResult.Available) {
                    val signers = runCatching { installedSignerDigests() }.getOrDefault(emptySet())
                    if (parsed.update.signerSha256 !in signers) {
                        UpdateCheckResult.Failed(UpdateError.SIGNATURE_MISMATCH)
                    } else {
                        parsed
                    }
                } else {
                    parsed
                }
            }
            ReleaseFetchResult.NotFound -> UpdateCheckResult.Failed(UpdateError.NO_RELEASES)
            ReleaseFetchResult.RateLimited -> UpdateCheckResult.Failed(UpdateError.RATE_LIMITED)
            is ReleaseFetchResult.HttpError -> UpdateCheckResult.Failed(
                if (result.status == 403 || result.status == 429) {
                    UpdateError.RATE_LIMITED
                } else {
                    UpdateError.SERVER_ERROR
                },
            )
            is ReleaseFetchResult.NetworkError -> UpdateCheckResult.Failed(
                if (result.timedOut) UpdateError.TIMEOUT else UpdateError.NO_CONNECTION,
            )
        }
    }

    private suspend fun fetchWithRetry(): ReleaseFetchResult {
        val first = fetcher.fetch()
        if (!isRetryable(first)) return first
        sleep(retryDelayMs)
        return fetcher.fetch()
    }

    private fun isRetryable(result: ReleaseFetchResult): Boolean =
        result is ReleaseFetchResult.NetworkError ||
            (result is ReleaseFetchResult.HttpError && result.status >= 500)

    private companion object {
        const val DEFAULT_RETRY_DELAY_MS = 700L
    }
}
