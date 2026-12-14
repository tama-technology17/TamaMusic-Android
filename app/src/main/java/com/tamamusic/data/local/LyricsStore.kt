package com.tamamusic.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsLine
import com.tamamusic.domain.model.LyricsSyncLevel
import com.tamamusic.domain.model.LyricsWord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.lyricsDataStore by preferencesDataStore(name = "tama_lyrics")

enum class LyricsMode {
    AUTO,
    MANUAL,
}

/**
 * Background blur strength for the full-screen lyrics view. The value maps to
 * the decoded artwork size: a tiny bitmap scaled up produces a soft, cheap blur
 * without a full-screen RenderEffect (which is expensive on 4 GB devices).
 */
enum class LyricsBackgroundBlur(val artworkPx: Int) {
    OFF(512),
    LOW(192),
    MEDIUM(96),
    HIGH(48),
}

data class LyricsPreferences(
    val mode: LyricsMode = LyricsMode.AUTO,
    val defaultProviderId: String? = null,
    val providerOrder: List<String> = emptyList(),
    val disabledProviders: Set<String> = emptySet(),
    val allowFallbackWhenManual: Boolean = true,
    val perTrackOverrides: Map<String, String> = emptyMap(),
    val perTrackOffsetsMs: Map<String, Long> = emptyMap(),
    val backgroundBlur: LyricsBackgroundBlur = LyricsBackgroundBlur.MEDIUM,
    val autoScrollEnabled: Boolean = true,
    val clientId: String = "",
)

/**
 * Local lyrics cache plus user provider preferences in DataStore JSON.
 * Documents are keyed by track + provider so a manual provider choice can be
 * served instantly from cache without extra network calls.
 */
class LyricsStore(context: Context) {

    private val dataStore = context.applicationContext.lyricsDataStore

    val preferencesFlow: Flow<LyricsPreferences> =
        dataStore.data.map { preferences -> decodePreferences(preferences[PREFERENCES_KEY].orEmpty()) }

    suspend fun preferences(): LyricsPreferences = preferencesFlow.first()

    suspend fun clientId(): String {
        val current = preferences()
        if (current.clientId.isNotBlank()) return current.clientId
        val generated = "tamamusic-android-" + UUID.randomUUID().toString()
        updatePreferences { it.copy(clientId = generated) }
        return generated
    }

    suspend fun document(trackId: String, providerId: String): LyricsDocument? {
        val raw = dataStore.data.first()[DOCUMENTS_KEY].orEmpty()
        return decodeDocuments(raw).firstOrNull {
            it.trackId == trackId && it.providerId == providerId
        }
    }

    suspend fun saveDocument(document: LyricsDocument) {
        dataStore.edit { preferences ->
            val existing = decodeDocuments(preferences[DOCUMENTS_KEY].orEmpty())
            val filtered = existing.filterNot {
                it.trackId == document.trackId && it.providerId == document.providerId
            }
            val updated = (filtered + document).takeLast(MAX_CACHED_DOCUMENTS)
            preferences[DOCUMENTS_KEY] = encodeDocuments(updated)
        }
    }

    suspend fun updatePreferences(transform: (LyricsPreferences) -> LyricsPreferences) {
        dataStore.edit { preferences ->
            val current = decodePreferences(preferences[PREFERENCES_KEY].orEmpty())
            preferences[PREFERENCES_KEY] = encodePreferences(transform(current))
        }
    }

    suspend fun setAuto() {
        updatePreferences { it.copy(mode = LyricsMode.AUTO) }
    }

    suspend fun setManualDefault(providerId: String, allowFallback: Boolean) {
        updatePreferences {
            it.copy(
                mode = LyricsMode.MANUAL,
                defaultProviderId = providerId,
                allowFallbackWhenManual = allowFallback,
            )
        }
    }

    suspend fun setTrackOverride(trackId: String, providerId: String) {
        updatePreferences { preferences ->
            preferences.copy(perTrackOverrides = preferences.perTrackOverrides + (trackId to providerId))
        }
    }

    suspend fun setProviderOrder(order: List<String>) {
        updatePreferences { it.copy(providerOrder = order.distinct()) }
    }

    suspend fun setProviderEnabled(providerId: String, enabled: Boolean) {
        updatePreferences { preferences ->
            val disabled = if (enabled) {
                preferences.disabledProviders - providerId
            } else {
                preferences.disabledProviders + providerId
            }
            preferences.copy(disabledProviders = disabled)
        }
    }

    suspend fun setAllowFallbackWhenManual(allowFallback: Boolean) {
        updatePreferences { it.copy(allowFallbackWhenManual = allowFallback) }
    }

    suspend fun addOffset(trackId: String, deltaMs: Long) {
        updatePreferences { preferences ->
            val current = preferences.perTrackOffsetsMs[trackId] ?: 0L
            val next = (current + deltaMs).coerceIn(-5_000L, 5_000L)
            preferences.copy(perTrackOffsetsMs = preferences.perTrackOffsetsMs + (trackId to next))
        }
    }

    suspend fun resetOffset(trackId: String) {
        updatePreferences { preferences ->
            preferences.copy(perTrackOffsetsMs = preferences.perTrackOffsetsMs - trackId)
        }
    }

    suspend fun setBackgroundBlur(blur: LyricsBackgroundBlur) {
        updatePreferences { it.copy(backgroundBlur = blur) }
    }

    suspend fun setAutoScrollEnabled(enabled: Boolean) {
        updatePreferences { it.copy(autoScrollEnabled = enabled) }
    }

    private fun encodePreferences(preferences: LyricsPreferences): String {
        val overrides = JSONObject()
        preferences.perTrackOverrides.forEach { (trackId, providerId) -> overrides.put(trackId, providerId) }
        val offsets = JSONObject()
        preferences.perTrackOffsetsMs.forEach { (trackId, offset) -> offsets.put(trackId, offset) }
        return JSONObject()
            .put("mode", preferences.mode.name)
            .put("defaultProviderId", preferences.defaultProviderId ?: JSONObject.NULL)
            .put("providerOrder", JSONArray(preferences.providerOrder))
            .put("disabledProviders", JSONArray(preferences.disabledProviders.toList()))
            .put("allowFallbackWhenManual", preferences.allowFallbackWhenManual)
            .put("overrides", overrides)
            .put("offsets", offsets)
            .put("backgroundBlur", preferences.backgroundBlur.name)
            .put("autoScrollEnabled", preferences.autoScrollEnabled)
            .put("clientId", preferences.clientId)
            .toString()
    }

    private fun decodePreferences(raw: String): LyricsPreferences {
        if (raw.isBlank()) return LyricsPreferences()
        return try {
            val item = JSONObject(raw)
            val mode = runCatching {
                LyricsMode.valueOf(item.optString("mode", "AUTO"))
            }.getOrDefault(LyricsMode.AUTO)
            val order = buildList {
                val array = item.optJSONArray("providerOrder") ?: JSONArray()
                for (index in 0 until array.length()) {
                    array.optString(index).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
            val disabled = buildSet {
                val array = item.optJSONArray("disabledProviders") ?: JSONArray()
                for (index in 0 until array.length()) {
                    array.optString(index).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
            val overrides = mutableMapOf<String, String>()
            item.optJSONObject("overrides")?.let { obj ->
                obj.keys().forEach { trackId ->
                    obj.optString(trackId).takeIf { it.isNotBlank() }?.let { overrides[trackId] = it }
                }
            }
            val offsets = mutableMapOf<String, Long>()
            item.optJSONObject("offsets")?.let { obj ->
                obj.keys().forEach { trackId -> offsets[trackId] = obj.optLong(trackId) }
            }
            LyricsPreferences(
                mode = mode,
                defaultProviderId = if (item.isNull("defaultProviderId")) {
                    null
                } else {
                    item.optString("defaultProviderId").takeIf { it.isNotBlank() }
                },
                providerOrder = order,
                disabledProviders = disabled,
                allowFallbackWhenManual = item.optBoolean("allowFallbackWhenManual", true),
                perTrackOverrides = overrides,
                perTrackOffsetsMs = offsets,
                backgroundBlur = runCatching {
                    LyricsBackgroundBlur.valueOf(item.optString("backgroundBlur", "MEDIUM"))
                }.getOrDefault(LyricsBackgroundBlur.MEDIUM),
                autoScrollEnabled = item.optBoolean("autoScrollEnabled", true),
                clientId = item.optString("clientId"),
            )
        } catch (_: Exception) {
            LyricsPreferences()
        }
    }

    private fun encodeDocuments(documents: List<LyricsDocument>): String {
        val array = JSONArray()
        documents.forEach { document ->
            val linesArray = JSONArray()
            document.lines.forEach { line ->
                val wordsArray = JSONArray()
                line.words.forEach { word ->
                    wordsArray.put(
                        JSONObject()
                            .put("text", word.text)
                            .put("startMs", word.startMs)
                            .put("endMs", word.endMs),
                    )
                }
                linesArray.put(
                    JSONObject()
                        .put("text", line.text)
                        .put("startMs", line.startMs ?: JSONObject.NULL)
                        .put("endMs", line.endMs ?: JSONObject.NULL)
                        .put("words", wordsArray),
                )
            }
            array.put(
                JSONObject()
                    .put("trackId", document.trackId)
                    .put("providerId", document.providerId)
                    .put("providerName", document.providerName)
                    .put("syncLevel", document.syncLevel.name)
                    .put("attribution", document.attribution ?: JSONObject.NULL)
                    .put("lines", linesArray),
            )
        }
        return array.toString()
    }

    private fun decodeDocuments(raw: String): List<LyricsDocument> {
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val level = runCatching {
                        LyricsSyncLevel.valueOf(item.optString("syncLevel", "PLAIN"))
                    }.getOrDefault(LyricsSyncLevel.PLAIN)
                    val linesArray = item.optJSONArray("lines") ?: JSONArray()
                    val lines = buildList {
                        for (lineIndex in 0 until linesArray.length()) {
                            val lineItem = linesArray.optJSONObject(lineIndex) ?: continue
                            val wordsArray = lineItem.optJSONArray("words") ?: JSONArray()
                            val words = buildList {
                                for (wordIndex in 0 until wordsArray.length()) {
                                    val wordItem = wordsArray.optJSONObject(wordIndex) ?: continue
                                    add(
                                        LyricsWord(
                                            text = wordItem.optString("text"),
                                            startMs = wordItem.optInt("startMs"),
                                            endMs = wordItem.optInt("endMs"),
                                        ),
                                    )
                                }
                            }
                            add(
                                LyricsLine(
                                    text = lineItem.optString("text"),
                                    startMs = if (lineItem.isNull("startMs")) null else lineItem.optInt("startMs"),
                                    endMs = if (lineItem.isNull("endMs")) null else lineItem.optInt("endMs"),
                                    words = words,
                                ),
                            )
                        }
                    }
                    add(
                        LyricsDocument(
                            trackId = item.optString("trackId"),
                            providerId = item.optString("providerId"),
                            providerName = item.optString("providerName"),
                            syncLevel = level,
                            lines = lines,
                            attribution = if (item.isNull("attribution")) {
                                null
                            } else {
                                item.optString("attribution").takeIf { it.isNotBlank() }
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
        val DOCUMENTS_KEY = stringPreferencesKey("lyrics_documents_json_v1")
        val PREFERENCES_KEY = stringPreferencesKey("lyrics_preferences_json_v1")
        const val MAX_CACHED_DOCUMENTS = 120
    }
}
