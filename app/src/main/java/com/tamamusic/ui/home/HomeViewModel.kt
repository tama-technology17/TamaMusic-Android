package com.tamamusic.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tamamusic.data.local.ListeningHistoryStore
import com.tamamusic.data.repository.MusicRepository
import com.tamamusic.domain.model.AppResult
import com.tamamusic.domain.model.HomeSection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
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

class HomeViewModel(
    private val repository: MusicRepository,
    historyStore: ListeningHistoryStore? = null,
) : ViewModel() {

    private val _state = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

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
