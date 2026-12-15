package com.tamamusic.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import kotlin.math.abs

private val Context.appPreferencesDataStore by preferencesDataStore(name = "tama_preferences", corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() })

/** Small on-device preferences: personalization toggle and recent searches. */
class PreferencesStore(context: Context) {

    private val dataStore = context.applicationContext.appPreferencesDataStore

    private val safeData = dataStore.data.orEmptyOnCorruption()

    val personalizationFlow: Flow<Boolean> =
        safeData.map { preferences -> preferences[PERSONALIZED_KEY] ?: true }

    val explorationFlow: Flow<Float> =
        safeData.map { preferences -> preferences[EXPLORATION_KEY] ?: 0.3f }

    val recentSearchesFlow: Flow<List<String>> =
        safeData.map { preferences -> decodeSearches(preferences[RECENT_SEARCHES_KEY].orEmpty()) }

    val preferOriginalsFlow: Flow<Boolean> =
        safeData.map { preferences -> preferences[PREFER_ORIGINALS_KEY] ?: true }

    val audioCacheEnabledFlow: Flow<Boolean> =
        safeData.map { preferences -> preferences[AUDIO_CACHE_ENABLED_KEY] ?: true }

    val audioCacheMaxBytesFlow: Flow<Long> =
        safeData.map { preferences ->
            preferences[AUDIO_CACHE_MAX_BYTES_KEY] ?: AudioCacheSize.MB_256.bytes
        }

    val lyricsPrefetchFlow: Flow<Boolean> =
        safeData.map { preferences -> preferences[LYRICS_PREFETCH_KEY] ?: true }

    val videoModeFlow: Flow<Boolean> =
        safeData.map { preferences -> preferences[VIDEO_MODE_KEY] ?: false }

    suspend fun personalizationEnabled(): Boolean = personalizationFlow.first()

    suspend fun preferOriginals(): Boolean = preferOriginalsFlow.first()

    suspend fun setPreferOriginals(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[PREFER_ORIGINALS_KEY] = enabled }
    }

    suspend fun setPersonalizationEnabled(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[PERSONALIZED_KEY] = enabled }
    }

    suspend fun audioCacheEnabled(): Boolean = audioCacheEnabledFlow.first()

    suspend fun setAudioCacheEnabled(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[AUDIO_CACHE_ENABLED_KEY] = enabled }
    }

    suspend fun audioCacheMaxBytes(): Long = audioCacheMaxBytesFlow.first()

    suspend fun setAudioCacheMaxBytes(bytes: Long) {
        dataStore.edit { preferences ->
            preferences[AUDIO_CACHE_MAX_BYTES_KEY] = AudioCacheSize.fromBytes(bytes).bytes
        }
    }

    suspend fun lyricsPrefetchEnabled(): Boolean = lyricsPrefetchFlow.first()

    suspend fun setLyricsPrefetchEnabled(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[LYRICS_PREFETCH_KEY] = enabled }
    }

    suspend fun videoModeEnabled(): Boolean = videoModeFlow.first()

    suspend fun setVideoModeEnabled(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[VIDEO_MODE_KEY] = enabled }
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
        val PREFER_ORIGINALS_KEY = booleanPreferencesKey("prefer_originals")
        val RECENT_SEARCHES_KEY = stringPreferencesKey("recent_searches_json")
        val AUDIO_CACHE_ENABLED_KEY = booleanPreferencesKey("audio_cache_enabled")
        val AUDIO_CACHE_MAX_BYTES_KEY = longPreferencesKey("audio_cache_max_bytes")
        val LYRICS_PREFETCH_KEY = booleanPreferencesKey("lyrics_prefetch_enabled")
        val VIDEO_MODE_KEY = booleanPreferencesKey("video_mode_enabled")
        const val MAX_RECENT_SEARCHES = 8
    }
}

/** User-selectable upper bound for the on-disk audio byte cache. */
enum class AudioCacheSize(val bytes: Long) {
    MB_128(128L * 1024L * 1024L),
    MB_256(256L * 1024L * 1024L),
    MB_512(512L * 1024L * 1024L);

    companion object {
        fun fromBytes(bytes: Long): AudioCacheSize =
            entries.minByOrNull { abs(it.bytes - bytes) } ?: MB_256
    }
}
