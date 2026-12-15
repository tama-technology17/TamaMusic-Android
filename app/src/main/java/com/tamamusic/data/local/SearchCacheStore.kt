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
 * On-device cache of ranked search results, keyed by
 * [SearchCachePolicy.key]. Lets repeat searches render instantly and keeps the
 * last results available when the network is unavailable.
 */
class SearchCacheStore internal constructor(private val cacheFile: File) {

    constructor(context: Context) : this(File(context.applicationContext.filesDir, FILE_NAME))

    data class Entry(
        val tracks: List<Track>,
        val savedAtMs: Long,
    )

    private val lock = ReentrantLock()
    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)
    @Volatile private var loaded = false

    private val scope = CoroutineScope(Dispatchers.IO)
    private var persistJob: Job? = null
    private val persistLock = Any()
    private val writeMutex = Mutex()
    @Volatile private var persistGeneration = 0L

    suspend fun warmUp() {
        withContext(Dispatchers.IO) { ensureLoaded() }
    }

    internal fun ensureLoaded() {
        if (loaded) return
        lock.withLock {
            if (loaded) return
            try {
                val raw = cacheFile.takeIf { it.exists() }?.readText().orEmpty()
                if (raw.isNotBlank()) {
                    val array = JSONObject(raw).optJSONArray("entries") ?: JSONArray()
                    for (index in 0 until array.length()) {
                        val item = array.optJSONObject(index) ?: continue
                        val key = item.optString("key")
                        if (key.isBlank()) continue
                        val tracksArray = item.optJSONArray("tracks") ?: JSONArray()
                        val tracks = buildList {
                            for (trackIndex in 0 until tracksArray.length()) {
                                TrackSnapshotCodec.decode(tracksArray.optJSONObject(trackIndex))
                                    ?.let { add(it) }
                            }
                        }
                        if (tracks.isNotEmpty()) {
                            entries[key] = Entry(tracks, item.optLong("savedAt"))
                        }
                    }
                    trimLocked()
                }
            } catch (_: Exception) {
                entries.clear()
            }
            loaded = true
        }
    }

    fun get(key: String): Entry? {
        ensureLoaded()
        return lock.withLock { entries[key] }
    }

    fun put(key: String, tracks: List<Track>) {
        if (key.isBlank() || tracks.isEmpty()) return
        ensureLoaded()
        lock.withLock {
            entries.remove(key)
            entries[key] = Entry(tracks, System.currentTimeMillis())
            trimLocked()
        }
        schedulePersist()
    }

    fun count(): Int {
        ensureLoaded()
        return lock.withLock { entries.size }
    }

    fun fileBytes(): Long = if (cacheFile.exists()) cacheFile.length() else 0L

    suspend fun clear() {
        ensureLoaded()
        synchronized(persistLock) {
            persistGeneration++
            persistJob?.cancel()
            persistJob = null
        }
        lock.withLock { entries.clear() }
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                runCatching { cacheFile.delete() }
                runCatching { tmpFile().delete() }
            }
        }
    }

    private fun trimLocked() {
        val delegate = LinkedHashMap<String, Entry>()
        delegate.putAll(entries)
        LruPolicy.trimToMax(delegate, MAX_ENTRIES)
        if (delegate.size != entries.size) {
            entries.clear()
            entries.putAll(delegate)
        }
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
            entries.forEach { (key, entry) ->
                val tracksArray = JSONArray()
                entry.tracks.forEach { tracksArray.put(TrackSnapshotCodec.encode(it)) }
                array.put(
                    JSONObject()
                        .put("key", key)
                        .put("savedAt", entry.savedAtMs)
                        .put("tracks", tracksArray),
                )
            }
            JSONObject().put("version", 1).put("entries", array).toString()
        }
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
        const val FILE_NAME = "tama_search_cache.json"
        const val MAX_ENTRIES = 60
        const val PERSIST_DEBOUNCE_MS = 1_000L
    }
}
