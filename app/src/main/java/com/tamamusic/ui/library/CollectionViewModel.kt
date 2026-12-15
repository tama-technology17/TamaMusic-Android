package com.tamamusic.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tamamusic.data.local.LibraryData
import com.tamamusic.data.local.LibraryStore
import com.tamamusic.data.local.ListeningHistoryStore
import com.tamamusic.data.local.TrackCacheStore
import com.tamamusic.domain.model.ListeningEvent
import com.tamamusic.domain.model.SIGNAL_PLAY
import com.tamamusic.domain.model.Track
import com.tamamusic.player.PlayerManager
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface CollectionKind {
    data object Favorites : CollectionKind
    data object Recent : CollectionKind
    data object MostPlayed : CollectionKind
    data class Playlist(val playlistId: String) : CollectionKind
}

internal fun ListeningEvent.toTrackSnapshot(): Track? {
    if (trackId.isBlank()) return null
    return Track(
        id = trackId,
        title = title.ifBlank { "Tanpa judul" },
        artist = artist.ifBlank { "Artis tidak dikenal" },
        artistId = artistId,
        album = album,
        albumId = albumId,
        artworkUrl = artworkUrl,
        durationSeconds = durationSeconds ?: durationMs.takeIf { it > 0 }?.div(1000L)?.toInt(),
        explicit = false,
    )
}

internal fun recentTracks(events: List<ListeningEvent>): List<Track> =
    events.filter { it.signal == SIGNAL_PLAY }
        .asReversed()
        .mapNotNull { it.toTrackSnapshot() }
        .distinctBy { it.id }
        .take(30)

/** Moves one element; out-of-range indices return the list unchanged. */
internal fun reorderTracks(tracks: List<Track>, fromIndex: Int, toIndex: Int): List<Track> {
    if (fromIndex !in tracks.indices || toIndex !in tracks.indices || fromIndex == toIndex) {
        return tracks
    }
    val mutable = tracks.toMutableList()
    mutable.add(toIndex, mutable.removeAt(fromIndex))
    return mutable
}

/** Local playlist search: case-insensitive match on title, artist or album.
 *  A blank query returns the list untouched (same instance order). */
internal fun filterPlaylistTracks(tracks: List<Track>, query: String): List<Track> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return tracks
    return tracks.filter { track ->
        track.title.lowercase().contains(needle) ||
            track.artist.lowercase().contains(needle) ||
            track.album.orEmpty().lowercase().contains(needle)
    }
}

internal fun mostPlayedTracks(events: List<ListeningEvent>): List<Track> {
    val playable = events.filter { it.signal == SIGNAL_PLAY && it.playedMs >= 10_000L }
    val counts = playable.groupingBy { it.trackId }.eachCount()
    val latestById = playable.associateBy { it.trackId }
    return counts.entries
        .sortedWith(
            compareByDescending<Map.Entry<String, Int>> { it.value }
                .thenByDescending { latestById[it.key]?.timestampMs ?: 0L },
        )
        .take(30)
        .mapNotNull { latestById[it.key]?.toTrackSnapshot() }
}

class CollectionViewModel(
    private val store: LibraryStore,
    historyStore: ListeningHistoryStore,
    private val kind: CollectionKind,
    private val trackCacheStore: TrackCacheStore? = null,
    private val playerManager: PlayerManager? = null,
) : ViewModel() {

    val libraryState: StateFlow<LibraryData> = store.libraryFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LibraryData(),
    )

    val playlistState: StateFlow<com.tamamusic.data.local.UserPlaylist?> =
        store.libraryFlow.map { data ->
            (kind as? CollectionKind.Playlist)?.let { playlistKind ->
                data.playlists.firstOrNull { it.id == playlistKind.playlistId }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = null,
        )

    val tracks: StateFlow<List<Track>> = combine(store.libraryFlow, historyStore.eventsFlow) { library, events ->
        val raw = when (kind) {
            CollectionKind.Favorites -> library.favorites
            CollectionKind.Recent -> recentTracks(events)
            CollectionKind.MostPlayed -> mostPlayedTracks(events)
            is CollectionKind.Playlist -> library.playlists
                .firstOrNull { it.id == kind.playlistId }?.tracks.orEmpty()
        }
        // Enrich snapshots (notably imported tracks that arrived without
        // artwork) from everything seen before, same as repository paths.
        val cache = trackCacheStore ?: return@combine raw
        raw.map { track -> cache.mergeInto(track) }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList(),
    )

    /**
     * Reorders the opened playlist: persist first (the UI list follows the
     * store emission), then sync the live player queue to the same order.
     */
    suspend fun move(fromIndex: Int, toIndex: Int) {
        val playlistKind = kind as? CollectionKind.Playlist ?: return
        val current = tracks.value
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) {
            return
        }
        val orderedIds = reorderTracks(current, fromIndex, toIndex).map { it.id }
        store.moveInPlaylist(playlistKind.playlistId, fromIndex, toIndex)
        playerManager?.syncQueueOrder(orderedIds)
    }

    fun remove(track: Track) {
        val playlistKind = kind as? CollectionKind.Playlist ?: return
        viewModelScope.launch { store.removeFromPlaylist(playlistKind.playlistId, track.id) }
    }

    fun rename(name: String) {
        val playlistKind = kind as? CollectionKind.Playlist ?: return
        viewModelScope.launch { store.renamePlaylist(playlistKind.playlistId, name) }
    }

    fun delete(onDeleted: () -> Unit) {
        val playlistKind = kind as? CollectionKind.Playlist ?: return
        viewModelScope.launch {
            store.deletePlaylist(playlistKind.playlistId)
            onDeleted()
        }
    }

    companion object {
        fun factory(
            store: LibraryStore,
            historyStore: ListeningHistoryStore,
            kind: CollectionKind,
            trackCacheStore: TrackCacheStore? = null,
            playerManager: PlayerManager? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                CollectionViewModel(store, historyStore, kind, trackCacheStore, playerManager) as T
        }
    }
}
