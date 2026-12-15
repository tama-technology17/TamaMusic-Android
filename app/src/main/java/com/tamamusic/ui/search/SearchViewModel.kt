package com.tamamusic.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tamamusic.data.local.PreferencesStore
import com.tamamusic.data.repository.MusicRepository
import com.tamamusic.domain.model.AppResult
import com.tamamusic.domain.model.Track
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val isLoading: Boolean = false,
    val results: List<Track> = emptyList(),
    val hasSearched: Boolean = false,
    val errorMessage: String? = null,
    val recentSearches: List<String> = emptyList(),
)

@OptIn(FlowPreview::class)
class SearchViewModel(
    private val repository: MusicRepository,
    private val preferencesStore: PreferencesStore? = null,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    init {
        preferencesStore?.let { store ->
            viewModelScope.launch {
                store.recentSearchesFlow.collect { recent ->
                    _state.update { it.copy(recentSearches = recent) }
                }
            }
        }
        viewModelScope.launch {
            _query
                .debounce(SEARCH_DEBOUNCE_MS)
                .map(String::trim)
                .distinctUntilChanged()
                .collectLatest { query ->
                    if (query.isEmpty()) {
                        _state.update {
                            it.copy(
                                query = "",
                                isLoading = false,
                                results = emptyList(),
                                hasSearched = false,
                                errorMessage = null,
                            )
                        }
                        return@collectLatest
                    }

                    _state.update {
                        it.copy(
                            query = query,
                            isLoading = true,
                            errorMessage = null,
                        )
                    }

                    showCachedResults(query)

                    when (val result = repository.searchSongs(query)) {
                        is AppResult.Success -> {
                            preferencesStore?.addRecentSearch(query)
                            _state.update {
                            if (it.query != query) {
                                it
                            } else {
                                it.copy(
                                    isLoading = false,
                                    results = result.value,
                                    hasSearched = true,
                                    errorMessage = null,
                                )
                            }
                            }
                        }

                        is AppResult.Failure -> _state.update {
                            if (it.query != query) {
                                it
                            } else if (it.results.isNotEmpty()) {
                                // Cached results are already on screen; a
                                // failed refresh should not blank them.
                                it.copy(
                                    isLoading = false,
                                    hasSearched = true,
                                    errorMessage = null,
                                )
                            } else {
                                it.copy(
                                    isLoading = false,
                                    results = emptyList(),
                                    hasSearched = true,
                                    errorMessage = result.message,
                                )
                            }
                        }
                    }
                }
        }
    }

    /**
     * Shows the last ranked results for [query] instantly while the network
     * search runs underneath (stale-while-revalidate).
     */
    private suspend fun showCachedResults(query: String) {
        val cached = repository.cachedSearchResults(query)
        if (cached.isNullOrEmpty()) return
        _state.update {
            if (it.query != query) {
                it
            } else {
                it.copy(
                    results = cached,
                    isLoading = true,
                    hasSearched = true,
                    errorMessage = null,
                )
            }
        }
    }

    fun onQueryChange(value: String) {
        _query.value = value
        if (value.isBlank()) {
            _state.update {
                it.copy(
                    query = "",
                    isLoading = false,
                    results = emptyList(),
                    hasSearched = false,
                    errorMessage = null,
                )
            }
        } else {
            _state.update { it.copy(query = value) }
        }
    }

    fun retry() {
        val current = _state.value.query.trim()
        if (current.isEmpty()) return
        _query.value = current
        _state.update { it.copy(isLoading = true, errorMessage = null) }
        viewModelScope.launch {
            if (_state.value.query.trim() == current) showCachedResults(current)
            when (val result = repository.searchSongs(current)) {
                is AppResult.Success -> {
                    if (_state.value.query.trim() == current) {
                        preferencesStore?.addRecentSearch(current)
                    }
                    _state.update {
                        if (it.query.trim() != current) {
                            it
                        } else {
                            it.copy(
                                isLoading = false,
                                results = result.value,
                                hasSearched = true,
                                errorMessage = null,
                            )
                        }
                    }
                }

                is AppResult.Failure -> _state.update {
                    if (it.query.trim() != current) {
                        it
                    } else if (it.results.isNotEmpty()) {
                        it.copy(isLoading = false, hasSearched = true, errorMessage = null)
                    } else {
                        it.copy(
                            isLoading = false,
                            results = emptyList(),
                            hasSearched = true,
                            errorMessage = result.message,
                        )
                    }
                }
            }
        }
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 450L

        fun factory(
            repository: MusicRepository,
            preferencesStore: PreferencesStore? = null,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    SearchViewModel(repository, preferencesStore) as T
            }
    }
}
