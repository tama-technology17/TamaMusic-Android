package com.tamamusic.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tamamusic.data.download.DownloadStatus
import com.tamamusic.data.download.OfflineStore
import com.tamamusic.data.download.OfflineTrack
import com.tamamusic.data.local.LibraryData
import com.tamamusic.data.local.LibraryStore
import com.tamamusic.data.local.ListeningHistoryStore
import com.tamamusic.data.local.TrackCacheStore
import com.tamamusic.domain.model.ListeningEvent
import com.tamamusic.domain.model.SIGNAL_PLAY
import com.tamamusic.domain.model.Track
import com.tamamusic.player.PlayerManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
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
    data object Downloads : CollectionKind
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
    private val offlineStore: OfflineStore? = null,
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

    /** Live queue state, so bulk download UI can show progress. */
    val downloadStatuses: StateFlow<Map<String, DownloadStatus>> =
        offlineStore?.statuses ?: MutableStateFlow(emptyMap())

    private val storedTracks: StateFlow<List<Track>> = combine(
        store.libraryFlow,
        historyStore.eventsFlow,
        offlineStore?.entries ?: MutableStateFlow<List<OfflineTrack>>(emptyList()),
    ) { library, events, downloads ->
        val raw = when (kind) {
            CollectionKind.Favorites -> library.favorites
            CollectionKind.Recent -> recentTracks(events)
            CollectionKind.MostPlayed -> mostPlayedTracks(events)
            // Newest download first: the track just saved is the one the user
            // is most likely looking for.
            CollectionKind.Downloads -> downloads.asReversed().map { it.track }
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

    // Optimistic drag order. Stepwise drag indices must apply to a list that
    // updates synchronously; going through the async store per step/corrupting
    // the persisted order on multi-position drags. Cleared on commit.
    private val localOrder = MutableStateFlow<List<Track>?>(null)

    val tracks: StateFlow<List<Track>> = storedTracks
        .combine(localOrder) { stored, local -> local ?: stored }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList(),
        )

    /**
     * One drag step: applies synchronously to the optimistic local order and
     * syncs the live player queue. Persistence happens once, on drag end
     * ([commitReorder]), so intermediate async store emissions can never
     * scramble the indices of the next step.
     */
    fun move(fromIndex: Int, toIndex: Int) {
        val playlistKind = kind as? CollectionKind.Playlist ?: return
        val current = localOrder.value ?: storedTracks.value
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) {
            return
        }
        val reordered = reorderTracks(current, fromIndex, toIndex)
        localOrder.value = reordered
        playerManager?.syncQueueOrder(reordered.map { it.id })
    }

    /** Persists the optimistic drag order in one store edit. */
    fun commitReorder() {
        val playlistKind = kind as? CollectionKind.Playlist ?: return
        val local = localOrder.value ?: return
        viewModelScope.launch {
            store.reorderPlaylist(playlistKind.playlistId, local.map { it.id })
            // Keep showing the optimistic order until the store emission
            // catches up; clearing immediately snaps the list back to the
            // pre-drag order and then jumps again when the write lands.
            var attempts = 0
            while (attempts < 20 && storedTracks.value.map { it.id } != local.map { it.id }) {
                delay(100L)
                attempts++
            }
            if (localOrder.value === local) {
                localOrder.value = null
            }
        }
    }

    fun remove(track: Track) {
        when (kind) {
            is CollectionKind.Playlist ->
                viewModelScope.launch { store.removeFromPlaylist(kind.playlistId, track.id) }
            CollectionKind.Downloads ->
                viewModelScope.launch { offlineStore?.remove(track.id) }
            else -> Unit
        }
    }

    /** Queues [tracks] for offline download; already saved ones are skipped. */
    fun downloadAll(tracks: List<Track>) {
        offlineStore?.enqueue(tracks)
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
            offlineStore: OfflineStore? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                CollectionViewModel(
                    store,
                    historyStore,
                    kind,
                    trackCacheStore,
                    playerManager,
                    offlineStore,
                ) as T
        }
    }
}
