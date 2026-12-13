package com.tamamusic.ui.artist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tamamusic.data.repository.MusicRepository
import com.tamamusic.domain.model.AppResult
import com.tamamusic.domain.model.ArtistDetail
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ArtistDetailUiState {
    data object Loading : ArtistDetailUiState
    data class Ready(val detail: ArtistDetail) : ArtistDetailUiState
    data class Error(val message: String) : ArtistDetailUiState
}

class ArtistDetailViewModel(
    private val repository: MusicRepository,
    private val artistId: String,
) : ViewModel() {

    private val _state = MutableStateFlow<ArtistDetailUiState>(ArtistDetailUiState.Loading)
    val state: StateFlow<ArtistDetailUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = ArtistDetailUiState.Loading
        viewModelScope.launch {
            _state.value = when (val result = repository.artistDetail(artistId)) {
                is AppResult.Success -> ArtistDetailUiState.Ready(result.value)
                is AppResult.Failure -> ArtistDetailUiState.Error(result.message)
            }
        }
    }

    companion object {
        fun factory(repository: MusicRepository, artistId: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ArtistDetailViewModel(repository, artistId) as T
            }
    }
}
