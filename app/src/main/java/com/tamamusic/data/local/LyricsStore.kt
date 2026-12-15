package com.tamamusic.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsLine
import com.tamamusic.domain.model.LyricsSyncLevel
import com.tamamusic.domain.model.LyricsWord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

private val Context.lyricsDataStore by preferencesDataStore(name = "tama_lyrics", corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() })

enum class LyricsMode {
    AUTO,
    MANUAL,
}

/** How romanization (provider phonetic or generated) is shown in lyrics. */
enum class LyricsRomanizationMode {
    OFF,
    BELOW_LINE,
    PER_WORD,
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
    val romanizationMode: LyricsRomanizationMode = LyricsRomanizationMode.BELOW_LINE,
    val clientId: String = "",
)

/**
 * Local lyrics cache plus user provider preferences.
 *
 * Documents live one-per-file under `filesDir/lyrics_cache` with a small
 * in-memory LRU in front, so lookups stay O(1) no matter how many songs have
 * been cached (the previous single-JSON-blob design re-parsed every document
 * on every lookup). The legacy DataStore blob is migrated to files once and
 * then removed. "Not found" results are remembered briefly (negative cache)
 * so reopening a lyric-less song does not re-run the provider waterfall.
 */
class LyricsStore internal constructor(
    context: Context,
    private val cacheDir: File,
) {

    constructor(context: Context) : this(
        context,
        File(context.filesDir, LYRICS_DIR_NAME),
    )

    private val dataStore = context.applicationContext.lyricsDataStore

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val preferencesFlow: Flow<LyricsPreferences> =
        dataStore.data.orEmptyOnCorruption().map { preferences -> decodePreferences(preferences[PREFERENCES_KEY].orEmpty()) }

    suspend fun preferences(): LyricsPreferences = preferencesFlow.first()

    suspend fun clientId(): String {
        val current = preferences()
        if (current.clientId.isNotBlank()) return current.clientId
        val generated = "tamamusic-android-" + UUID.randomUUID().toString()
        updatePreferences { it.copy(clientId = generated) }
        return generated
    }

    // -- Document cache -----------------------------------------------------

    private val memoryLock = ReentrantLock()
    private val memory = LinkedHashMap<String, LyricsDocument>(16, 0.75f, true)
    private val migrateMutex = Mutex()
    @Volatile private var migrated = false

    suspend fun warmUp() {
        ensureMigrated()
    }

    suspend fun document(trackId: String, providerId: String): LyricsDocument? {
        ensureMigrated()
        val key = memoryKey(trackId, providerId)
        memoryLock.withLock { memory[key] }?.let { cached ->
            touchFileAsync(trackId, providerId)
            return cached
        }
        val document = withContext(Dispatchers.IO) {
            val file = documentFile(trackId, providerId)
            if (!file.exists()) {
                null
            } else {
                runCatching {
                    decodeDocument(JSONObject(file.readText()))
                }.getOrNull()
            }
        } ?: return null
        memoryLock.withLock {
            memory.remove(key)
            memory[key] = document
            trimMemoryLocked()
        }
        return document
    }

    suspend fun saveDocument(document: LyricsDocument) {
        ensureMigrated()
        withContext(Dispatchers.IO) {
            runCatching {
                cacheDir.mkdirs()
                val file = documentFile(document.trackId, document.providerId)
                // Unique tmp name: concurrent saves for the same key (dedup
                // races upstream) must not interleave writes into one file.
                val tmp = File(cacheDir, file.name + "." + UUID.randomUUID().toString() + ".tmp")
                tmp.writeText(encodeDocument(document).toString())
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            }
            enforceFileCap()
        }
        memoryLock.withLock {
            val key = memoryKey(document.trackId, document.providerId)
            memory.remove(key)
            memory[key] = document
            trimMemoryLocked()
        }
        clearNegative(document.trackId)
    }

    /** Deletes every cached document and negative mark; preferences are kept. */
    suspend fun clearLyricsCache() {
        ensureMigrated()
        memoryLock.withLock { memory.clear() }
        withContext(Dispatchers.IO) {
            runCatching {
                cacheDir.listFiles()?.forEach { it.delete() }
            }
        }
        dataStore.edit { preferences -> preferences.remove(NEGATIVE_KEY) }
    }

    fun cachedDocumentCount(): Int =
        cacheDir.listFiles { file -> file.name.endsWith(".json") }?.size ?: 0

    fun cachedBytes(): Long =
        cacheDir.listFiles { file -> file.name.endsWith(".json") }
            ?.sumOf { it.length() } ?: 0L

    // -- Negative cache -----------------------------------------------------

    suspend fun negativeMark(trackId: String): Long? {
        val raw = dataStore.data.orEmptyOnCorruption().first()[NEGATIVE_KEY].orEmpty()
        if (raw.isBlank()) return null
        return try {
            val map = JSONObject(raw)
            if (map.has(trackId)) map.optLong(trackId).takeIf { it > 0L } else null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveNegative(trackId: String) {
        if (trackId.isBlank()) return
        dataStore.edit { preferences ->
            val raw = preferences[NEGATIVE_KEY].orEmpty()
            val map = try {
                if (raw.isBlank()) JSONObject() else JSONObject(raw)
            } catch (_: Exception) {
                JSONObject()
            }
            map.put(trackId, System.currentTimeMillis())
            // Keep the mark map itself bounded; eldest marks expire first anyway.
            val keys = map.keys().asSequence().toList()
            if (keys.size > MAX_NEGATIVE_MARKS) {
                keys.sortedBy { map.optLong(it) }.take(keys.size - MAX_NEGATIVE_MARKS)
                    .forEach { map.remove(it) }
            }
            preferences[NEGATIVE_KEY] = map.toString()
        }
    }

    suspend fun clearNegative(trackId: String) {
        val raw = dataStore.data.orEmptyOnCorruption().first()[NEGATIVE_KEY].orEmpty()
        if (raw.isBlank()) return
        dataStore.edit { preferences ->
            val current = preferences[NEGATIVE_KEY].orEmpty()
            if (current.isBlank()) return@edit
            runCatching {
                val map = JSONObject(current)
                if (map.has(trackId)) {
                    map.remove(trackId)
                    preferences[NEGATIVE_KEY] = map.toString()
                }
            }
        }
    }

    // -- Preferences --------------------------------------------------------

    suspend fun updatePreferences(transform: (LyricsPreferences) -> LyricsPreferences) {
        dataStore.edit { preferences ->
            val current = decodePreferences(preferences[PREFERENCES_KEY].orEmpty())
            preferences[PREFERENCES_KEY] = encodePreferences(trimPerTrackMaps(transform(current)))
        }
    }

    /** Bounds per-track preference maps so the blob cannot grow forever. */
    private fun trimPerTrackMaps(preferences: LyricsPreferences): LyricsPreferences {
        fun <V> Map<String, V>.capped(): Map<String, V> =
            if (size <= MAX_PER_TRACK_PREFERENCES) {
                this
            } else {
                entries.drop(size - MAX_PER_TRACK_PREFERENCES).associateBy({ it.key }, { it.value })
            }
        val overrides = preferences.perTrackOverrides.capped()
        val offsets = preferences.perTrackOffsetsMs.capped()
        return if (overrides === preferences.perTrackOverrides &&
            offsets === preferences.perTrackOffsetsMs
        ) {
            preferences
        } else {
            preferences.copy(perTrackOverrides = overrides, perTrackOffsetsMs = offsets)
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
            // Remove-then-add: refreshing an existing key moves it to the
            // newest end so the per-track cap trims stale entries, not this one.
            preferences.copy(
                perTrackOverrides = (preferences.perTrackOverrides - trackId) + (trackId to providerId),
            )
        }
    }

    suspend fun setProviderOrder(order: List<String>) {
        updatePreferences { it.copy(providerOrder = order.distinct()) }
    }

    suspend fun setProviderEnabled(providerId: String, enabled: Boolean) {
        updatePreferences { preferences ->
            val disabled = if (enabled) preferences.disabledProviders - providerId
            else preferences.disabledProviders + providerId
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
            preferences.copy(
                perTrackOffsetsMs = (preferences.perTrackOffsetsMs - trackId) + (trackId to next),
            )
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

    suspend fun setRomanizationMode(mode: LyricsRomanizationMode) {
        updatePreferences { it.copy(romanizationMode = mode) }
    }

    // -- Internals ----------------------------------------------------------

    private fun memoryKey(trackId: String, providerId: String): String = "$trackId|$providerId"

    private fun sanitize(value: String): String =
        value.replace(Regex("[^A-Za-z0-9_-]"), "_")

    private fun documentFile(trackId: String, providerId: String): File =
        File(cacheDir, "${sanitize(trackId)}__${sanitize(providerId)}.json")

    private fun touchFileAsync(trackId: String, providerId: String) {
        // Cheap mtime bump so the file-cap LRU treats hot songs as recent.
        // Disk stats must not run on the caller's (often main) thread.
        ioScope.launch {
            runCatching {
                val file = documentFile(trackId, providerId)
                if (file.exists()) {
                    val now = System.currentTimeMillis()
                    if (now - file.lastModified() > TOUCH_INTERVAL_MS) {
                        file.setLastModified(now)
                    }
                }
            }
        }
    }

    private fun trimMemoryLocked() {
        val delegate = LinkedHashMap<String, LyricsDocument>()
        delegate.putAll(memory)
        LruPolicy.trimToMax(delegate, MAX_MEMORY_DOCUMENTS)
        if (delegate.size != memory.size) {
            memory.clear()
            memory.putAll(delegate)
        }
    }

    private fun enforceFileCap() {
        val files = cacheDir.listFiles { file -> file.name.endsWith(".json") }
            ?.sortedBy { it.lastModified() }
            ?: return
        val excess = files.size - MAX_CACHED_DOCUMENTS
        if (excess > 0) {
            files.take(excess).forEach { runCatching { it.delete() } }
        }
    }

    private suspend fun ensureMigrated() {
        if (migrated) return
        migrateMutex.withLock {
            if (migrated) return
            try {
                val raw = dataStore.data.orEmptyOnCorruption().first()[DOCUMENTS_KEY].orEmpty()
                if (raw.isNotBlank()) {
                    val legacy = decodeDocuments(raw)
                    if (legacy.isNotEmpty()) {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                cacheDir.mkdirs()
                                legacy.forEach { document ->
                                    runCatching {
                                        val file = documentFile(document.trackId, document.providerId)
                                        val tmp = File(cacheDir, file.name + ".tmp")
                                        tmp.writeText(encodeDocument(document).toString())
                                        if (!tmp.renameTo(file)) {
                                            tmp.copyTo(file, overwrite = true)
                                            tmp.delete()
                                        }
                                    }
                                }
                            }
                            enforceFileCap()
                        }
                    }
                    dataStore.edit { preferences -> preferences.remove(DOCUMENTS_KEY) }
                }
            } catch (_: Exception) {
                // Migration is best-effort; a failed run retries next launch.
            }
            migrated = true
        }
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
            .put("romanizationMode", preferences.romanizationMode.name)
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
                romanizationMode = runCatching {
                    LyricsRomanizationMode.valueOf(item.optString("romanizationMode", "BELOW_LINE"))
                }.getOrDefault(LyricsRomanizationMode.BELOW_LINE),
                clientId = item.optString("clientId"),
            )
        } catch (_: Exception) {
            LyricsPreferences()
        }
    }

    private fun encodeDocument(document: LyricsDocument): JSONObject {
        val linesArray = JSONArray()
        document.lines.forEach { line ->
            val wordsArray = JSONArray()
            line.words.forEach { word ->
                wordsArray.put(
                    JSONObject()
                        .put("text", word.text)
                        .put("startMs", word.startMs)
                        .put("endMs", word.endMs)
                        .put("phonetic", word.phonetic ?: JSONObject.NULL)
                        .put("phoneticSeparatorBefore", word.phoneticSeparatorBefore ?: JSONObject.NULL),
                )
            }
            linesArray.put(
                JSONObject()
                    .put("text", line.text)
                    .put("startMs", line.startMs ?: JSONObject.NULL)
                    .put("endMs", line.endMs ?: JSONObject.NULL)
                    .put("words", wordsArray)
                    .put("phonetic", line.phonetic ?: JSONObject.NULL),
            )
        }
        return JSONObject()
            .put("trackId", document.trackId)
            .put("providerId", document.providerId)
            .put("providerName", document.providerName)
            .put("syncLevel", document.syncLevel.name)
            .put("attribution", document.attribution ?: JSONObject.NULL)
            .put("lines", linesArray)
    }

    private fun decodeDocument(item: JSONObject): LyricsDocument? {
        return try {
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
                                    phonetic = if (wordItem.isNull("phonetic")) {
                                        null
                                    } else {
                                        wordItem.optString("phonetic").takeIf { it.isNotBlank() }
                                    },
                                    phoneticSeparatorBefore = if (wordItem.isNull("phoneticSeparatorBefore")) {
                                        null
                                    } else {
                                        wordItem.optString("phoneticSeparatorBefore").takeIf { it.isNotEmpty() }
                                    },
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
                            phonetic = if (lineItem.isNull("phonetic")) {
                                null
                            } else {
                                lineItem.optString("phonetic").takeIf { it.isNotBlank() }
                            },
                        ),
                    )
                }
            }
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
            )
        } catch (_: Exception) {
            null
        }
    }

    /** Legacy blob decoder, used once for migration to per-file documents. */
    private fun decodeDocuments(raw: String): List<LyricsDocument> {
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    decodeDocument(item)?.let { add(it) }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        private const val LYRICS_DIR_NAME = "lyrics_cache"
        private val DOCUMENTS_KEY = stringPreferencesKey("lyrics_documents_json_v1")
        private val PREFERENCES_KEY = stringPreferencesKey("lyrics_preferences_json_v1")
        private val NEGATIVE_KEY = stringPreferencesKey("lyrics_negative_json_v1")
        const val MAX_CACHED_DOCUMENTS = 200
        const val MAX_MEMORY_DOCUMENTS = 60
        const val MAX_NEGATIVE_MARKS = 500
        const val MAX_PER_TRACK_PREFERENCES = 512
        const val NEGATIVE_TTL_MS = 7L * 24L * 60L * 60L * 1_000L
        private const val TOUCH_INTERVAL_MS = 60_000L
    }
}
