package com.tamamusic.data.lyrics

import com.mocharealm.accompanist.lyrics.core.model.SyncedLyrics
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeLine
import com.mocharealm.accompanist.lyrics.core.model.synced.SyncedLine
import com.mocharealm.accompanist.lyrics.core.parser.AutoParser
import com.tamamusic.data.remote.InnerTubeClient
import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsLine
import com.tamamusic.domain.model.LyricsProviderDescriptor
import com.tamamusic.domain.model.LyricsRequest
import com.tamamusic.domain.model.LyricsSyncLevel
import com.tamamusic.domain.model.LyricsValidator
import com.tamamusic.domain.model.LyricsWord
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.encodeURLPathPart
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

const val PROVIDER_BETTER_LYRICS = "betterlyrics"
const val PROVIDER_UNISON = "unison"
const val PROVIDER_LIRIQO = "liriqo"
const val PROVIDER_NETEASE = "netease"
const val PROVIDER_LRC_RED = "lrcred"
const val PROVIDER_LRCLIB = "lrclib"
const val PROVIDER_LYRICS_OVH = "lyrics_ovh"
const val PROVIDER_INNERTUBEX = "innertubex"

val DEFAULT_LYRICS_ORDER = listOf(
    PROVIDER_BETTER_LYRICS,
    PROVIDER_UNISON,
    PROVIDER_LIRIQO,
    PROVIDER_NETEASE,
    PROVIDER_LRC_RED,
    PROVIDER_LRCLIB,
    PROVIDER_LYRICS_OVH,
    PROVIDER_INNERTUBEX,
)

val LYRICS_PROVIDER_DESCRIPTORS = listOf(
    LyricsProviderDescriptor(
        id = PROVIDER_BETTER_LYRICS,
        displayName = "Better Lyrics",
        attributionRequired = true,
    ),
    LyricsProviderDescriptor(
        id = PROVIDER_UNISON,
        displayName = "Unison",
        attributionRequired = true,
    ),
    LyricsProviderDescriptor(
        id = PROVIDER_LIRIQO,
        displayName = "LiriQo",
        attributionRequired = true,
    ),
    LyricsProviderDescriptor(
        id = PROVIDER_LRC_RED,
        displayName = "LRC.RED",
        attributionRequired = true,
    ),
    LyricsProviderDescriptor(
        id = PROVIDER_NETEASE,
        displayName = "NetEase Lyrics",
        attributionRequired = true,
    ),
    LyricsProviderDescriptor(
        id = PROVIDER_LRCLIB,
        displayName = "LRCLIB",
    ),
    LyricsProviderDescriptor(
        id = PROVIDER_LYRICS_OVH,
        displayName = "lyrics.ovh",
    ),
    LyricsProviderDescriptor(
        id = PROVIDER_INNERTUBEX,
        displayName = "InnerTubeX",
    ),
)

class LyricsProviderException(message: String, val httpCode: Int? = null) :
    Exception(message)

fun interface LyricsFetcher {
    suspend fun fetch(providerId: String, request: LyricsRequest): LyricsDocument?
}

private const val USER_AGENT = "TamaMusic/1.0.0 (Android)"

class LyricsProviders(
    private val httpClient: HttpClient,
    private val innerTubeClient: InnerTubeClient,
    private val clientIdProvider: suspend () -> String,
) : LyricsFetcher {

    override suspend fun fetch(providerId: String, request: LyricsRequest): LyricsDocument? =
        when (providerId) {
            PROVIDER_BETTER_LYRICS -> fetchBetterLyrics(request)
            PROVIDER_UNISON -> fetchUnison(request)
            PROVIDER_LIRIQO -> fetchLiriQo(request)
            PROVIDER_NETEASE -> fetchNetease(request)
            PROVIDER_LRC_RED -> fetchLrcRed(request)
            PROVIDER_LRCLIB -> fetchLrcLib(request)
            PROVIDER_LYRICS_OVH -> fetchLyricsOvh(request)
            PROVIDER_INNERTUBEX -> fetchInnerTubeX(request)
            else -> null
        }

    private suspend fun fetchBetterLyrics(request: LyricsRequest): LyricsDocument? {
        val text = fetchText(
            url = "https://api.betterlyrics.org/getLyrics",
            params = mapOf(
                "s" to request.title,
                "a" to request.artist,
                "al" to (request.album ?: ""),
                "d" to request.durationSeconds.toString(),
            ),
        ) ?: return null
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (json.has("score") && !json.isNull("score")) {
            val score = json.optDouble("score", 1.0)
            if (score < 0.5) return null
        }
        val ttml = json.optString("ttml")
        if (ttml.isBlank()) return null
        return parseSyncedText(
            content = ttml,
            request = request,
            providerId = PROVIDER_BETTER_LYRICS,
            providerName = "Better Lyrics",
            attribution = "Lyrics from Better Lyrics",
        )
    }

    private suspend fun fetchUnison(request: LyricsRequest): LyricsDocument? {
        val text = fetchText(
            url = "https://unison.betterlyrics.org/lyrics",
            params = mapOf("v" to request.trackId),
        ) ?: return null
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (!json.optBoolean("success")) return null
        val data = json.optJSONObject("data") ?: return null
        val lyrics = data.optString("lyrics")
        if (lyrics.isBlank()) return null
        val format = data.optString("format")
        val submitterName = data.optJSONObject("submitter")?.optString("displayName")
        val attribution = "Lyrics from Unison (https://unison.betterlyrics.org/song/${request.trackId})" +
            submitterName?.takeIf { it.isNotBlank() }?.let { " · submitted by $it" }.orEmpty()
        return if (format == "plain") {
            plainDocument(lyrics, request, PROVIDER_UNISON, "Unison", attribution)
        } else {
            parseSyncedText(lyrics, request, PROVIDER_UNISON, "Unison", attribution)
        }
    }

    private suspend fun fetchLiriQo(request: LyricsRequest): LyricsDocument? {
        val clientId = clientIdProvider()
        val text = fetchText(
            url = "https://api.liriqo-alfarrizi.my.id/v1/lyrics",
            params = mapOf(
                "v" to request.trackId,
                "duration" to request.durationSeconds.toString(),
                "fast" to "1",
            ),
            headers = mapOf(
                "User-Agent" to USER_AGENT,
                "X-Client-ID" to clientId,
            ),
        ) ?: return null
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (json.has("error") && !json.isNull("error")) return null
        val primary = json.optJSONObject("primary")
            ?: json.optJSONArray("tracks")?.optJSONObject(0)
            ?: return null

        val level = when (primary.optString("syncLevel").lowercase()) {
            "syllable", "character" -> LyricsSyncLevel.SYLLABLE
            "word" -> LyricsSyncLevel.WORD
            "line" -> LyricsSyncLevel.LINE
            else -> LyricsSyncLevel.PLAIN
        }
        val topWords = primary.optJSONObject("words")
        val timed = primary.optJSONArray("timed")
        val plain = primary.optString("plain")

        val lines = mutableListOf<LyricsLine>()
        if (timed != null) {
            for (index in 0 until timed.length()) {
                val item = timed.optJSONObject(index) ?: continue
                val lineId = item.opt("id")?.toString().orEmpty()
                val wordsJson = item.optJSONArray("words") ?: topWords?.optJSONArray(lineId)
                val words = mutableListOf<LyricsWord>()
                if (wordsJson != null) {
                    for (wordIndex in 0 until wordsJson.length()) {
                        val wordItem = wordsJson.optJSONObject(wordIndex) ?: continue
                        words += LyricsWord(
                            text = wordItem.optString("text"),
                            startMs = wordItem.optInt("start"),
                            endMs = wordItem.optInt("end"),
                        )
                    }
                }
                lines += LyricsLine(
                    text = item.optString("text"),
                    startMs = if (level == LyricsSyncLevel.PLAIN) null else item.optInt("start"),
                    endMs = if (level == LyricsSyncLevel.PLAIN) null else item.optInt("end"),
                    words = words,
                )
            }
        }

        if (lines.isEmpty()) {
            return plain.takeIf { it.isNotBlank() }?.let {
                plainDocument(it, request, PROVIDER_LIRIQO, "LiriQo", attributionOf(primary))
            }
        }

        val effectiveLevel = if (lines.any { it.words.isNotEmpty() }) {
            if (level == LyricsSyncLevel.WORD || level == LyricsSyncLevel.SYLLABLE) level else LyricsSyncLevel.WORD
        } else {
            level
        }
        return LyricsDocument(
            trackId = request.trackId,
            providerId = PROVIDER_LIRIQO,
            providerName = "LiriQo",
            syncLevel = effectiveLevel,
            lines = lines,
            attribution = attributionOf(primary),
        )
    }

    private fun attributionOf(primary: JSONObject): String {
        val upstream = primary.optString("upstreamProvider")
            .ifBlank { primary.optString("lyricsSource") }
        return "Lyrics from LiriQo" +
            upstream.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
    }

    private suspend fun fetchNetease(request: LyricsRequest): LyricsDocument? {
        val searchText = fetchText(
            url = "https://music.163.com/api/cloudsearch/pc",
            params = mapOf(
                "s" to "${request.title} ${request.primaryArtist}",
                "type" to "1",
                "limit" to "8",
            ),
            headers = mapOf("Referer" to "https://music.163.com/"),
        ) ?: return null
        val songs = runCatching {
            JSONObject(searchText).optJSONObject("result")?.optJSONArray("songs")
        }.getOrNull() ?: return null

        data class Candidate(val id: Long, val title: String, val artist: String, val durationMs: Long)

        val candidates = buildList {
            for (index in 0 until songs.length()) {
                val song = songs.optJSONObject(index) ?: continue
                val id = song.optLong("id", 0L).takeIf { it > 0L } ?: continue
                val artists = song.optJSONArray("ar") ?: song.optJSONArray("artists")
                val artist = buildList {
                    if (artists != null) {
                        for (artistIndex in 0 until artists.length()) {
                            artists.optJSONObject(artistIndex)?.optString("name")
                                ?.takeIf { it.isNotBlank() }
                                ?.let(::add)
                        }
                    }
                }.joinToString(", ")
                val durationMs = song.optLong("dt", song.optLong("duration", 0L))
                val title = song.optString("name")
                if (!LyricsValidator.metadataMatches(
                        candidateTitle = title,
                        candidateArtist = artist,
                        candidateDurationSeconds = durationMs / 1000.0,
                        request = request,
                        durationToleranceSeconds = 6.0,
                    )
                ) {
                    continue
                }
                add(Candidate(id, title, artist, durationMs))
            }
        }.sortedBy { candidate ->
            if (request.durationSeconds > 0L && candidate.durationMs > 0L) {
                kotlin.math.abs(candidate.durationMs / 1000L - request.durationSeconds)
            } else {
                Long.MAX_VALUE
            }
        }.take(3)

        for (candidate in candidates) {
            val lyricText = fetchText(
                url = "https://music.163.com/api/song/lyric",
                params = mapOf(
                    "id" to candidate.id.toString(),
                    "lv" to "-1",
                    "kv" to "-1",
                    "tv" to "-1",
                ),
                headers = mapOf("Referer" to "https://music.163.com/"),
            ) ?: continue
            val lrc = runCatching {
                JSONObject(lyricText).optJSONObject("lrc")?.optString("lyric")
            }.getOrNull().orEmpty()
            if (lrc.isBlank()) continue
            parseSyncedText(
                content = lrc,
                request = request,
                providerId = PROVIDER_NETEASE,
                providerName = "NetEase Lyrics",
                attribution = "Lyrics from NetEase Cloud Music",
            )?.let { return it }
        }
        return null
    }

    private suspend fun fetchLrcRed(request: LyricsRequest): LyricsDocument? {
        val query = "${request.title} ${request.primaryArtist}"
        val searchText = fetchText(
            url = "https://lrc.red/search.json",
            params = mapOf("q" to query),
            headers = mapOf("User-Agent" to USER_AGENT),
        ) ?: return null
        val hits = runCatching { JSONObject(searchText).optJSONArray("hits") }.getOrNull() ?: return null

        var best: Pair<JSONObject, Double>? = null
        for (index in 0 until hits.length()) {
            val hit = hits.optJSONObject(index) ?: continue
            if (!LyricsValidator.metadataMatches(
                    candidateTitle = hit.optString("title"),
                    candidateArtist = hit.optString("artist"),
                    candidateDurationSeconds = hit.optDouble("duration", 0.0),
                    request = request,
                    durationToleranceSeconds = 6.0,
                )) {
                continue
            }
            val diff = kotlin.math.abs(
                hit.optDouble("duration", 0.0) - request.durationSeconds.toDouble(),
            )
            if (best == null || diff < best.second) best = hit to diff
        }

        val isrc = best?.first?.optString("isrc")?.takeIf { it.isNotBlank() } ?: return null
        val lrc = fetchText(
            url = "https://lrc.red/s/${isrc.encodeURLPathPart()}.lrc",
            headers = mapOf("User-Agent" to USER_AGENT),
        ) ?: return null
        if (lrc.isBlank()) return null
        return parseSyncedText(
            content = lrc,
            request = request,
            providerId = PROVIDER_LRC_RED,
            providerName = "LRC.RED",
            attribution = "Lyrics from LRC.RED",
        )
    }

    private suspend fun fetchLrcLib(request: LyricsRequest): LyricsDocument? {
        val text = fetchText(
            url = "https://lrclib.net/api/get",
            params = buildMap {
                put("track_name", request.title)
                put("artist_name", request.artist)
                request.album?.takeIf { it.isNotBlank() }?.let { put("album_name", it) }
                if (request.durationSeconds > 0) put("duration", request.durationSeconds.toString())
            },
            headers = mapOf("User-Agent" to USER_AGENT),
        ) ?: return null
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (json.optBoolean("instrumental")) return null
        if (!LyricsValidator.metadataMatches(
                candidateTitle = json.optString("trackName"),
                candidateArtist = json.optString("artistName"),
                candidateDurationSeconds = json.optDouble("duration", 0.0),
                request = request,
                durationToleranceSeconds = 5.0,
            )) {
            return null
        }
        val synced = json.optString("syncedLyrics")
        if (synced.isNotBlank()) {
            parseSyncedText(
                content = synced,
                request = request,
                providerId = PROVIDER_LRCLIB,
                providerName = "LRCLIB",
                attribution = null,
            )?.let { return it }
        }
        val plain = json.optString("plainLyrics")
        return plain.takeIf { it.isNotBlank() }?.let {
            plainDocument(it, request, PROVIDER_LRCLIB, "LRCLIB", null)
        }
    }

    private suspend fun fetchLyricsOvh(request: LyricsRequest): LyricsDocument? {
        val artist = request.primaryArtist.encodeURLPathPart()
        val title = request.title.encodeURLPathPart()
        val text = fetchText(url = "https://api.lyrics.ovh/v1/$artist/$title") ?: return null
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val lyrics = json.optString("lyrics")
        return lyrics.takeIf { it.isNotBlank() }?.let {
            plainDocument(it, request, PROVIDER_LYRICS_OVH, "lyrics.ovh", null)
        }
    }

    private suspend fun fetchInnerTubeX(request: LyricsRequest): LyricsDocument? {
        val synced = runCatching { innerTubeClient.syncedLyricsForVideo(request.trackId) }.getOrNull()
        val syncedLines = synced?.lines.orEmpty()
            .filter { it.text.isNotBlank() }
            .map { line ->
                LyricsLine(
                    text = line.text,
                    startMs = line.startMillis.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                    endMs = line.endMillis.coerceAtLeast(line.startMillis)
                        .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                )
            }
        if (syncedLines.isNotEmpty()) {
            return LyricsDocument(
                trackId = request.trackId,
                providerId = PROVIDER_INNERTUBEX,
                providerName = "InnerTubeX",
                syncLevel = LyricsSyncLevel.LINE,
                lines = syncedLines,
                attribution = null,
            )
        }

        val queue = runCatching { innerTubeClient.watchQueue(request.trackId) }.getOrNull()
        val browseId = queue?.lyricsBrowseId ?: return null
        val plainText = runCatching { innerTubeClient.lyrics(browseId)?.text }.getOrNull()
        return plainText?.takeIf { it.isNotBlank() }?.let {
            plainDocument(it, request, PROVIDER_INNERTUBEX, "InnerTubeX", null)
        }
    }

    private suspend fun parseSyncedText(
        content: String,
        request: LyricsRequest,
        providerId: String,
        providerName: String,
        attribution: String?,
    ): LyricsDocument? {
        val document = withContext(Dispatchers.Default) {
            parseSyncedDocument(content, request, providerId, providerName, attribution)
        }
        return document ?: plainDocument(content, request, providerId, providerName, attribution)
    }

    private fun plainDocument(
        text: String,
        request: LyricsRequest,
        providerId: String,
        providerName: String,
        attribution: String?,
    ): LyricsDocument? {
        val lines = text.lineSequence()
            .map { LyricsLine(text = it) }
            .toList()
        if (lines.none { it.text.isNotBlank() }) return null
        return LyricsDocument(
            trackId = request.trackId,
            providerId = providerId,
            providerName = providerName,
            syncLevel = LyricsSyncLevel.PLAIN,
            lines = lines,
            attribution = attribution,
        )
    }

    private suspend fun fetchText(
        url: String,
        params: Map<String, String> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
    ): String? {
        val response = httpClient.get(url) {
            params.forEach { (key, value) -> parameter(key, value) }
            headers.forEach { (key, value) -> header(key, value) }
            header("User-Agent", headers["User-Agent"] ?: USER_AGENT)
            header("Accept", "application/json, text/plain, */*")
        }
        val status = response.status.value
        if (status == 404) return null
        if (status !in 200..299) {
            throw LyricsProviderException("HTTP $status", status)
        }
        // Bounded read: never materialize an unbounded body from a third-party
        // endpoint (a huge 200 response would otherwise OOM the process).
        val buffer = ByteArray(MAX_LYRICS_TEXT_BYTES + 1)
        val source = response.bodyAsChannel().readRemaining(buffer.size.toLong())
        var total = 0
        while (total < buffer.size) {
            val read = source.readAtMostTo(buffer, total, buffer.size - total)
            if (read <= 0) break
            total += read
        }
        if (total > MAX_LYRICS_TEXT_BYTES) {
            throw LyricsProviderException("Respons terlalu besar", 413)
        }
        return buffer.decodeToString(0, total).takeIf { it.isNotBlank() }
    }

    private companion object {
        const val MAX_LYRICS_TEXT_BYTES = 2_000_000
    }
}

internal fun parseSyncedDocument(
    content: String,
    request: LyricsRequest,
    providerId: String,
    providerName: String,
    attribution: String?,
): LyricsDocument? {
    val parsed = runCatching { AutoParser().parse(content) }.getOrNull()
    val lines = parsed?.lines.orEmpty().mapNotNull { line ->
        when (line) {
            is KaraokeLine -> {
                val words = line.syllables.map { syllable ->
                    LyricsWord(
                        text = syllable.content,
                        startMs = syllable.start,
                        endMs = syllable.end,
                        phonetic = syllable.phonetic?.takeIf { it.isNotBlank() }
                            ?: Romanizer.romanize(syllable.content),
                        phoneticSeparatorBefore = syllable.phoneticSeparatorBefore
                            ?.takeIf { it.isNotEmpty() },
                    )
                }
                LyricsLine(
                    text = words.joinToString("") { it.text },
                    startMs = line.start,
                    endMs = line.end,
                    words = words,
                    phonetic = line.phonetic?.takeIf { it.isNotBlank() }
                        ?: buildLinePhonetic(words),
                )
            }

            is SyncedLine -> LyricsLine(
                text = line.content,
                startMs = line.start,
                endMs = line.end,
                phonetic = Romanizer.romanize(line.content),
            )

            else -> null
        }
    }

    if (lines.isEmpty()) return null

    val hasWords = lines.any { it.words.isNotEmpty() }
    val level = when {
        !hasWords -> LyricsSyncLevel.LINE
        declaredTtmlSyncLevel(content) == LyricsSyncLevel.SYLLABLE -> LyricsSyncLevel.SYLLABLE
        else -> LyricsSyncLevel.WORD
    }
    return LyricsDocument(
        trackId = request.trackId,
        providerId = providerId,
        providerName = providerName,
        syncLevel = level,
        lines = lines,
        attribution = attribution,
    )
}

private val TTML_TIMING_REGEX = Regex(
    """(?:itunes:)?timing\s*=\s*["']([^"']+)["']""",
    RegexOption.IGNORE_CASE,
)

/** TTML declares word/syllable granularity on the root element. Only a
 *  declared syllable/character timing enables the floating syllable effect;
 *  ordinary word timing (and LRC enhanced formats) stays [LyricsSyncLevel.WORD]. */
internal fun declaredTtmlSyncLevel(content: String): LyricsSyncLevel? {
    val timing = TTML_TIMING_REGEX.find(content)?.groupValues?.getOrNull(1)?.lowercase() ?: return null
    return when (timing) {
        "syllable", "character" -> LyricsSyncLevel.SYLLABLE
        "word" -> LyricsSyncLevel.WORD
        "line" -> LyricsSyncLevel.LINE
        else -> null
    }
}

/** Joins per-word phonetics with their provider separators, falling
 *  back to spaces. Returns null when no word carries a phonetic. */
private fun buildLinePhonetic(words: List<LyricsWord>): String? {
    if (words.none { it.phonetic != null }) return null
    val out = StringBuilder()
    words.forEachIndexed { index, word ->
        val phonetic = word.phonetic ?: return@forEachIndexed
        if (index > 0 && out.isNotEmpty()) {
            out.append(word.phoneticSeparatorBefore ?: " ")
        }
        out.append(phonetic)
    }
    return out.toString().takeIf { it.isNotBlank() }
}
