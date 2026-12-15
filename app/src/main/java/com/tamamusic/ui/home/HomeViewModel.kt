package com.tamamusic.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tamamusic.data.local.ListeningHistoryStore
import com.tamamusic.data.repository.MusicRepository
import com.tamamusic.domain.model.AppResult
import com.tamamusic.domain.model.HomeSection
import com.tamamusic.domain.model.ListeningEvent
import com.tamamusic.domain.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface HomeUiState {
    data object Loading : HomeUiState
    data class Ready(
        val sections: List<HomeSection>,
        val isRefreshing: Boolean = false,
    ) : HomeUiState

    data class Error(val message: String) : HomeUiState
}

data class ContinueItem(
    val track: Track,
    val progress: Float,
    val completed: Boolean,
    val lastPlayedMs: Long,
)

class HomeViewModel(
    private val repository: MusicRepository,
    private val historyStore: ListeningHistoryStore? = null,
) : ViewModel() {

    private val _state = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    /**
     * Recently played tracks, newest first, deduplicated by track id. The real
     * progress from the listening history drives the resume cards, so no fake
     * percentage is ever displayed.
     */
    val continueItems: StateFlow<List<ContinueItem>> = historyStore?.eventsFlow
        ?.map { events ->
            events.asReversed()
                .distinctBy { it.trackId }
                .take(8)
                .map { event ->
                    val total = event.durationMs.takeIf { it > 0L }
                        ?: event.durationSeconds?.times(1_000L)
                        ?: 0L
                    val progress = if (total > 0L) {
                        (event.playedMs.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    ContinueItem(
                        track = event.toTrack(),
                        progress = progress,
                        completed = event.completed || progress >= 0.95f,
                        lastPlayedMs = event.timestampMs,
                    )
                }
        }
        ?.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList<ContinueItem>(),
        )
        ?: MutableStateFlow(emptyList<ContinueItem>()).asStateFlow()

    @Volatile
    private var historyDirty = false

    private var loadJob: Job? = null

    @Volatile
    private var refreshEpoch = 0

    init {
        load()
        historyStore?.let { store ->
            viewModelScope.launch {
                store.versionFlow
                    .distinctUntilChanged()
                    .drop(1)
                    .collect { historyDirty = true }
            }
        }
    }

    fun load(refresh: Boolean = false) {
        loadJob?.cancel()
        val current = _state.value
        if (refresh) {
            refreshEpoch += 1
            if (current is HomeUiState.Ready) {
                _state.value = current.copy(isRefreshing = true)
            }
        } else if (current !is HomeUiState.Ready) {
            _state.value = HomeUiState.Loading
        }
        historyDirty = false
        val epoch = refreshEpoch

        loadJob = viewModelScope.launch {
            // Paint the last saved payload immediately (still marked as
            // refreshing) so a cold start never sits on the skeleton while
            // the network aggregation runs.
            if (_state.value !is HomeUiState.Ready) {
                val cached = repository.cachedHomeSections()
                if (cached.isNotEmpty()) {
                    _state.value = HomeUiState.Ready(cached, isRefreshing = true)
                }
            }
            _state.value = when (val result = repository.homeSections(epoch)) {
                is AppResult.Success -> {
                    if (result.value.isEmpty()) {
                        if (refresh && current is HomeUiState.Ready) {
                            current.copy(isRefreshing = false)
                        } else {
                            HomeUiState.Error("Belum ada rekomendasi untuk saat ini.")
                        }
                    } else {
                        HomeUiState.Ready(result.value)
                    }
                }

                is AppResult.Failure -> {
                    if (refresh && current is HomeUiState.Ready) {
                        current.copy(isRefreshing = false)
                    } else {
                        HomeUiState.Error(result.message)
                    }
                }
            }
        }
    }

    fun refreshIfDirty() {
        if (historyDirty && _state.value is HomeUiState.Ready) {
            load(refresh = true)
        }
    }

    companion object {
        fun factory(
            repository: MusicRepository,
            historyStore: ListeningHistoryStore? = null,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    HomeViewModel(repository, historyStore) as T
            }
    }
}

private fun ListeningEvent.toTrack(): Track = Track(
    id = trackId,
    title = title.takeIf { it.isNotBlank() } ?: "Tanpa judul",
    artist = artist.takeIf { it.isNotBlank() } ?: "Artis tidak dikenal",
    artistId = artistId,
    album = album,
    albumId = albumId,
    artworkUrl = artworkUrl,
    durationSeconds = durationSeconds?.takeIf { it > 0 },
)
