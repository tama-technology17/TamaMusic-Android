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
import com.tamamusic.player.VideoDiagnostics
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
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

    private val counterpartLock = Any()
    private val counterpartCache =
        LinkedHashMap<String, MusicVideoCounterpart?>(16, 0.75f, true)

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
        val hints = if (wantVideo) videoHints else audioHints

        // A song's own videoId usually yields only the square album-art
        // visualizer stream. The official music video is a linked
        // counterpart (different videoId) — extract video from there when
        // YouTube linked one, exactly like Metrolist's counterpart lookup.
        // The song extraction runs first in video mode: its metadata drives
        // the heuristic search fallback, and its stream is the fallback.
        var songExtracted: ExtractedStream? = null
        if (wantVideo) {
            try {
                songExtracted = extractRaw(activeClient, videoId, hints)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: StreamPlaybackException) {
                // A counterpart stream may still succeed below.
            }
        }

        if (wantVideo) {
            val counterpart = lookupCounterpart(activeClient, videoId)
            val targetId = counterpart?.targetVideoId?.takeIf { it != videoId }
                ?: songExtracted?.let { heuristicMusicVideoId(activeClient, it, videoId) }
            if (targetId != null) {
                try {
                    val mvExtracted = extractRaw(activeClient, targetId, videoHints)
                    val mvStream = mvExtracted.toResolvedStream(wantVideo = true)
                    val annotated = when (mvStream) {
                        is ResolvedStream.Sabr -> mvStream.copy(
                            counterpartVideoId = targetId,
                            positionMap = counterpart?.positionMap,
                        )

                        is ResolvedStream.Direct -> mvStream.copy(
                            counterpartVideoId = targetId,
                        )
                    }
                    Log.d(
                        VIDEO_LOG_TAG,
                        "counterpart mv=$targetId for=$videoId " +
                            "mapped=${annotated is ResolvedStream.Sabr && annotated.positionMap != null}",
                    )
                    return annotated to refreshAfterMs(mvExtracted)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    VideoDiagnostics.recordMusicVideoFailure(error::class.simpleName ?: "Throwable")
                    // Fall through to the song's own video stream below.
                }
            }
        }

        val extracted = songExtracted ?: extractRaw(activeClient, videoId, hints)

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
        return stream to refreshAfterMs(extracted)
    }

    private suspend fun extractRaw(
        activeClient: InnerTubeClient,
        videoId: String,
        hints: ContentHints,
    ): ExtractedStream =
        try {
            withContext(Dispatchers.IO) {
                activeClient.extractor.extract(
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

    private fun refreshAfterMs(extracted: ExtractedStream): Long {
        val nowMs = System.currentTimeMillis()
        val expiresAtMs = extracted.expiresAt?.toEpochMilliseconds() ?: 0L
        // Never extend freshness past the signed URL's real expiry: a URL with
        // under a minute left must be considered stale immediately, not
        // coerced to now+30s (which would replay a dead URL until it lapses).
        return if (expiresAtMs > 0L) {
            (expiresAtMs - 60_000L).coerceAtLeast(nowMs)
        } else {
            nowMs + 10 * 60_000L
        }
    }

    /**
     * Official-music-video counterpart for [videoId] from the /next response.
     * Only definitive outcomes are cached (found, or parsed-but-absent);
     * transient failures (HTTP errors, oversize bodies, exceptions) are
     * retried on the next attempt instead of sticking for the whole session.
     * Every outcome is recorded into [VideoDiagnostics] for the player debug
     * line, since logcat may not be available to the user.
     */
    private suspend fun lookupCounterpart(
        activeClient: InnerTubeClient,
        videoId: String,
    ): MusicVideoCounterpart? {
        synchronized(counterpartLock) {
            if (counterpartCache.containsKey(videoId)) return counterpartCache[videoId]
        }
        val response = try {
            activeClient.nextResponse(videoId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            VideoDiagnostics.recordCounterpart("error:${error::class.simpleName}")
            return null
        }
        if (response.status !in 200..299) {
            VideoDiagnostics.recordCounterpart("http:${response.status}")
            return null
        }
        val text = response.body
        if (text.isNullOrBlank()) {
            VideoDiagnostics.recordCounterpart("empty")
            return null
        }
        if (text.length > MAX_NEXT_BODY_CHARS) {
            VideoDiagnostics.recordCounterpart("oversize")
            return null
        }
        val root = try {
            Json.parseToJsonElement(text).jsonObject
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            VideoDiagnostics.recordCounterpart("parse:${error::class.simpleName}")
            return null
        }
        val parsed = parseMusicVideoCounterpart(root, videoId)
        VideoDiagnostics.recordCounterpart(if (parsed != null) "found" else "notfound")
        synchronized(counterpartLock) {
            counterpartCache.remove(videoId)
            counterpartCache[videoId] = parsed
            LruPolicy.trimToMax(counterpartCache, MAX_COUNTERPART_ENTRIES)
        }
        return parsed
    }

    /**
     * Heuristic fallback (Metrolist's secondary strategy): search videos for
     * the song's official music video using metadata from its own extraction.
     */
    private suspend fun heuristicMusicVideoId(
        activeClient: InnerTubeClient,
        song: ExtractedStream,
        songVideoId: String,
    ): String? {
        val metadata = song.mediaMetadata ?: return null
        val title = metadata.title?.takeIf { it.isNotBlank() } ?: return null
        val artist = metadata.author.orEmpty()
        val query = "$title $artist official music video".trim()
        val candidates = try {
            activeClient.searchVideoCandidates(query)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            return null
        }
        val selected = selectMusicVideoCandidate(
            candidates = candidates,
            sourceVideoId = songVideoId,
            title = title,
            artist = artist,
            durationSeconds = metadata.durationSeconds,
        )
        if (selected != null) VideoDiagnostics.recordCounterpart("heuristic")
        return selected
    }

    private fun cacheKey(videoId: String, wantVideo: Boolean): String =
        if (wantVideo) "$videoId$VIDEO_KEY_SUFFIX" else videoId

    companion object {
        const val MAX_CACHE_ENTRIES = 64
        const val MAX_VIDEO_HEIGHT = 720
        private const val VIDEO_KEY_SUFFIX = "#video"
        private const val MAX_COUNTERPART_ENTRIES = 256
        private const val MAX_NEXT_BODY_CHARS = 16_000_000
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
