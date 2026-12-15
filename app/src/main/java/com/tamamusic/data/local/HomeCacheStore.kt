package com.tamamusic.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.tamamusic.domain.model.ChartRegion
import com.tamamusic.domain.model.HomeSection
import com.tamamusic.domain.model.HomeSectionKind
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

private val Context.homeCacheDataStore by preferencesDataStore(name = "tama_home_cache", corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() })

/**
 * Last successful Beranda payload, used only as an offline fallback so the
 * home tab shows stale-but-real content instead of a dead error screen.
 */
class HomeCacheStore(context: Context) {

    private val dataStore = context.applicationContext.homeCacheDataStore

    suspend fun load(): List<HomeSection> {
        val raw = dataStore.data.orEmptyOnCorruption().first()[CACHE_KEY].orEmpty()
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val tracksArray = item.optJSONArray("tracks") ?: JSONArray()
                    val tracks = buildList {
                        for (trackIndex in 0 until tracksArray.length()) {
                            TrackSnapshotCodec.decode(tracksArray.optJSONObject(trackIndex))?.let { add(it) }
                        }
                    }
                    if (tracks.isEmpty()) continue
                    val kind = runCatching {
                        HomeSectionKind.valueOf(item.optString("kind", "RECOMMENDATIONS"))
                    }.getOrDefault(HomeSectionKind.RECOMMENDATIONS)
                    val chartRegion = item.optString("chartRegion").takeIf { it.isNotBlank() }
                        ?.let { runCatching { ChartRegion.valueOf(it) }.getOrNull() }
                    add(
                        HomeSection(
                            title = item.optString("title").ifBlank { "Untukmu" },
                            tracks = tracks,
                            kind = kind,
                            eyebrow = item.optStringOrNull("eyebrow"),
                            subtitle = item.optStringOrNull("subtitle"),
                            albumId = item.optStringOrNull("albumId"),
                            artistId = item.optStringOrNull("artistId"),
                            artworkUrl = item.optStringOrNull("artworkUrl"),
                            chartRegion = chartRegion,
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun save(sections: List<HomeSection>) {
        if (sections.isEmpty()) return
        dataStore.edit { preferences ->
            val array = JSONArray()
            sections.forEach { section ->
                val tracksArray = JSONArray()
                section.tracks.forEach { tracksArray.put(TrackSnapshotCodec.encode(it)) }
                array.put(
                    JSONObject()
                        .put("title", section.title)
                        .put("kind", section.kind.name)
                        .put("eyebrow", section.eyebrow ?: JSONObject.NULL)
                        .put("subtitle", section.subtitle ?: JSONObject.NULL)
                        .put("albumId", section.albumId ?: JSONObject.NULL)
                        .put("artistId", section.artistId ?: JSONObject.NULL)
                        .put("artworkUrl", section.artworkUrl ?: JSONObject.NULL)
                        .put("chartRegion", section.chartRegion?.name ?: JSONObject.NULL)
                        .put("tracks", tracksArray),
                )
            }
            preferences[CACHE_KEY] = array.toString()
            preferences[SAVED_AT_KEY] = System.currentTimeMillis()
        }
    }

    suspend fun savedAtMs(): Long = dataStore.data.orEmptyOnCorruption().first()[SAVED_AT_KEY] ?: 0L

    suspend fun clear() {
        dataStore.edit { preferences ->
            preferences.remove(CACHE_KEY)
            preferences.remove(SAVED_AT_KEY)
        }
    }

    private fun JSONObject.optStringOrNull(name: String): String? =
        if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

    private companion object {
        val CACHE_KEY = stringPreferencesKey("home_sections_json_v1")
        val SAVED_AT_KEY = longPreferencesKey("home_saved_at_ms_v1")
    }
}
