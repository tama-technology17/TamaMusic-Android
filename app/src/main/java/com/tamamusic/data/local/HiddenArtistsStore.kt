package com.tamamusic.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.tamamusic.domain.model.Track
import com.tamamusic.domain.model.artistKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray

private val Context.hiddenArtistsDataStore by preferencesDataStore(name = "tama_hidden_artists", corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() })

/** One hidden artist as shown in Settings ("Artis tersembunyi"). [key] is the
 *  same key [TasteProfile] uses internally: artistId, or "name:<primary>". */
data class HiddenArtist(
    val key: String,
    val name: String,
    val artworkUrl: String? = null,
)

/**
 * Explicit list of artists the user chose to hide from discovery surfaces
 * (Home recommendations and Search). Deliberately separate from the taste
 * signals: hiding is a user decision with a restore action, not a learned
 * preference. Legacy DISLIKE_ARTIST signals are seeded once on first read.
 */
class HiddenArtistsStore(context: Context) {

    private val dataStore = context.applicationContext.hiddenArtistsDataStore

    val hiddenFlow: Flow<List<HiddenArtist>> =
        dataStore.data.orEmptyOnCorruption().map { decode(it[HIDDEN_KEY].orEmpty()) }

    suspend fun hidden(): List<HiddenArtist> = hiddenFlow.first()

    suspend fun hiddenKeys(): Set<String> = hidden().map { it.key }.toSet()

    fun isHidden(track: Track, keys: Set<String>): Boolean = track.artistKey() in keys

    suspend fun hide(track: Track) {
        val name = track.primaryArtist.ifBlank { track.artist }
        add(
            HiddenArtist(
                key = track.artistKey(),
                name = name,
                artworkUrl = track.artworkUrl,
            ),
        )
    }

    suspend fun restore(key: String) {
        dataStore.edit { preferences ->
            val current = decode(preferences[HIDDEN_KEY].orEmpty())
                .filterNot { it.key == key }
            preferences[HIDDEN_KEY] = encode(current)
        }
    }

    private suspend fun add(entry: HiddenArtist) {
        if (entry.key.isBlank()) return
        dataStore.edit { preferences ->
            val current = decode(preferences[HIDDEN_KEY].orEmpty()).toMutableList()
            if (current.none { it.key == entry.key }) {
                current += entry
                preferences[HIDDEN_KEY] = encode(current)
            }
        }
    }

    private fun encode(entries: List<HiddenArtist>): String {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                org.json.JSONObject()
                    .put("key", entry.key)
                    .put("name", entry.name)
                    .put("artworkUrl", entry.artworkUrl ?: org.json.JSONObject.NULL),
            )
        }
        return array.toString()
    }

    private fun decode(raw: String): List<HiddenArtist> {
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val key = item.optString("key")
                    if (key.isBlank()) continue
                    add(
                        HiddenArtist(
                            key = key,
                            name = item.optString("name").ifBlank { key.removePrefix("name:") },
                            artworkUrl = if (item.isNull("artworkUrl")) {
                                null
                            } else {
                                item.optString("artworkUrl").takeIf { it.isNotBlank() }
                            },
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private companion object {
        val HIDDEN_KEY = stringPreferencesKey("hidden_artists_json_v1")
    }
}
