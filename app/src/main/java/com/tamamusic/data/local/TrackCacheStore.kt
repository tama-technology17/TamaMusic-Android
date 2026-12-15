package com.tamamusic.data.local

import android.content.Context
import com.tamamusic.domain.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
                }
            } catch (_: Exception) {
                tracks.clear()
                dominantColors.clear()
            }
            loaded = true
        }
    }

    fun get(trackId: String): CachedTrack? {
        ensureLoaded()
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
        ensureLoaded()
        return lock.withLock {
            tracks.values.toList().asReversed().take(limit).map { it.track }
        }
    }

    /** Offline search over everything the user has seen, best matches first. */
    fun searchOffline(query: String, limit: Int = 40): List<Track> {
        val tokens = TrackMetadataPolicy.queryTokens(query)
        if (tokens.isEmpty()) return emptyList()
        ensureLoaded()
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
        if (url.isNullOrBlank()) return null
        ensureLoaded()
        return lock.withLock { dominantColors[url] }
    }

    fun rememberDominantColor(url: String?, colorArgb: Int) {
        if (url.isNullOrBlank()) return
        ensureLoaded()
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
        ensureLoaded()
        return lock.withLock { tracks.size }
    }

    fun fileBytes(): Long = if (cacheFile.exists()) cacheFile.length() else 0L

    suspend fun clear() {
        ensureLoaded()
        lock.withLock {
            tracks.clear()
            dominantColors.clear()
        }
        persistJob?.cancel()
        withContext(Dispatchers.IO) {
            runCatching { cacheFile.delete() }
            runCatching { tmpFile().delete() }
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
    }

    private fun tmpFile(): File = File(cacheFile.parentFile, "$FILE_NAME.tmp")

    private fun schedulePersist() {
        persistJob?.cancel()
        persistJob = scope.launch {
            delay(PERSIST_DEBOUNCE_MS)
            persistNow()
        }
    }

    private suspend fun persistNow() {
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

    private companion object {
        const val FILE_NAME = "tama_track_cache.json"
        const val MAX_TRACKS = 1_000
        const val PERSIST_DEBOUNCE_MS = 1_500L
    }
}
