package com.tamamusic.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.tamamusic.domain.model.DayTrackBucket
import com.tamamusic.domain.model.ListeningEvent
import com.tamamusic.domain.model.SIGNAL_PLAY
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val Context.listeningStatsDataStore by preferencesDataStore(name = "tama_listening_stats", corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() })

/**
 * Per-day listening aggregates that power the statistics page.
 *
 * The raw [ListeningHistoryStore] keeps only the newest 200 events for
 * recommendations; these buckets keep month/year totals truthful without
 * growing that store. One play = one finished session of at least
 * [MIN_PLAY_MS] milliseconds, exactly what `PlayerManager` records.
 * Everything stays on-device; clearing listening history clears this too.
 */
class ListeningStatsStore(context: Context) {

    private val dataStore = context.applicationContext.listeningStatsDataStore

    val bucketsFlow: Flow<Map<LocalDate, List<DayTrackBucket>>> =
        dataStore.data.orEmptyOnCorruption()
            .map { preferences -> decode(preferences[BUCKETS_KEY].orEmpty()) }
            .flowOn(Dispatchers.Default)

    /** Records one finished play session. Non-play signals and sub-5-second
     *  sessions are ignored so the numbers match the page's definition. */
    suspend fun recordPlay(event: ListeningEvent, zone: ZoneId = ZoneId.systemDefault()) {
        if (event.signal != SIGNAL_PLAY) return
        if (event.playedMs < MIN_PLAY_MS) return
        if (event.trackId.isBlank()) return
        val bucket = event.toBucket()
        val date = Instant.ofEpochMilli(event.timestampMs).atZone(zone).toLocalDate()
        dataStore.edit { preferences ->
            preferences[CREATED_AT_KEY] = preferences[CREATED_AT_KEY]
                ?: System.currentTimeMillis()
            val days = decode(preferences[BUCKETS_KEY].orEmpty()).toMutableMap()
            val byTrack = days.getOrPut(date) { emptyList() }
                .associateBy { it.trackId }
                .toMutableMap()
            val existing = byTrack[event.trackId]
            byTrack[event.trackId] = existing?.mergedWith(bucket) ?: bucket
            days[date] = byTrack.values.toList()
            preferences[BUCKETS_KEY] = encode(prune(days, today = date))
        }
    }

    /**
     * One-time fold of the pre-existing raw history into buckets so the page
     * is not empty for existing users. Runs from `AppContainer` init, before
     * playback can finalize a session in this process. Idempotent via the
     * backfilled flag; the created-at cutoff guards against double counting
     * any play that raced in through [recordPlay] first.
     */
    suspend fun backfillIfNeeded(
        events: List<ListeningEvent>,
        zone: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val plays = events.filter {
            it.signal == SIGNAL_PLAY && it.playedMs >= MIN_PLAY_MS && it.trackId.isNotBlank()
        }
        if (plays.isEmpty()) return
        dataStore.edit { preferences ->
            if (preferences[BACKFILLED_KEY] == true) return@edit
            val createdAt = preferences[CREATED_AT_KEY] ?: nowMs.also {
                preferences[CREATED_AT_KEY] = it
            }
            val days = decode(preferences[BUCKETS_KEY].orEmpty()).toMutableMap()
            plays.filter { it.timestampMs <= createdAt }.forEach { event ->
                val date = Instant.ofEpochMilli(event.timestampMs).atZone(zone).toLocalDate()
                val byTrack = days.getOrPut(date) { emptyList() }
                    .associateBy { it.trackId }
                    .toMutableMap()
                val existing = byTrack[event.trackId]
                byTrack[event.trackId] = existing?.mergedWith(event.toBucket()) ?: event.toBucket()
                days[date] = byTrack.values.toList()
            }
            preferences[BUCKETS_KEY] = encode(prune(days, today = LocalDate.now(zone)))
            preferences[BACKFILLED_KEY] = true
        }
    }

    suspend fun clear() {
        dataStore.edit { preferences ->
            preferences.remove(BUCKETS_KEY)
            preferences.remove(BACKFILLED_KEY)
            preferences.remove(CREATED_AT_KEY)
        }
    }

    private fun prune(
        days: Map<LocalDate, List<DayTrackBucket>>,
        today: LocalDate,
    ): Map<LocalDate, List<DayTrackBucket>> {
        val cutoff = today.minusDays(RETENTION_DAYS.toLong())
        val kept = days.filterKeys { !it.isBefore(cutoff) }.toMutableMap()
        var total = kept.values.sumOf { it.size }
        // Hard ceiling regardless of age: drop the oldest days first.
        while (total > MAX_BUCKETS && kept.isNotEmpty()) {
            val oldest = kept.keys.min()
            total -= kept.remove(oldest)?.size ?: 0
        }
        return kept
    }

    private fun ListeningEvent.toBucket(): DayTrackBucket = DayTrackBucket(
        trackId = trackId,
        title = title,
        artist = artist,
        artistId = artistId,
        album = album,
        albumId = albumId,
        artworkUrl = artworkUrl,
        durationSeconds = durationSeconds,
        plays = 1,
        playedMs = playedMs,
        completedPlays = if (completed) 1 else 0,
        maxSessionMs = playedMs,
        lastPlayedMs = timestampMs,
        genre = null,
    )

    private fun encode(days: Map<LocalDate, List<DayTrackBucket>>): String {
        val array = JSONArray()
        days.entries.sortedBy { it.key }.forEach { (date, buckets) ->
            val tracks = JSONArray()
            buckets.forEach { bucket ->
                tracks.put(
                    JSONObject()
                        .put("trackId", bucket.trackId)
                        .put("title", bucket.title)
                        .put("artist", bucket.artist)
                        .put("artistId", bucket.artistId ?: JSONObject.NULL)
                        .put("album", bucket.album ?: JSONObject.NULL)
                        .put("albumId", bucket.albumId ?: JSONObject.NULL)
                        .put("artworkUrl", bucket.artworkUrl ?: JSONObject.NULL)
                        .put("durationSeconds", bucket.durationSeconds ?: JSONObject.NULL)
                        .put("plays", bucket.plays)
                        .put("playedMs", bucket.playedMs)
                        .put("completedPlays", bucket.completedPlays)
                        .put("maxSessionMs", bucket.maxSessionMs)
                        .put("lastPlayedMs", bucket.lastPlayedMs)
                        .put("genre", bucket.genre ?: JSONObject.NULL),
                )
            }
            array.put(JSONObject().put("date", date.toString()).put("tracks", tracks))
        }
        return array.toString()
    }

    private fun decode(raw: String): Map<LocalDate, List<DayTrackBucket>> {
        if (raw.isBlank()) return emptyMap()
        return try {
            val array = JSONArray(raw)
            buildMap {
                for (dayIndex in 0 until array.length()) {
                    val day = array.optJSONObject(dayIndex) ?: continue
                    val date = runCatching {
                        LocalDate.parse(day.optString("date"))
                    }.getOrNull() ?: continue
                    val tracks = day.optJSONArray("tracks") ?: continue
                    val buckets = buildList {
                        for (index in 0 until tracks.length()) {
                            val item = tracks.optJSONObject(index) ?: continue
                            val trackId = item.optString("trackId")
                            if (trackId.isBlank()) continue
                            add(
                                DayTrackBucket(
                                    trackId = trackId,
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
                                    plays = item.optInt("plays", 1).coerceAtLeast(1),
                                    playedMs = item.optLong("playedMs").coerceAtLeast(0L),
                                    completedPlays = item.optInt("completedPlays").coerceAtLeast(0),
                                    maxSessionMs = item.optLong("maxSessionMs").coerceAtLeast(0L),
                                    lastPlayedMs = item.optLong("lastPlayedMs"),
                                    genre = item.optStringOrNull("genre"),
                                ),
                            )
                        }
                    }
                    if (buckets.isNotEmpty()) put(date, buckets)
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun JSONObject.optStringOrNull(name: String): String? =
        if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

    private companion object {
        val BUCKETS_KEY = stringPreferencesKey("stats_buckets_json_v1")
        val BACKFILLED_KEY = booleanPreferencesKey("stats_backfilled_v1")
        val CREATED_AT_KEY = longPreferencesKey("stats_created_at_ms")

        const val MIN_PLAY_MS = 5_000L
        const val RETENTION_DAYS = 400
        const val MAX_BUCKETS = 20_000
    }
}
