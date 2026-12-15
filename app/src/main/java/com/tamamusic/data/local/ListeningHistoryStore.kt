package com.tamamusic.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.tamamusic.domain.model.ListeningEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.listeningDataStore by preferencesDataStore(name = "tama_listening_history", corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() })

/**
 * On-device listening history backed by DataStore Preferences. No account,
 * no backend, and no network involved in storage.
 */
class ListeningHistoryStore(context: Context) {

    private val dataStore = context.applicationContext.listeningDataStore

    val eventsFlow: Flow<List<ListeningEvent>> =
        dataStore.data.orEmptyOnCorruption().map { preferences -> decode(preferences[HISTORY_KEY].orEmpty()) }

    /** Monotonic version bumped on every write; used for refresh dirty-checks. */
    val versionFlow: Flow<Int> =
        dataStore.data.orEmptyOnCorruption().map { preferences -> preferences[VERSION_KEY] ?: 0 }

    suspend fun events(): List<ListeningEvent> = eventsFlow.first()

    suspend fun record(event: ListeningEvent) {
        dataStore.edit { preferences ->
            val existing = decode(preferences[HISTORY_KEY].orEmpty())
            val updated = (existing + event).takeLast(MAX_EVENTS)
            preferences[HISTORY_KEY] = encode(updated)
            preferences[VERSION_KEY] = (preferences[VERSION_KEY] ?: 0) + 1
        }
    }

    suspend fun clear() {
        dataStore.edit { preferences ->
            preferences.remove(HISTORY_KEY)
            preferences[VERSION_KEY] = (preferences[VERSION_KEY] ?: 0) + 1
        }
    }

    private fun encode(events: List<ListeningEvent>): String {
        val array = JSONArray()
        events.forEach { event ->
            array.put(
                JSONObject()
                    .put("trackId", event.trackId)
                    .put("title", event.title)
                    .put("artist", event.artist)
                    .put("artistId", event.artistId ?: JSONObject.NULL)
                    .put("album", event.album ?: JSONObject.NULL)
                    .put("albumId", event.albumId ?: JSONObject.NULL)
                    .put("artworkUrl", event.artworkUrl ?: JSONObject.NULL)
                    .put("durationSeconds", event.durationSeconds ?: JSONObject.NULL)
                    .put("playedMs", event.playedMs)
                    .put("durationMs", event.durationMs)
                    .put("completed", event.completed)
                    .put("timestampMs", event.timestampMs)
                    .put("sourceTag", event.sourceTag ?: JSONObject.NULL)
                    .put("signal", event.signal),
            )
        }
        return array.toString()
    }

    private fun decode(raw: String): List<ListeningEvent> {
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    add(
                        ListeningEvent(
                            trackId = item.optString("trackId"),
                            title = item.optString("title"),
                            artist = item.optString("artist"),
                            artistId = item.optStringOrNull("artistId"),
                            album = item.optStringOrNull("album"),
                            albumId = item.optStringOrNull("albumId"),
                            artworkUrl = item.optStringOrNull("artworkUrl"),
                            durationSeconds = if (item.isNull("durationSeconds")) {
                                null
                            } else {
                                item.optInt("durationSeconds").takeIf { it > 0 }
                            },
                            playedMs = item.optLong("playedMs"),
                            durationMs = item.optLong("durationMs"),
                            completed = item.optBoolean("completed"),
                            timestampMs = item.optLong("timestampMs"),
                            sourceTag = item.optStringOrNull("sourceTag"),
                            signal = item.optString("signal", "PLAY").ifBlank { "PLAY" },
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun JSONObject.optStringOrNull(name: String): String? =
        if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

    private companion object {
        val HISTORY_KEY = stringPreferencesKey("listening_events_json")
        val VERSION_KEY = intPreferencesKey("listening_history_version")
        const val MAX_EVENTS = 200
    }
}
