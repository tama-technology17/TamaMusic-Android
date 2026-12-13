package com.tamamusic.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tamamusic.data.local.ListeningHistoryStore
import com.tamamusic.data.local.PreferencesStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val preferencesStore: PreferencesStore,
    private val historyStore: ListeningHistoryStore,
) : ViewModel() {

    val personalizationEnabled: StateFlow<Boolean> = preferencesStore.personalizationFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = true,
    )

    val explorationLevel: StateFlow<Float> = preferencesStore.explorationFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = 0.3f,
    )

    val recentSearches: StateFlow<List<String>> = preferencesStore.recentSearchesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList(),
    )

    fun setPersonalizationEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setPersonalizationEnabled(enabled) }
    }

    fun setExplorationLevel(level: Float) {
        viewModelScope.launch { preferencesStore.setExplorationLevel(level) }
    }

    fun clearHistory() {
        viewModelScope.launch { historyStore.clear() }
    }

    fun clearRecentSearches() {
        viewModelScope.launch { preferencesStore.clearRecentSearches() }
    }

    companion object {
        fun factory(
            preferencesStore: PreferencesStore,
            historyStore: ListeningHistoryStore,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                SettingsViewModel(preferencesStore, historyStore) as T
        }
    }
}
