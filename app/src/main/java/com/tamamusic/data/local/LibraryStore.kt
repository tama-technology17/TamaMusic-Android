package com.tamamusic.data.local

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.preferencesDataStore
import com.tamamusic.domain.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.libraryDataStore by preferencesDataStore(name = "tama_library", corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() })

data class UserPlaylist(
    val id: String,
    val name: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val tracks: List<Track>,
)

data class LibraryData(
    val playlists: List<UserPlaylist> = emptyList(),
    val favorites: List<Track> = emptyList(),
)

/**
 * Local-only library (favorites + user playlists) in DataStore JSON.
 * Track snapshots are stored so the library can render offline; playback
 * itself still streams over the network.
 */
class LibraryStore(context: Context) {

    private val dataStore = context.applicationContext.libraryDataStore

    val libraryFlow: Flow<LibraryData> =
        dataStore.data
            .catch { error ->
                if (error is CorruptionException) emit(emptyPreferences()) else throw error
            }
            .map { preferences -> decode(preferences[LIBRARY_KEY].orEmpty()) }
            .flowOn(Dispatchers.Default)

    suspend fun library(): LibraryData = libraryFlow.first()

    suspend fun toggleFavorite(track: Track): Boolean {
        var nowFavorite = false
        dataStore.edit { preferences ->
            val current = decodeOrNull(preferences[LIBRARY_KEY].orEmpty()) ?: return@edit
            val exists = current.favorites.any { it.id == track.id }
            val favorites = if (exists) {
                current.favorites.filterNot { it.id == track.id }
            } else {
                listOf(track) + current.favorites
            }
            nowFavorite = !exists
            preferences[LIBRARY_KEY] = encode(current.copy(favorites = favorites))
        }
        return nowFavorite
    }

    suspend fun createPlaylist(name: String): String? {
        val playlistId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        var created = false
        dataStore.edit { preferences ->
            val current = decodeOrNull(preferences[LIBRARY_KEY].orEmpty()) ?: return@edit
            val playlist = UserPlaylist(
                id = playlistId,
                name = name.trim().ifBlank { "Playlist baru" },
                createdAtMs = now,
                updatedAtMs = now,
                tracks = emptyList(),
            )
            preferences[LIBRARY_KEY] = encode(current.copy(playlists = current.playlists + playlist))
            created = true
        }
        return if (created) playlistId else null
    }

    suspend fun renamePlaylist(playlistId: String, name: String) {
        dataStore.edit { preferences ->
            val current = decodeOrNull(preferences[LIBRARY_KEY].orEmpty()) ?: return@edit
            val updated = current.playlists.map { playlist ->
                if (playlist.id == playlistId) {
                    playlist.copy(
                        name = name.trim().ifBlank { playlist.name },
                        updatedAtMs = System.currentTimeMillis(),
                    )
                } else {
                    playlist
                }
            }
            preferences[LIBRARY_KEY] = encode(current.copy(playlists = updated))
        }
    }

    suspend fun deletePlaylist(playlistId: String) {
        dataStore.edit { preferences ->
            val current = decodeOrNull(preferences[LIBRARY_KEY].orEmpty()) ?: return@edit
            preferences[LIBRARY_KEY] = encode(
                current.copy(playlists = current.playlists.filterNot { it.id == playlistId }),
            )
        }
    }

    suspend fun addToPlaylist(playlistId: String, track: Track) {
        dataStore.edit { preferences ->
            val current = decodeOrNull(preferences[LIBRARY_KEY].orEmpty()) ?: return@edit
            val updated = current.playlists.map { playlist ->
                if (playlist.id == playlistId && playlist.tracks.none { it.id == track.id }) {
                    playlist.copy(
                        tracks = playlist.tracks + track,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                } else {
                    playlist
                }
            }
            preferences[LIBRARY_KEY] = encode(current.copy(playlists = updated))
        }
    }

    suspend fun removeFromPlaylist(playlistId: String, trackId: String) {
        dataStore.edit { preferences ->
            val current = decodeOrNull(preferences[LIBRARY_KEY].orEmpty()) ?: return@edit
            val updated = current.playlists.map { playlist ->
                if (playlist.id == playlistId) {
                    playlist.copy(
                        tracks = playlist.tracks.filterNot { it.id == trackId },
                        updatedAtMs = System.currentTimeMillis(),
                    )
                } else {
                    playlist
                }
            }
            preferences[LIBRARY_KEY] = encode(current.copy(playlists = updated))
        }
    }

    suspend fun moveInPlaylist(playlistId: String, fromIndex: Int, toIndex: Int) {
        dataStore.edit { preferences ->
            val current = decodeOrNull(preferences[LIBRARY_KEY].orEmpty()) ?: return@edit
            val updated = current.playlists.map { playlist ->
                if (playlist.id == playlistId && fromIndex in playlist.tracks.indices && toIndex in playlist.tracks.indices) {
                    val mutable = playlist.tracks.toMutableList()
                    val moved = mutable.removeAt(fromIndex)
                    mutable.add(toIndex, moved)
                    playlist.copy(tracks = mutable, updatedAtMs = System.currentTimeMillis())
                } else {
                    playlist
                }
            }
            preferences[LIBRARY_KEY] = encode(current.copy(playlists = updated))
        }
    }

    /** Creates a playlist with [tracks] in a single edit (import path). */
    suspend fun createPlaylistWithTracks(name: String, tracks: List<Track>): String? {
        val playlistId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val deduped = tracks.distinctBy { it.id }
        var created = false
        dataStore.edit { preferences ->
            val current = decodeOrNull(preferences[LIBRARY_KEY].orEmpty()) ?: return@edit
            val playlist = UserPlaylist(
                id = playlistId,
                name = name.trim().ifBlank { "Playlist baru" },
                createdAtMs = now,
                updatedAtMs = now,
                tracks = deduped,
            )
            preferences[LIBRARY_KEY] = encode(current.copy(playlists = current.playlists + playlist))
            created = true
        }
        return if (created) playlistId else null
    }

    /** Adds every not-yet-present track in one edit; returns how many were added. */
    suspend fun addTracksToPlaylist(playlistId: String, tracks: List<Track>): Int {
        var added = 0
        dataStore.edit { preferences ->
            val current = decodeOrNull(preferences[LIBRARY_KEY].orEmpty()) ?: return@edit
            val updated = current.playlists.map { playlist ->
                if (playlist.id != playlistId) {
                    playlist
                } else {
                    val existingIds = playlist.tracks.map { it.id }.toSet()
                    val fresh = tracks.filter { it.id !in existingIds }.distinctBy { it.id }
                    added = fresh.size
                    if (fresh.isEmpty()) {
                        playlist
                    } else {
                        playlist.copy(
                            tracks = playlist.tracks + fresh,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    }
                }
            }
            preferences[LIBRARY_KEY] = encode(current.copy(playlists = updated))
        }
        return added
    }

    /** Unions [tracks] into favorites (never toggles off); returns added count. */
    suspend fun ensureFavorites(tracks: List<Track>): Int {
        var added = 0
        dataStore.edit { preferences ->
            val current = decodeOrNull(preferences[LIBRARY_KEY].orEmpty()) ?: return@edit
            val existingIds = current.favorites.map { it.id }.toSet()
            val fresh = tracks.filter { it.id !in existingIds }.distinctBy { it.id }
            added = fresh.size
            preferences[LIBRARY_KEY] = encode(
                current.copy(favorites = fresh + current.favorites),
            )
        }
        return added
    }

    /** Replaces a playlist's order with [orderedIds] in a single edit. */
    suspend fun reorderPlaylist(playlistId: String, orderedIds: List<String>) {
        dataStore.edit { preferences ->
            val current = decodeOrNull(preferences[LIBRARY_KEY].orEmpty()) ?: return@edit
            val updated = current.playlists.map { playlist ->
                if (playlist.id != playlistId) {
                    playlist
                } else {
                    val byId = playlist.tracks.associateBy { it.id }
                    val reordered = orderedIds.mapNotNull { byId[it] }
                    if (reordered.size == playlist.tracks.size) {
                        playlist.copy(
                            tracks = reordered,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    } else {
                        playlist
                    }
                }
            }
            preferences[LIBRARY_KEY] = encode(current.copy(playlists = updated))
        }
    }

    private fun encode(data: LibraryData): String {
        val playlistsArray = JSONArray()
        data.playlists.forEach { playlist ->
            val tracksArray = JSONArray()
            playlist.tracks.forEach { tracksArray.put(TrackSnapshotCodec.encode(it)) }
            playlistsArray.put(
                JSONObject()
                    .put("id", playlist.id)
                    .put("name", playlist.name)
                    .put("createdAtMs", playlist.createdAtMs)
                    .put("updatedAtMs", playlist.updatedAtMs)
                    .put("tracks", tracksArray),
            )
        }
        val favoritesArray = JSONArray()
        data.favorites.forEach { favoritesArray.put(TrackSnapshotCodec.encode(it)) }
        return JSONObject()
            .put("playlists", playlistsArray)
            .put("favorites", favoritesArray)
            .toString()
    }

    private fun decode(raw: String): LibraryData = decodeOrNull(raw) ?: LibraryData()

    /**
     * Null only when a non-blank blob fails to parse. Write paths bail out on
     * null instead of encoding over the unreadable blob, which would
     * permanently destroy the library after a one-off corruption event.
     */
    private fun decodeOrNull(raw: String): LibraryData? {
        if (raw.isBlank()) return LibraryData()
        return try {
            val root = JSONObject(raw)
            val playlists = buildList {
                val array = root.optJSONArray("playlists") ?: JSONArray()
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id")
                    if (id.isBlank()) continue
                    val tracksArray = item.optJSONArray("tracks") ?: JSONArray()
                    val tracks = buildList {
                        for (trackIndex in 0 until tracksArray.length()) {
                            TrackSnapshotCodec.decode(tracksArray.optJSONObject(trackIndex))?.let { add(it) }
                        }
                    }
                    add(
                        UserPlaylist(
                            id = id,
                            name = item.optString("name").ifBlank { "Playlist" },
                            createdAtMs = item.optLong("createdAtMs"),
                            updatedAtMs = item.optLong("updatedAtMs"),
                            tracks = tracks,
                        ),
                    )
                }
            }
            val favorites = buildList {
                val array = root.optJSONArray("favorites") ?: JSONArray()
                for (index in 0 until array.length()) {
                    TrackSnapshotCodec.decode(array.optJSONObject(index))?.let { add(it) }
                }
            }
            LibraryData(playlists = playlists, favorites = favorites)
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        val LIBRARY_KEY = stringPreferencesKey("library_json_v1")
    }
}
