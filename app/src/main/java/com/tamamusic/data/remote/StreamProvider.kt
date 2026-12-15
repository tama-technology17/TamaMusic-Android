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

    /** Drops a cached stream (e.g. after a SABR producer failure). */
    fun invalidate(videoId: String, wantVideo: Boolean = false) {}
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
    private val cacheGenerations = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

    private val counterpartLock = Any()
    private data class CounterpartCacheEntry(
        val counterpart: MusicVideoCounterpart?,
        val cachedAtMs: Long,
    )

    private val counterpartCache =
        LinkedHashMap<String, CounterpartCacheEntry>(16, 0.75f, true)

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
        val generation = cacheGeneration(key).get()

        var deferred = inFlight[key]
        if (deferred == null) {
            val created = scope.async { extract(videoId, wantVideo, generation) }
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
                        putCache(key, stream, refreshAfterMs, generation)
                    }
                }
            } else {
                created.cancel()
            }
        }
        val (stream, refreshAfterMs) = deferred.await()
        putCache(key, stream, refreshAfterMs, generation)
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

    override fun invalidate(videoId: String, wantVideo: Boolean) {
        // Bump the generation first so a still-running extraction cannot
        // resurrect the evicted entry when it completes.
        cacheGeneration(cacheKey(videoId, wantVideo)).incrementAndGet()
        synchronized(lock) {
            cache.remove(cacheKey(videoId, wantVideo))
        }
        if (wantVideo) {
            synchronized(counterpartLock) {
                counterpartCache.remove(videoId)
            }
        }
    }

    private fun cacheGeneration(key: String): java.util.concurrent.atomic.AtomicLong =
        cacheGenerations.computeIfAbsent(key) { java.util.concurrent.atomic.AtomicLong(0L) }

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

    private fun putCache(
        key: String,
        stream: ResolvedStream,
        refreshAfterMs: Long,
        generation: Long,
    ) {
        synchronized(lock) {
            if (cacheGenerationLocked(key) != generation) return
            cache.remove(key)
            cache[key] = CacheEntry(stream, refreshAfterMs)
            LruPolicy.trimToMax(cache, MAX_CACHE_ENTRIES)
        }
    }

    private fun cacheGenerationLocked(key: String): Long =
        cacheGenerations[key]?.get() ?: 0L

    private suspend fun extract(
        videoId: String,
        wantVideo: Boolean,
        generation: Long = 0L,
    ): Pair<ResolvedStream, Long> {
        extractorOverride?.let { return it(videoId, wantVideo) }
        val activeClient = client ?: throw StreamPlaybackException(ErrorText.UNAVAILABLE)
        val hints = if (wantVideo) videoHints else audioHints

        if (!wantVideo) {
            val extracted = extractRaw(activeClient, videoId, hints)
            logExtractedSummary(extracted, wantVideo = false)
            return extracted.toResolvedStream(wantVideo = false) to refreshAfterMs(extracted)
        }

        // Video mode. A song's own videoId usually yields only the square
        // album-art visualizer stream; the official music video is a linked
        // counterpart (different videoId). Song extraction (fallback +
        // heuristic metadata) and the /next counterpart lookup run in
        // parallel so slow networks do not serially burn the timeout.
        val (songExtracted, lookup) = kotlinx.coroutines.coroutineScope {
            val lookupDeferred = async {
                lookupCounterpart(activeClient, videoId, generation)
            }
            var song: ExtractedStream? = null
            try {
                song = extractRaw(activeClient, videoId, hints)
            } catch (cancelled: CancellationException) {
                lookupDeferred.cancel()
                throw cancelled
            } catch (_: StreamPlaybackException) {
                // A counterpart stream may still succeed below.
            }
            val counterpartResult = lookupDeferred.await()
            song to counterpartResult
        }
        val counterpart = lookup.counterpart
        val lookupDefinitive = lookup.definitive
        val songDurationMs = songExtracted?.mediaMetadata?.durationSeconds?.times(1000L)
        var mvAttemptFailed = !lookupDefinitive

        // Tier 1: the /next counterpart YouTube itself links to this song.
        val authoritativeTarget = counterpart?.targetVideoId?.takeIf { targetId ->
            targetId != videoId && isVideoMusicVideoType(counterpart.targetMusicVideoType)
        }
        val authoritative = authoritativeTarget?.let { targetId ->
            tryExtractMusicVideo(
                activeClient = activeClient,
                targetId = targetId,
                sourceVideoId = videoId,
                positionMap = counterpart?.positionMap,
                targetType = counterpart?.targetMusicVideoType,
                songDurationMs = songDurationMs,
                requireDurationMatch = counterpart?.positionMap == null,
            )
        }
        if (authoritative != null) return authoritative
        if (authoritativeTarget != null) mvAttemptFailed = true

        // Tier 2: heuristic search (official MV first, then lyric video).
        // A target rejected above for a non-identity Direct map is retried
        // here only with its map intact, so the rejection cannot be bypassed.
        val heuristicTargetsOrNull = songExtracted?.let {
            heuristicMusicVideoIds(activeClient, it, videoId)
        }
        if (heuristicTargetsOrNull == null || heuristicTargetsOrNull.isEmpty()) {
            mvAttemptFailed = true
        }
        val heuristicTargets = heuristicTargetsOrNull.orEmpty()
        for (targetId in heuristicTargets) {
            val sameAsAuthoritative = targetId == counterpart?.targetVideoId &&
                counterpart?.positionMap != null
            val result = tryExtractMusicVideo(
                activeClient = activeClient,
                targetId = targetId,
                sourceVideoId = videoId,
                positionMap = if (sameAsAuthoritative) counterpart?.positionMap else null,
                targetType = null,
                songDurationMs = songDurationMs,
                requireDurationMatch = true,
            )
            if (result != null) {
                synchronized(counterpartLock) {
                    val existing = counterpartCache[videoId]?.counterpart
                    if (existing == null || (sameAsAuthoritative && existing.targetVideoId == targetId)) {
                        putCounterpart(
                            videoId,
                            MusicVideoCounterpart(
                                targetVideoId = targetId,
                                positionMap = if (sameAsAuthoritative) counterpart?.positionMap else null,
                            ),
                            generation,
                        )
                    }
                }
                return result
            }
            mvAttemptFailed = true
        }

        val extracted = songExtracted ?: extractRaw(activeClient, videoId, hints)
        logExtractedSummary(extracted, wantVideo = true)
        val stream = extracted.toResolvedStream(wantVideo = true)
        val normalRefresh = refreshAfterMs(extracted)
        // A fallback earned by a failed/absent MV attempt must not poison
        // the cache for the signed-URL lifetime; retry the MV soon.
        val refreshAfter = if (mvAttemptFailed) {
            minOf(normalRefresh, System.currentTimeMillis() + MV_RETRY_TTL_MS)
        } else {
            normalRefresh
        }
        return stream to refreshAfter
    }

    private fun logExtractedSummary(extracted: ExtractedStream, wantVideo: Boolean) {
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
     * Extracts [targetId]'s video stream, or null when extraction fails or
     * (when [requireDurationMatch]) its duration is far from the song's —
     * a misaligned video is worse than the song's own visualizer stream.
     */
    private suspend fun tryExtractMusicVideo(
        activeClient: InnerTubeClient,
        targetId: String,
        sourceVideoId: String,
        positionMap: com.tamamusic.domain.model.CounterpartPositionMap?,
        targetType: String?,
        songDurationMs: Long?,
        requireDurationMatch: Boolean,
    ): Pair<ResolvedStream, Long>? {
        val mvExtracted = try {
            extractRaw(activeClient, targetId, videoHints)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.w(
                VIDEO_LOG_TAG,
                "mv extract failed mv=$targetId for=$sourceVideoId error=${error::class.simpleName}",
            )
            VideoDiagnostics.recordMusicVideoFailure(error::class.simpleName ?: "Throwable")
            return null
        }
        val mvStream = try {
            mvExtracted.toResolvedStream(wantVideo = true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.w(
                VIDEO_LOG_TAG,
                "mv no-video-fields mv=$targetId for=$sourceVideoId error=${error::class.simpleName}",
            )
            VideoDiagnostics.recordMusicVideoFailure(error::class.simpleName ?: "Throwable")
            return null
        }
        // Segment-map gates apply to Direct streams only: no fetch-time
        // mapping exists there, so a non-identity or partial map would play
        // permanently off-sync. SABR keeps the map for fetching (bounded by
        // these checks in practice); its presentation offset remains a
        // known limitation for large deltas.
        if (mvStream is ResolvedStream.Direct && positionMap != null) {
            if (songDurationMs != null && !positionMap.coversFromStart(songDurationMs)) {
                Log.d(
                    VIDEO_LOG_TAG,
                    "mv partial segment map rejected mv=$targetId for=$sourceVideoId",
                )
                VideoDiagnostics.recordMusicVideoFailure("PartialMap")
                return null
            }
            if (positionMap.maxAbsDeltaMs() > MAX_SEGMENT_DELTA_MS) {
                Log.d(
                    VIDEO_LOG_TAG,
                    "mv non-identity map rejected mv=$targetId for=$sourceVideoId " +
                        "maxDeltaMs=${positionMap.maxAbsDeltaMs()}",
                )
                VideoDiagnostics.recordMusicVideoFailure("NonIdentityMap")
                return null
            }
        }
        VideoDiagnostics.recordCounterpartDetail(
            type = targetType,
            mapKind = when {
                positionMap == null -> "none"
                positionMap.isIdentityLike() -> "identity"
                else -> "mapped"
            },
            durationDiffMs = mvStream.durationMs?.let { mvMs ->
                if (songDurationMs != null) mvMs - songDurationMs else null
            },
        )
        if (requireDurationMatch) {
            val mvDurationMs = mvStream.durationMs
            if (songDurationMs != null && mvDurationMs != null &&
                mvDurationMs > songDurationMs * 2L &&
                mvDurationMs - songDurationMs > MAX_MV_DURATION_DIFF_MS
            ) {
                Log.d(
                    VIDEO_LOG_TAG,
                    "mv duration mismatch mv=$targetId for=$sourceVideoId mvMs=$mvDurationMs songMs=$songDurationMs",
                )
                return null
            }
        }
        val annotated = when (mvStream) {
            is ResolvedStream.Sabr -> mvStream.copy(
                counterpartVideoId = targetId,
                positionMap = positionMap,
            )

            is ResolvedStream.Direct -> mvStream.copy(
                counterpartVideoId = targetId,
            )
        }
        Log.d(
            VIDEO_LOG_TAG,
            "counterpart mv=$targetId for=$sourceVideoId " +
                "mapped=${annotated is ResolvedStream.Sabr && annotated.positionMap != null}",
        )
        return annotated to refreshAfterMs(mvExtracted)
    }

    /**
     * Official-music-video counterpart for [videoId] from the /next response.
     * Only definitive outcomes are cached (found, or parsed-but-absent);
     * transient failures (HTTP errors, oversize bodies, exceptions) are
     * retried on the next attempt instead of sticking for the whole session.
     * Outcomes are logged (tag TamaVideo) for diagnosis.
     */
    private data class CounterpartLookup(
        val counterpart: MusicVideoCounterpart?,
        val definitive: Boolean,
    )

    private suspend fun lookupCounterpart(
        activeClient: InnerTubeClient,
        videoId: String,
        generation: Long,
    ): CounterpartLookup {
        synchronized(counterpartLock) {
            val entry = counterpartCache[videoId]
            if (entry != null) {
                val age = System.currentTimeMillis() - entry.cachedAtMs
                val fresh = if (entry.counterpart != null) {
                    age < COUNTERPART_POSITIVE_TTL_MS
                } else {
                    age < COUNTERPART_NEGATIVE_TTL_MS
                }
                if (fresh) return CounterpartLookup(entry.counterpart, definitive = true)
                counterpartCache.remove(videoId)
            }
        }
        val response = try {
            activeClient.nextResponse(videoId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.w(VIDEO_LOG_TAG, "counterpart lookup error for=$videoId error=${error::class.simpleName}")
            VideoDiagnostics.recordCounterpart("error:${error::class.simpleName}")
            return CounterpartLookup(null, definitive = false)
        }
        if (response.status !in 200..299) {
            Log.w(VIDEO_LOG_TAG, "counterpart lookup http=${response.status} for=$videoId")
            VideoDiagnostics.recordCounterpart("http:${response.status}")
            return CounterpartLookup(null, definitive = false)
        }
        val text = response.body
        if (text.isNullOrBlank()) {
            Log.w(VIDEO_LOG_TAG, "counterpart lookup empty body for=$videoId")
            VideoDiagnostics.recordCounterpart("empty")
            return CounterpartLookup(null, definitive = false)
        }
        if (text.length > MAX_NEXT_BODY_CHARS) {
            Log.w(VIDEO_LOG_TAG, "counterpart lookup oversize len=${text.length} for=$videoId")
            VideoDiagnostics.recordCounterpart("oversize")
            return CounterpartLookup(null, definitive = false)
        }
        val root = try {
            Json.parseToJsonElement(text).jsonObject
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.w(VIDEO_LOG_TAG, "counterpart lookup parse error=${error::class.simpleName} for=$videoId")
            VideoDiagnostics.recordCounterpart("parse:${error::class.simpleName}")
            return CounterpartLookup(null, definitive = false)
        }
        VideoDiagnostics.recordWrappers(countPlaylistPanelWrappers(root))
        val parsed = parseMusicVideoCounterpart(root, videoId)
        Log.d(
            VIDEO_LOG_TAG,
            "counterpart lookup for=$videoId found=${parsed != null} target=${parsed?.targetVideoId}",
        )
        VideoDiagnostics.recordCounterpart(
            if (parsed != null) "found:${parsed.direction}" else "notfound",
        )
        putCounterpart(videoId, parsed, generation)
        return CounterpartLookup(parsed, definitive = true)
    }

    private fun putCounterpart(
        videoId: String,
        counterpart: MusicVideoCounterpart?,
        generation: Long,
    ) {
        // An eviction during this attempt bumps the generation; a stale
        // completion must not resurrect the evicted entry.
        if (cacheGeneration(cacheKey(videoId, wantVideo = true)).get() != generation) return
        synchronized(counterpartLock) {
            counterpartCache.remove(videoId)
            counterpartCache[videoId] = CounterpartCacheEntry(
                counterpart = counterpart,
                cachedAtMs = System.currentTimeMillis(),
            )
            LruPolicy.trimToMax(counterpartCache, MAX_COUNTERPART_ENTRIES)
        }
    }

    /**
     * Heuristic fallback (Metrolist's secondary strategy): search videos for
     * the song's official music video using metadata from its own extraction.
     */
    private suspend fun heuristicMusicVideoIds(
        activeClient: InnerTubeClient,
        song: ExtractedStream,
        songVideoId: String,
    ): List<String>? {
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
        VideoDiagnostics.recordHeuristic("cand=${candidates.size}")
        var selected = selectMusicVideoCandidates(
            candidates = candidates,
            sourceVideoId = songVideoId,
            title = title,
            artist = artist,
            durationSeconds = metadata.durationSeconds,
        )
        if (selected.isEmpty()) {
            val wideCandidates = try {
                activeClient.searchVideoCandidates("$title $artist".trim())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                emptyList()
            }
            if (wideCandidates.isNotEmpty()) {
                Log.d(VIDEO_LOG_TAG, "heuristic wide search candidates=${wideCandidates.size}")
                selected = selectMusicVideoCandidates(
                    candidates = wideCandidates,
                    sourceVideoId = songVideoId,
                    title = title,
                    artist = artist,
                    durationSeconds = metadata.durationSeconds,
                )
            }
        }
        VideoDiagnostics.recordHeuristic(
            "cand=${candidates.size} pick=${selected.firstOrNull() ?: "-"}",
        )
        if (selected.isNotEmpty()) {
            Log.d(VIDEO_LOG_TAG, "heuristic mv=$selected for=$songVideoId")
            VideoDiagnostics.recordCounterpart("heuristic")
        } else {
            VideoDiagnostics.recordCounterpartDetail(
                type = null,
                mapKind = "heur-none cand=${candidates.size}",
                durationDiffMs = null,
            )
            VideoDiagnostics.recordHeuristic("cand=${candidates.size} pick=-")
        }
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
        private const val MAX_MV_DURATION_DIFF_MS = 90_000L
        private const val COUNTERPART_NEGATIVE_TTL_MS = 30 * 60_000L
        private const val COUNTERPART_POSITIVE_TTL_MS = 6 * 60 * 60_000L
        private const val MV_RETRY_TTL_MS = 30_000L
        private const val MAX_SEGMENT_DELTA_MS = 2_000L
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
