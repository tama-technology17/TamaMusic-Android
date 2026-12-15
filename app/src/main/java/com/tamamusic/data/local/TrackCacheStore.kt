package com.tamamusic.data.local

import android.content.Context
import com.tamamusic.domain.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Central on-device metadata cache for tracks the user has *seen* (home,
 * search, album, artist, collections) or played. Stores the full snapshot
 * (title, artist, album, artwork URL, duration) so lists can render instantly
 * and be enriched offline.
 *
 * One JSON file holds up to [MAX_TRACKS] entries in access order; writes are
 * debounced and atomic (tmp file + rename). Dominant artwork colours are kept
 * in the same file, keyed by artwork URL.
 */
class TrackCacheStore internal constructor(private val cacheFile: File) {

    constructor(context: Context) : this(File(context.applicationContext.filesDir, FILE_NAME))

    private val lock = ReentrantLock()
    private val tracks = LinkedHashMap<String, CachedTrack>(16, 0.75f, true)
    private val dominantColors = HashMap<String, Int>()
    @Volatile private var loaded = false

    private val scope = CoroutineScope(Dispatchers.IO)
    private var persistJob: Job? = null
    private val persistLock = Any()
    private val writeMutex = Mutex()
    @Volatile private var persistGeneration = 0L

    data class CachedTrack(
        val track: Track,
        val updatedAtMs: Long,
    )

    suspend fun warmUp() {
        withContext(Dispatchers.IO) { ensureLoaded() }
    }

    /** Blocking first load; callers are already on IO threads. */
    internal fun ensureLoaded() {
        if (loaded) return
        lock.withLock {
            if (loaded) return
            try {
                val raw = cacheFile.takeIf { it.exists() }?.readText().orEmpty()
                if (raw.isNotBlank()) {
                    val root = JSONObject(raw)
                    val array = root.optJSONArray("tracks") ?: JSONArray()
                    for (index in 0 until array.length()) {
                        val item = array.optJSONObject(index) ?: continue
                        val track = TrackSnapshotCodec.decode(item) ?: continue
                        val updatedAt = item.optLong("updatedAt")
                        tracks[track.id] = CachedTrack(track, updatedAt)
                    }
                    trimLocked()
                    val colors = root.optJSONObject("colors")
                    colors?.keys()?.forEach { url ->
                        dominantColors[url] = colors.optInt(url)
                    }
                    // Trim again after colors load so orphaned artwork URLs
                    // from evicted tracks do not accumulate forever.
                    trimLocked()
                }
            } catch (_: Exception) {
                tracks.clear()
                dominantColors.clear()
            }
            loaded = true
        }
    }

    // Read paths below are memory-only: they must never block the caller
    // (composition, main-thread combines) on the first disk load. warmUp()
    // at app start fills the cache; before that they simply miss.
    fun get(trackId: String): CachedTrack? {
        if (!loaded) return null
        return lock.withLock { tracks[trackId] }
    }

    fun getTrack(trackId: String): Track? = get(trackId)?.track

    /** Fills any blank fields of [track] from the cached snapshot, if present. */
    fun mergeInto(track: Track): Track {
        val cached = getTrack(track.id) ?: return track
        return TrackMetadataPolicy.enrich(track, cached)
    }

    fun upsert(track: Track) = upsertAll(listOf(track))

    fun upsertAll(incoming: List<Track>) {
        if (incoming.isEmpty()) return
        ensureLoaded()
        var changed = false
        lock.withLock {
            val now = System.currentTimeMillis()
            for (track in incoming) {
                if (track.id.isBlank()) continue
                val existing = tracks.remove(track.id)
                val merged = if (existing == null) {
                    track
                } else {
                    TrackMetadataPolicy.mergeTracks(existing.track, track)
                }
                if (existing == null || merged != existing.track) changed = true
                tracks[track.id] = CachedTrack(merged, now)
            }
            if (changed) trimLocked()
        }
        if (changed) schedulePersist()
    }

    /** All cached tracks, most recently seen first. */
    fun recentTracks(limit: Int = MAX_TRACKS): List<Track> {
        if (!loaded) return emptyList()
        return lock.withLock {
            tracks.values.toList().asReversed().take(limit).map { it.track }
        }
    }

    /** Offline search over everything the user has seen, best matches first. */
    fun searchOffline(query: String, limit: Int = 40): List<Track> {
        val tokens = TrackMetadataPolicy.queryTokens(query)
        if (tokens.isEmpty() || !loaded) return emptyList()
        val scored = lock.withLock {
            tracks.values.map { it.track }
        }.mapNotNull { track ->
            val score = TrackMetadataPolicy.offlineSearchScore(track, tokens)
            if (score > 0) track to score else null
        }
        return scored
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    fun dominantColorFor(url: String?): Int? {
        if (url.isNullOrBlank() || !loaded) return null
        return lock.withLock { dominantColors[url] }
    }

    fun rememberDominantColor(url: String?, colorArgb: Int) {
        if (url.isNullOrBlank()) return
        if (!loaded) {
            scope.launch {
                ensureLoaded()
                // Re-apply once loaded instead of silently dropping it.
                rememberDominantColor(url, colorArgb)
            }
            return
        }
        val changed = lock.withLock {
            if (dominantColors[url] == colorArgb) {
                false
            } else {
                dominantColors[url] = colorArgb
                true
            }
        }
        if (changed) schedulePersist()
    }

    fun size(): Int {
        if (!loaded) return 0
        return lock.withLock { tracks.size }
    }

    fun fileBytes(): Long = if (cacheFile.exists()) cacheFile.length() else 0L

    suspend fun clear() {
        synchronized(persistLock) {
            persistGeneration++
            persistJob?.cancel()
            persistJob = null
        }
        lock.withLock {
            tracks.clear()
            dominantColors.clear()
            // Mark loaded under the same lock ensureLoaded uses, so a racing
            // first load cannot resurrect the just-cleared file contents.
            loaded = true
        }
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                runCatching { cacheFile.delete() }
                runCatching { tmpFile().delete() }
            }
        }
    }

    private fun trimLocked() {
        val delegate = LinkedHashMap<String, CachedTrack>()
        delegate.putAll(tracks)
        LruPolicy.trimToMax(delegate, MAX_TRACKS)
        if (delegate.size != tracks.size) {
            tracks.clear()
            tracks.putAll(delegate)
        }
        // Colors belong to artwork URLs; drop orphans of evicted tracks so
        // the map (and its serialized form) stays bounded by the track LRU.
        val liveUrls = tracks.values.mapNotNull { it.track.artworkUrl }.toSet()
        dominantColors.keys.retainAll(liveUrls)
    }

    private fun tmpFile(): File = File(cacheFile.parentFile, "$FILE_NAME.tmp")

    private fun schedulePersist() {
        synchronized(persistLock) {
            persistJob?.cancel()
            val generation = persistGeneration
            persistJob = scope.launch {
                delay(PERSIST_DEBOUNCE_MS)
                persistNow(generation)
            }
        }
    }

    private suspend fun persistNow(generation: Long) {
        val snapshot = lock.withLock {
            val array = JSONArray()
            // Oldest first so the file order matches the in-memory LRU order.
            tracks.values.forEach { cached ->
                val item = TrackSnapshotCodec.encode(cached.track)
                item.put("updatedAt", cached.updatedAtMs)
                array.put(item)
            }
            val colors = JSONObject()
            dominantColors.forEach { (url, argb) -> colors.put(url, argb) }
            JSONObject()
                .put("version", 1)
                .put("tracks", array)
                .put("colors", colors)
                .toString()
        }
        // Serialize writes and skip stale snapshots: a clear() that happened
        // after this persist was scheduled must not be overwritten back.
        writeMutex.withLock {
            if (synchronized(persistLock) { persistGeneration } != generation) return@withLock
            withContext(Dispatchers.IO) {
                runCatching {
                    cacheFile.parentFile?.mkdirs()
                    val tmp = tmpFile()
                    tmp.writeText(snapshot)
                    if (!tmp.renameTo(cacheFile)) {
                        tmp.copyTo(cacheFile, overwrite = true)
                        tmp.delete()
                    }
                }
            }
        }
    }

    private companion object {
        const val FILE_NAME = "tama_track_cache.json"
        const val MAX_TRACKS = 1_000
        const val PERSIST_DEBOUNCE_MS = 1_500L
    }
}
