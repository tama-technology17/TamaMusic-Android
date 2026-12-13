package com.tamamusic.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tamamusic.data.local.LibraryData
import com.tamamusic.data.local.LibraryStore
import com.tamamusic.data.local.ListeningHistoryStore
import com.tamamusic.domain.model.ListeningEvent
import com.tamamusic.domain.model.SIGNAL_PLAY
import com.tamamusic.domain.model.Track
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
        when (kind) {
            CollectionKind.Favorites -> library.favorites
            CollectionKind.Recent -> recentTracks(events)
            CollectionKind.MostPlayed -> mostPlayedTracks(events)
            is CollectionKind.Playlist -> library.playlists
                .firstOrNull { it.id == kind.playlistId }?.tracks.orEmpty()
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList(),
    )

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
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                CollectionViewModel(store, historyStore, kind) as T
        }
    }
}
