package com.tamamusic.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tamamusic.data.local.LibraryData
import com.tamamusic.data.local.LibraryStore
import com.tamamusic.data.local.ListeningHistoryStore
import com.tamamusic.domain.model.Track
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(
    private val store: LibraryStore,
    historyStore: ListeningHistoryStore,
) : ViewModel() {

    val libraryState: StateFlow<LibraryData> = store.libraryFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LibraryData(),
    )

    val recentTracks: StateFlow<List<Track>> = historyStore.eventsFlow
        .map { recentTracks(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList(),
        )

    val mostPlayedTracks: StateFlow<List<Track>> = historyStore.eventsFlow
        .map { mostPlayedTracks(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList(),
        )

    fun createPlaylist(name: String) {
        viewModelScope.launch { store.createPlaylist(name) }
    }

    fun renamePlaylist(playlistId: String, name: String) {
        viewModelScope.launch { store.renamePlaylist(playlistId, name) }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch { store.deletePlaylist(playlistId) }
    }

    companion object {
        fun factory(
            store: LibraryStore,
            historyStore: ListeningHistoryStore,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                LibraryViewModel(store, historyStore) as T
        }
    }
}
