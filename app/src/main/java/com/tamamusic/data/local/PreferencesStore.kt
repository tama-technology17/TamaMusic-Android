package com.tamamusic.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray

private val Context.appPreferencesDataStore by preferencesDataStore(name = "tama_preferences")

/** Small on-device preferences: personalization toggle and recent searches. */
class PreferencesStore(context: Context) {

    private val dataStore = context.applicationContext.appPreferencesDataStore

    val personalizationFlow: Flow<Boolean> =
        dataStore.data.map { preferences -> preferences[PERSONALIZED_KEY] ?: true }

    val explorationFlow: Flow<Float> =
        dataStore.data.map { preferences -> preferences[EXPLORATION_KEY] ?: 0.3f }

    val recentSearchesFlow: Flow<List<String>> =
        dataStore.data.map { preferences -> decodeSearches(preferences[RECENT_SEARCHES_KEY].orEmpty()) }

    suspend fun personalizationEnabled(): Boolean = personalizationFlow.first()

    suspend fun setPersonalizationEnabled(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[PERSONALIZED_KEY] = enabled }
    }

    suspend fun explorationLevel(): Float = explorationFlow.first()

    suspend fun setExplorationLevel(level: Float) {
        dataStore.edit { preferences -> preferences[EXPLORATION_KEY] = level.coerceIn(0f, 1f) }
    }

    suspend fun addRecentSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        dataStore.edit { preferences ->
            val existing = decodeSearches(preferences[RECENT_SEARCHES_KEY].orEmpty())
            val updated = (listOf(trimmed) + existing.filterNot {
                it.equals(trimmed, ignoreCase = true)
            }).take(MAX_RECENT_SEARCHES)
            preferences[RECENT_SEARCHES_KEY] = JSONArray(updated).toString()
        }
    }

    suspend fun clearRecentSearches() {
        dataStore.edit { preferences -> preferences.remove(RECENT_SEARCHES_KEY) }
    }

    private fun decodeSearches(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    array.optString(index).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private companion object {
        val PERSONALIZED_KEY = booleanPreferencesKey("personalization_enabled")
        val EXPLORATION_KEY = floatPreferencesKey("exploration_level")
        val RECENT_SEARCHES_KEY = stringPreferencesKey("recent_searches_json")
        const val MAX_RECENT_SEARCHES = 8
    }
}
