package com.tamamusic.data.remote

import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.StreamResolveException
import com.tamamusic.domain.model.ErrorText
import com.tamamusic.domain.model.ResolvedStream
import com.tamamusic.domain.model.StreamPlaybackException
import com.tamamusic.domain.model.toUserMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

interface StreamProvider {
    suspend fun resolve(videoId: String): ResolvedStream
}

/**
 * Resolves tracks through InnerTubeX and keeps short-lived signed URLs around.
 * Signed URLs are never logged.
 */
class InnerTubeStreamProvider(
    private val client: InnerTubeClient,
) : StreamProvider {
    private data class CacheEntry(
        val stream: ResolvedStream,
        val refreshAfterMs: Long,
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val resolveLock = Mutex()

    private val hints = ContentHints(wantVideo = false)
        .withStreamCapabilities(
            allowHls = false,
            allowSabr = true,
            allowBoundedRange = true,
            allowProgressive = true,
            allowWebmVideo = true,
        )

    override suspend fun resolve(videoId: String): ResolvedStream {
        val now = System.currentTimeMillis()
        cache[videoId]?.let { cached ->
            if (cached.refreshAfterMs > now) return cached.stream
        }

        return resolveLock.withLock {
            val lockedNow = System.currentTimeMillis()
            cache[videoId]?.let { cached ->
                if (cached.refreshAfterMs > lockedNow) return@withLock cached.stream
            }

            val extracted = try {
                withContext(Dispatchers.IO) {
                    client.extractor.extract(
                        videoId = videoId,
                        hints = hints,
                        audioQuality = AudioQuality.HIGH,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: StreamResolveException) {
                throw StreamPlaybackException(error.toUserMessage(), error)
            } catch (error: Throwable) {
                throw StreamPlaybackException(error.toUserMessage(), error)
            } ?: throw StreamPlaybackException(ErrorText.UNAVAILABLE)

            val stream = extracted.toResolvedStream()
            val expiresAtMs = extracted.expiresAt?.toEpochMilliseconds() ?: 0L
            val refreshAfterMs = if (expiresAtMs > 0L) {
                (expiresAtMs - 60_000L).coerceAtLeast(System.currentTimeMillis() + 30_000L)
            } else {
                System.currentTimeMillis() + 10 * 60_000L
            }
            cache[videoId] = CacheEntry(stream, refreshAfterMs)
            stream
        }
    }

    private fun ExtractedStream.toResolvedStream(): ResolvedStream {
        val durationMs = mediaMetadata?.durationSeconds
            ?.takeIf { it > 0L }
            ?.times(1000L)

        if (audioUrl.isNotBlank()) {
            return ResolvedStream.Direct(
                url = audioUrl,
                headers = headers,
                contentLengthBytes = contentLengthBytes,
                durationMs = durationMs,
                mimeType = mimeType,
            )
        }

        val bootstrap = sabrBootstrap
            ?: throw StreamPlaybackException(ErrorText.UNAVAILABLE)

        return ResolvedStream.Sabr(
            bootstrap = bootstrap,
            contentLengthBytes = bootstrap.contentLengthBytes ?: contentLengthBytes,
            durationMs = bootstrap.durationMs.takeIf { it > 0L } ?: durationMs,
            mimeType = mimeType ?: bootstrap.mimeType,
        )
    }
}
