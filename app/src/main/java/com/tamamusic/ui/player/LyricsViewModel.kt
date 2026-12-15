package com.tamamusic.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tamamusic.data.local.LyricsStore
import com.tamamusic.data.lyrics.DEFAULT_LYRICS_ORDER
import com.tamamusic.data.lyrics.LYRICS_PROVIDER_DESCRIPTORS
import com.tamamusic.data.lyrics.LyricsManager
import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface LyricsUiState {
    data object Loading : LyricsUiState
    data class Ready(val document: LyricsDocument) : LyricsUiState
    data class Error(val message: String) : LyricsUiState
}

class LyricsViewModel(
    private val manager: LyricsManager,
    private val store: LyricsStore,
    private val request: LyricsRequest,
) : ViewModel() {

    private val _state = MutableStateFlow<LyricsUiState>(LyricsUiState.Loading)
    val state: StateFlow<LyricsUiState> = _state.asStateFlow()

    private var loadJob: Job? = null

    init {
        load()
    }

    fun load(forceRefresh: Boolean = false) {
        // Supersede any slower earlier resolve: only the latest load may
        // publish, otherwise provider choice/reload races show stale docs.
        loadJob?.cancel()
        _state.value = LyricsUiState.Loading
        loadJob = viewModelScope.launch {
            _state.value = try {
                LyricsUiState.Ready(manager.resolve(request, forceRefresh = forceRefresh))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                LyricsUiState.Error(error.message ?: "Lirik tidak ditemukan.")
            }
        }
    }

    fun useAuto() {
        viewModelScope.launch {
            store.setAuto()
            load(forceRefresh = true)
        }
    }

    fun chooseProvider(providerId: String, forThisTrackOnly: Boolean, allowFallback: Boolean) {
        viewModelScope.launch {
            if (forThisTrackOnly) {
                store.setTrackOverride(request.trackId, providerId)
                store.setAllowFallbackWhenManual(allowFallback)
            } else {
                store.setManualDefault(providerId, allowFallback)
            }
            load(forceRefresh = true)
        }
    }

    fun setAllowFallback(allowFallback: Boolean) {
        viewModelScope.launch { store.setAllowFallbackWhenManual(allowFallback) }
    }

    fun moveProvider(providerId: String, up: Boolean) {
        viewModelScope.launch {
            val preferences = store.preferences()
            val availableIds = LYRICS_PROVIDER_DESCRIPTORS.filter { it.available }.map { it.id }
            val order = mutableListOf<String>()
            preferences.providerOrder.forEach { id ->
                if (id in availableIds && id !in order) order += id
            }
            DEFAULT_LYRICS_ORDER.forEach { id ->
                if (id in availableIds && id !in order) order += id
            }
            val index = order.indexOf(providerId)
            if (index < 0) return@launch
            val target = if (up) index - 1 else index + 1
            if (target !in order.indices) return@launch
            val moved = order.removeAt(index)
            order.add(target, moved)
            store.setProviderOrder(order)
        }
    }

    fun setProviderEnabled(providerId: String, enabled: Boolean) {
        viewModelScope.launch { store.setProviderEnabled(providerId, enabled) }
    }

    fun addOffset(deltaMs: Long) {
        viewModelScope.launch { store.addOffset(request.trackId, deltaMs) }
    }

    fun resetOffset() {
        viewModelScope.launch { store.resetOffset(request.trackId) }
    }

    fun setAutoScrollEnabled(enabled: Boolean) {
        viewModelScope.launch { store.setAutoScrollEnabled(enabled) }
    }

    companion object {
        fun factory(
            manager: LyricsManager,
            store: LyricsStore,
            request: LyricsRequest,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                LyricsViewModel(manager, store, request) as T
        }
    }
}
