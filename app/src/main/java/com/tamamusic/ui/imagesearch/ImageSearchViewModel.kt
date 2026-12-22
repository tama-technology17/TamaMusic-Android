package com.tamamusic.ui.imagesearch

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tamamusic.data.image.ImageSongCandidate
import com.tamamusic.data.image.ImageTextExtractor
import com.tamamusic.data.image.ImageTextRecognizer
import com.tamamusic.data.repository.MusicRepository
import com.tamamusic.domain.model.AppResult
import com.tamamusic.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

sealed interface SongSearchStatus {
    data object Idle : SongSearchStatus
    data object Searching : SongSearchStatus
    data class Found(val track: Track) : SongSearchStatus
    data object NoMatch : SongSearchStatus
    data class Failed(val message: String) : SongSearchStatus
}

data class ImageSearchItem(
    val id: Long,
    val title: String,
    val artist: String = "",
    val status: SongSearchStatus = SongSearchStatus.Idle,
    internal val revision: Long = 0,
) {
    val query: String
        get() = listOf(artist.trim(), title.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
}

data class ImageSearchUiState(
    val imageUri: String? = null,
    val isRecognizing: Boolean = false,
    val ocrError: String? = null,
    val items: List<ImageSearchItem> = emptyList(),
    val isSearching: Boolean = false,
    val searchCompleted: Int = 0,
    val searchTotal: Int = 0,
) {
    val hasSearchableItems: Boolean
        get() = items.any { it.title.isNotBlank() }
}

class ImageSearchViewModel(
    private val recognizer: ImageTextRecognizer,
    private val repository: MusicRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ImageSearchUiState())
    val state: StateFlow<ImageSearchUiState> = _state.asStateFlow()

    private var recognitionJob: Job? = null
    private var recognitionGeneration = 0L
    private var itemIdCounter = 0L
    private var searchSession = 0L

    fun onImageSelected(imageUri: String) {
        if (imageUri.isBlank()) return
        recognitionJob?.cancel()
        searchSession++
        val generation = ++recognitionGeneration
        _state.value = ImageSearchUiState(
            imageUri = imageUri,
            isRecognizing = true,
        )
        recognitionJob = viewModelScope.launch {
            try {
                val page = recognizer.recognize(imageUri)
                val candidates = ImageTextExtractor.extract(page)
                if (generation != recognitionGeneration) return@launch
                _state.update { current ->
                    if (current.imageUri != imageUri) {
                        current
                    } else {
                        current.copy(
                            isRecognizing = false,
                            ocrError = null,
                            items = candidates.map(::toItem),
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.e(TAG, "OCR failed for selected image", error)
                if (generation != recognitionGeneration) return@launch
                _state.update { current ->
                    if (current.imageUri != imageUri) {
                        current
                    } else {
                        current.copy(
                            isRecognizing = false,
                            ocrError = OCR_FAILED_MESSAGE,
                        )
                    }
                }
            }
        }
    }

    fun onTitleChange(itemId: Long, value: String) {
        updateItem(itemId) { item ->
            item.copy(
                title = value,
                status = SongSearchStatus.Idle,
                revision = item.revision + 1,
            )
        }
    }

    fun onArtistChange(itemId: Long, value: String) {
        updateItem(itemId) { item ->
            item.copy(
                artist = value,
                status = SongSearchStatus.Idle,
                revision = item.revision + 1,
            )
        }
    }

    fun onRemove(itemId: Long) {
        _state.update { current ->
            current.copy(items = current.items.filterNot { it.id == itemId })
        }
    }

    fun searchAll() {
        val current = _state.value
        if (current.isRecognizing) return
        val pending = current.items.filter { it.title.isNotBlank() }
        val session = ++searchSession
        if (pending.isEmpty()) {
            _state.update {
                it.copy(
                    items = it.items.map { item ->
                        if (item.status is SongSearchStatus.Searching) {
                            item.copy(status = SongSearchStatus.Idle)
                        } else {
                            item
                        }
                    },
                    isSearching = false,
                    searchCompleted = 0,
                    searchTotal = 0,
                )
            }
            return
        }

        val snapshots = pending.map { item ->
            item.copy(
                status = SongSearchStatus.Searching,
                revision = item.revision + 1,
            )
        }
        val snapshotById = snapshots.associateBy { it.id }
        _state.update { state ->
            state.copy(
                items = state.items.map { item -> snapshotById[item.id] ?: item },
                isSearching = true,
                searchCompleted = 0,
                searchTotal = snapshots.size,
            )
        }

        viewModelScope.launch {
            val semaphore = Semaphore(MAX_CONCURRENT_SEARCHES)
            try {
                kotlinx.coroutines.coroutineScope {
                    snapshots.forEach { snapshot ->
                        launch {
                            semaphore.withPermit {
                                if (searchSession != session) return@withPermit
                                val result = searchQuery(snapshot.query)
                                if (searchSession != session) return@withPermit
                                applySearchResult(snapshot, result)
                                _state.update { state ->
                                    if (searchSession != session) state
                                    else state.copy(
                                        searchCompleted = (state.searchCompleted + 1)
                                            .coerceAtMost(state.searchTotal),
                                    )
                                }
                            }
                        }
                    }
                }
            } finally {
                if (searchSession == session) {
                    _state.update { state ->
                        state.copy(
                            isSearching = false,
                            searchCompleted = state.searchTotal,
                        )
                    }
                }
            }
        }
    }

    fun retryItem(itemId: Long) {
        val item = _state.value.items.firstOrNull { it.id == itemId } ?: return
        if (item.title.isBlank()) return
        val revision = item.revision + 1
        val snapshot = item.copy(status = SongSearchStatus.Searching, revision = revision)
        _state.update { state ->
            state.copy(
                items = state.items.map { if (it.id == itemId) snapshot else it },
            )
        }
        viewModelScope.launch {
            val result = searchQuery(snapshot.query)
            applySearchResult(snapshot, result)
        }
    }

    private fun updateItem(itemId: Long, transform: (ImageSearchItem) -> ImageSearchItem) {
        _state.update { state ->
            state.copy(
                items = state.items.map { if (it.id == itemId) transform(it) else it },
            )
        }
    }

    private suspend fun searchQuery(query: String): AppResult<List<Track>> =
        repository.searchSongs(query)

    private fun applySearchResult(
        snapshot: ImageSearchItem,
        result: AppResult<List<Track>>,
    ) {
        _state.update { current ->
            val existing = current.items.firstOrNull { it.id == snapshot.id }
            if (existing == null || existing.revision != snapshot.revision) {
                return@update current
            }
            val status = when (result) {
                is AppResult.Success -> result.value.firstOrNull()
                    ?.let { SongSearchStatus.Found(it) }
                    ?: SongSearchStatus.NoMatch
                is AppResult.Failure -> SongSearchStatus.Failed(result.message)
            }
            current.copy(
                items = current.items.map { item ->
                    if (item.id == snapshot.id) item.copy(status = status) else item
                },
            )
        }
    }

    private fun toItem(candidate: ImageSongCandidate): ImageSearchItem =
        ImageSearchItem(
            id = ++itemIdCounter,
            title = candidate.title.trim(),
            artist = candidate.artist.trim(),
        )

    override fun onCleared() {
        recognitionJob?.cancel()
        recognizer.close()
        super.onCleared()
    }

    companion object {
        private const val TAG = "ImageSearch"
        private const val MAX_CONCURRENT_SEARCHES = 3
        private const val OCR_FAILED_MESSAGE =
            "Teks pada gambar tidak bisa dibaca. Coba gambar lain."

        fun factory(
            recognizer: ImageTextRecognizer,
            repository: MusicRepository,
        ): ViewModelProvider.Factory = factory(repository) { recognizer }

        fun factory(
            repository: MusicRepository,
            recognizerFactory: () -> ImageTextRecognizer,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ImageSearchViewModel(recognizerFactory(), repository) as T
            }
    }
}
