package com.tamamusic.ui.album

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tamamusic.data.repository.MusicRepository
import com.tamamusic.domain.model.AlbumDetail
import com.tamamusic.domain.model.AppResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface AlbumDetailUiState {
    data object Loading : AlbumDetailUiState
    data class Ready(val detail: AlbumDetail) : AlbumDetailUiState
    data class Error(val message: String) : AlbumDetailUiState
}

class AlbumDetailViewModel(
    private val repository: MusicRepository,
    private val albumId: String,
) : ViewModel() {

    private val _state = MutableStateFlow<AlbumDetailUiState>(AlbumDetailUiState.Loading)
    val state: StateFlow<AlbumDetailUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = AlbumDetailUiState.Loading
        viewModelScope.launch {
            _state.value = when (val result = repository.albumDetail(albumId)) {
                is AppResult.Success -> AlbumDetailUiState.Ready(result.value)
                is AppResult.Failure -> AlbumDetailUiState.Error(result.message)
            }
        }
    }

    companion object {
        fun factory(repository: MusicRepository, albumId: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    AlbumDetailViewModel(repository, albumId) as T
            }
    }
}
