package com.tamamusic.data.update

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException

/**
 * Fetches the latest published GitHub release for the Android app repository.
 * The repository is public, so no token is embedded or required.
 */
class GitHubLatestReleaseFetcher(
    private val httpClient: HttpClient,
    private val repository: String = DEFAULT_REPOSITORY,
) : LatestReleaseFetcher {
    override suspend fun fetch(): ReleaseFetchResult {
        return try {
            val response = httpClient.get("$API_BASE/repos/$repository/releases/latest") {
                header("Accept", "application/vnd.github+json")
                header("X-GitHub-Api-Version", "2022-11-28")
                header("User-Agent", "TamaMusic-Android")
            }
            when (val status = response.status.value) {
                200 -> ReleaseFetchResult.Success(response.bodyAsText())
                404 -> ReleaseFetchResult.NotFound
                403, 429 -> ReleaseFetchResult.RateLimited
                else -> ReleaseFetchResult.HttpError(status)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ReleaseFetchResult.NetworkError(timedOut = error.isNetworkTimeout())
        }
    }

    private fun Throwable.isNetworkTimeout(): Boolean {
        var current: Throwable? = this
        var depth = 0
        while (current != null && depth < 6) {
            val name = current::class.java.simpleName
            if (name.contains("Timeout", ignoreCase = true) ||
                current is java.net.SocketTimeoutException ||
                current is java.util.concurrent.TimeoutException
            ) {
                return true
            }
            current = current.cause
            depth++
        }
        return false
    }

    companion object {
        const val DEFAULT_REPOSITORY = "tama-technology17/TamaMusic-Android"
        private const val API_BASE = "https://api.github.com"
    }
}
