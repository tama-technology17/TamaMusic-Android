package com.tamamusic.data.remote

import android.util.Log
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.StreamResolveException
import com.tamamusic.domain.model.ErrorText
import com.tamamusic.domain.model.ResolvedStream
import com.tamamusic.domain.model.StreamPlaybackException
import com.tamamusic.domain.model.toUserMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.tamamusic.data.local.LruPolicy
import java.util.concurrent.ConcurrentHashMap

interface StreamProvider {
    suspend fun resolve(videoId: String, wantVideo: Boolean = false): ResolvedStream

    /** Best-effort warm-up of the resolve cache; never blocks the caller. */
    fun prefetch(videoId: String, wantVideo: Boolean = false) {}
}

/**
 * Resolves tracks through InnerTubeX and keeps short-lived signed URLs around.
 * Signed URLs are never logged.
 *
 * Concurrent resolves for the same video share one extraction (per-key
 * dedupe), so warming the next track never queues behind the current one.
 * Resolved entries live in a small bounded LRU and expire with the signed
 * URL lifetime.
 */
class InnerTubeStreamProvider internal constructor(
    private val client: InnerTubeClient?,
    private val extractorOverride: (suspend (String, Boolean) -> Pair<ResolvedStream, Long>)? = null,
) : StreamProvider {

    constructor(client: InnerTubeClient) : this(client, null)

    private data class CacheEntry(
        val stream: ResolvedStream,
        val refreshAfterMs: Long,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val cache = LinkedHashMap<String, CacheEntry>(16, 0.75f, true)
    private val inFlight = ConcurrentHashMap<String, Deferred<Pair<ResolvedStream, Long>>>()

    private val audioHints = ContentHints(wantVideo = false)
        .withStreamCapabilities(
            allowHls = false,
            allowSabr = true,
            allowBoundedRange = true,
            allowProgressive = true,
            allowWebmVideo = true,
        )

    // Video is resolved separately from audio: the audio path stays unchanged,
    // and a video failure can fall back without touching playback.
    private val videoHints = ContentHints(wantVideo = true, maxVideoHeight = MAX_VIDEO_HEIGHT)
        .withStreamCapabilities(
            allowHls = false,
            allowSabr = true,
            allowBoundedRange = true,
            allowProgressive = false,
            allowWebmVideo = true,
        )

    override suspend fun resolve(videoId: String, wantVideo: Boolean): ResolvedStream {
        val key = cacheKey(videoId, wantVideo)
        cachedFresh(key)?.let { return it }

        var deferred = inFlight[key]
        if (deferred == null) {
            val created = scope.async { extract(videoId, wantVideo) }
            val raced = inFlight.putIfAbsent(key, created)
            deferred = raced ?: created
            if (raced == null) {
                // Registered outside computeIfAbsent: completing handlers must
                // not run (and mutate the map) inside a mapping function.
                // The caching awaiter also persists the result when every
                // caller times out, instead of discarding the extraction.
                created.invokeOnCompletion { inFlight.remove(key, created) }
                scope.launch {
                    runCatching { created.await() }.onSuccess { (stream, refreshAfterMs) ->
                        putCache(key, stream, refreshAfterMs)
                    }
                }
            } else {
                created.cancel()
            }
        }
        val (stream, refreshAfterMs) = deferred.await()
        putCache(key, stream, refreshAfterMs)
        return stream
    }

    override fun prefetch(videoId: String, wantVideo: Boolean) {
        if (videoId.isBlank()) return
        val key = cacheKey(videoId, wantVideo)
        if (cachedFresh(key) != null) return
        scope.launch {
            try {
                resolve(videoId, wantVideo)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Prefetch is best-effort; playback will resolve on demand.
            }
        }
    }

    fun cachedEntryCount(): Int = synchronized(lock) { cache.size }

    private fun cachedFresh(key: String): ResolvedStream? {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val entry = cache[key] ?: return null
            if (entry.refreshAfterMs > now) return entry.stream
            cache.remove(key)
            return null
        }
    }

    private fun putCache(key: String, stream: ResolvedStream, refreshAfterMs: Long) {
        synchronized(lock) {
            cache.remove(key)
            cache[key] = CacheEntry(stream, refreshAfterMs)
            LruPolicy.trimToMax(cache, MAX_CACHE_ENTRIES)
        }
    }

    private suspend fun extract(videoId: String, wantVideo: Boolean): Pair<ResolvedStream, Long> {
        extractorOverride?.let { return it(videoId, wantVideo) }
        val activeClient = client ?: throw StreamPlaybackException(ErrorText.UNAVAILABLE)

        val extracted = try {
            withContext(Dispatchers.IO) {
                activeClient.extractor.extract(
                    videoId = videoId,
                    hints = if (wantVideo) videoHints else audioHints,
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

        // Summary only — never the signed URLs themselves.
        Log.d(
            VIDEO_LOG_TAG,
            "extracted wantVideo=$wantVideo hasVideoUrl=${!extracted.videoUrl.isNullOrBlank()} " +
                "sabrVideo=${extracted.videoUrl?.startsWith(SABR_VIDEO_SCHEME) == true} " +
                "videoMime=${extracted.videoMimeType} " +
                "videoSize=${extracted.videoWidth}x${extracted.videoHeight} " +
                "videoLengthKnown=${extracted.videoContentLengthBytes != null} " +
                "audioSabr=${extracted.audioUrl.startsWith("sabr://")}",
        )

        val stream = extracted.toResolvedStream(wantVideo)
        val nowMs = System.currentTimeMillis()
        val expiresAtMs = extracted.expiresAt?.toEpochMilliseconds() ?: 0L
        // Never extend freshness past the signed URL's real expiry: a URL with
        // under a minute left must be considered stale immediately, not
        // coerced to now+30s (which would replay a dead URL until it lapses).
        val refreshAfterMs = if (expiresAtMs > 0L) {
            (expiresAtMs - 60_000L).coerceAtLeast(nowMs)
        } else {
            nowMs + 10 * 60_000L
        }
        return stream to refreshAfterMs
    }

    private fun cacheKey(videoId: String, wantVideo: Boolean): String =
        if (wantVideo) "$videoId$VIDEO_KEY_SUFFIX" else videoId

    companion object {
        const val MAX_CACHE_ENTRIES = 64
        const val MAX_VIDEO_HEIGHT = 720
        private const val VIDEO_KEY_SUFFIX = "#video"
    }
}

internal fun ExtractedStream.toResolvedStream(wantVideo: Boolean): ResolvedStream {
    val durationMs = mediaMetadata?.durationSeconds
        ?.takeIf { it > 0L }
        ?.times(1000L)

    if (wantVideo) {
        val url = videoUrl?.takeIf { it.isNotBlank() }
            ?: throw StreamPlaybackException(ErrorText.VIDEO_UNAVAILABLE)
        if (!url.startsWith(SABR_VIDEO_SCHEME)) {
            return ResolvedStream.Direct(
                url = url,
                headers = headers,
                contentLengthBytes = videoContentLengthBytes,
                durationMs = durationMs,
                mimeType = videoMimeType,
            )
        }
        val bootstrap = sabrVideoBootstrap
            ?: throw StreamPlaybackException(ErrorText.VIDEO_UNAVAILABLE)
        return ResolvedStream.Sabr(
            bootstrap = bootstrap,
            contentLengthBytes = bootstrap.selectedVideoContentLengthBytes ?: videoContentLengthBytes,
            durationMs = bootstrap.durationMs.takeIf { it > 0L } ?: durationMs,
            mimeType = videoMimeType ?: bootstrap.selectedVideoMimeType,
        )
    }

    if (audioUrl.isNotBlank() && !audioUrl.startsWith(SABR_AUDIO_SCHEME)) {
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

private const val SABR_VIDEO_SCHEME = "sabr-video://"
private const val SABR_AUDIO_SCHEME = "sabr://"

/** Same diagnostics tag as the player; summaries only, never signed URLs. */
private const val VIDEO_LOG_TAG = "TamaVideo"
