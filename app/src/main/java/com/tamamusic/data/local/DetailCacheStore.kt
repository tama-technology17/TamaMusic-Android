package com.tamamusic.data.local

import android.content.Context
import com.tamamusic.domain.model.AlbumDetail
import com.tamamusic.domain.model.AlbumPreview
import com.tamamusic.domain.model.ArtistDetail
import com.tamamusic.domain.model.ArtistDetailSection
import com.tamamusic.domain.model.ArtistPreview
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
 * On-device cache for album and artist detail pages, keyed by entity id. A
 * recently saved entry is served without network; a stale entry is returned
 * only as an offline fallback.
 */
class DetailCacheStore internal constructor(private val cacheFile: File) {

    constructor(context: Context) : this(File(context.applicationContext.filesDir, FILE_NAME))

    private sealed interface DetailEntry {
        val savedAtMs: Long

        data class Album(val detail: AlbumDetail, override val savedAtMs: Long) : DetailEntry
        data class Artist(val detail: ArtistDetail, override val savedAtMs: Long) : DetailEntry
    }

    private val lock = ReentrantLock()
    private val entries = LinkedHashMap<String, DetailEntry>(16, 0.75f, true)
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
                        val savedAt = item.optLong("savedAt")
                        if (key.isBlank()) continue
                        val entry = when {
                            key.startsWith(ALBUM_PREFIX) -> decodeAlbum(item)
                                ?.let { DetailEntry.Album(it, savedAt) }
                            key.startsWith(ARTIST_PREFIX) -> decodeArtist(item)
                                ?.let { DetailEntry.Artist(it, savedAt) }
                            else -> null
                        }
                        if (entry != null) entries[key] = entry
                    }
                    trimLocked()
                }
            } catch (_: Exception) {
                entries.clear()
            }
            loaded = true
        }
    }

    fun getAlbum(albumId: String): Pair<AlbumDetail, Long>? {
        ensureLoaded()
        val entry = lock.withLock { entries[ALBUM_PREFIX + albumId] } as? DetailEntry.Album
        return entry?.let { it.detail to it.savedAtMs }
    }

    fun getArtist(artistId: String): Pair<ArtistDetail, Long>? {
        ensureLoaded()
        val entry = lock.withLock { entries[ARTIST_PREFIX + artistId] } as? DetailEntry.Artist
        return entry?.let { it.detail to it.savedAtMs }
    }

    fun putAlbum(detail: AlbumDetail) {
        val id = detail.album.id
        if (id.isBlank()) return
        ensureLoaded()
        lock.withLock {
            val key = ALBUM_PREFIX + id
            entries.remove(key)
            entries[key] = DetailEntry.Album(detail, System.currentTimeMillis())
            trimLocked()
        }
        schedulePersist()
    }

    fun putArtist(detail: ArtistDetail) {
        val id = detail.artist.id
        if (id.isBlank()) return
        ensureLoaded()
        lock.withLock {
            val key = ARTIST_PREFIX + id
            entries.remove(key)
            entries[key] = DetailEntry.Artist(detail, System.currentTimeMillis())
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
        val delegate = LinkedHashMap<String, DetailEntry>()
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
                val item = JSONObject()
                    .put("key", key)
                    .put("savedAt", entry.savedAtMs)
                when (entry) {
                    is DetailEntry.Album -> encodeAlbum(entry.detail, item)
                    is DetailEntry.Artist -> encodeArtist(entry.detail, item)
                }
                array.put(item)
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

    // -- Codecs ------------------------------------------------------------

    private fun encodeAlbum(detail: AlbumDetail, into: JSONObject): JSONObject {
        into.put("album", encodeAlbumPreview(detail.album))
        into.put("artistId", detail.artistId ?: JSONObject.NULL)
        into.put("type", detail.type ?: JSONObject.NULL)
        into.put("description", detail.description ?: JSONObject.NULL)
        into.put("tracks", encodeTracks(detail.tracks))
        val related = JSONArray()
        detail.relatedAlbums.forEach { related.put(encodeAlbumPreview(it)) }
        into.put("relatedAlbums", related)
        return into
    }

    private fun decodeAlbum(item: JSONObject): AlbumDetail? {
        val album = decodeAlbumPreview(item.optJSONObject("album")) ?: return null
        return AlbumDetail(
            album = album,
            artistId = item.optStringOrNull("artistId"),
            type = item.optStringOrNull("type"),
            description = item.optStringOrNull("description"),
            tracks = decodeTracks(item.optJSONArray("tracks")),
            relatedAlbums = buildList {
                val array = item.optJSONArray("relatedAlbums") ?: JSONArray()
                for (index in 0 until array.length()) {
                    decodeAlbumPreview(array.optJSONObject(index))?.let { add(it) }
                }
            },
        )
    }

    private fun encodeArtist(detail: ArtistDetail, into: JSONObject): JSONObject {
        into.put("artist", encodeArtistPreview(detail.artist))
        into.put("description", detail.description ?: JSONObject.NULL)
        into.put("subscriberCountText", detail.subscriberCountText ?: JSONObject.NULL)
        val sections = JSONArray()
        detail.sections.forEach { section ->
            val albums = JSONArray()
            section.albums.forEach { albums.put(encodeAlbumPreview(it)) }
            val artists = JSONArray()
            section.artists.forEach { artists.put(encodeArtistPreview(it)) }
            sections.put(
                JSONObject()
                    .put("title", section.title ?: JSONObject.NULL)
                    .put("tracks", encodeTracks(section.tracks))
                    .put("albums", albums)
                    .put("artists", artists),
            )
        }
        into.put("sections", sections)
        return into
    }

    private fun decodeArtist(item: JSONObject): ArtistDetail? {
        val artist = decodeArtistPreview(item.optJSONObject("artist")) ?: return null
        val sections = buildList {
            val array = item.optJSONArray("sections") ?: JSONArray()
            for (index in 0 until array.length()) {
                val section = array.optJSONObject(index) ?: continue
                add(
                    ArtistDetailSection(
                        title = section.optStringOrNull("title"),
                        tracks = decodeTracks(section.optJSONArray("tracks")),
                        albums = buildList {
                            val albums = section.optJSONArray("albums") ?: JSONArray()
                            for (i in 0 until albums.length()) {
                                decodeAlbumPreview(albums.optJSONObject(i))?.let { add(it) }
                            }
                        },
                        artists = buildList {
                            val artists = section.optJSONArray("artists") ?: JSONArray()
                            for (i in 0 until artists.length()) {
                                decodeArtistPreview(artists.optJSONObject(i))?.let { add(it) }
                            }
                        },
                    ),
                )
            }
        }
        return ArtistDetail(
            artist = artist,
            description = item.optStringOrNull("description"),
            subscriberCountText = item.optStringOrNull("subscriberCountText"),
            sections = sections,
        )
    }

    private fun encodeTracks(tracks: List<Track>): JSONArray {
        val array = JSONArray()
        tracks.forEach { array.put(TrackSnapshotCodec.encode(it)) }
        return array
    }

    private fun decodeTracks(array: JSONArray?): List<Track> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                TrackSnapshotCodec.decode(array.optJSONObject(index))?.let { add(it) }
            }
        }
    }

    private fun encodeAlbumPreview(album: AlbumPreview): JSONObject = JSONObject()
        .put("id", album.id)
        .put("title", album.title)
        .put("artist", album.artist)
        .put("artworkUrl", album.artworkUrl ?: JSONObject.NULL)
        .put("year", album.year ?: JSONObject.NULL)
        .put("explicit", album.explicit)

    private fun decodeAlbumPreview(item: JSONObject?): AlbumPreview? {
        if (item == null) return null
        val id = item.optString("id")
        if (id.isBlank()) return null
        return AlbumPreview(
            id = id,
            title = item.optString("title").ifBlank { "Tanpa judul" },
            artist = item.optString("artist").ifBlank { "Artis tidak dikenal" },
            artworkUrl = item.optStringOrNull("artworkUrl"),
            year = if (item.isNull("year")) null else item.optInt("year").takeIf { it > 0 },
            explicit = item.optBoolean("explicit"),
        )
    }

    private fun encodeArtistPreview(artist: ArtistPreview): JSONObject = JSONObject()
        .put("id", artist.id)
        .put("title", artist.title)
        .put("artworkUrl", artist.artworkUrl ?: JSONObject.NULL)
        .put("subtitle", artist.subtitle ?: JSONObject.NULL)

    private fun decodeArtistPreview(item: JSONObject?): ArtistPreview? {
        if (item == null) return null
        val id = item.optString("id")
        if (id.isBlank()) return null
        return ArtistPreview(
            id = id,
            title = item.optString("title").ifBlank { "Tanpa nama" },
            artworkUrl = item.optStringOrNull("artworkUrl"),
            subtitle = item.optStringOrNull("subtitle"),
        )
    }

    private fun JSONObject.optStringOrNull(name: String): String? =
        if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

    private companion object {
        const val FILE_NAME = "tama_detail_cache.json"
        const val MAX_ENTRIES = 40
        const val PERSIST_DEBOUNCE_MS = 1_000L
        const val ALBUM_PREFIX = "album:"
        const val ARTIST_PREFIX = "artist:"
    }
}
