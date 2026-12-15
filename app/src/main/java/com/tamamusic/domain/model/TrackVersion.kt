package com.tamamusic.domain.model

/**
 * Editorial classification of alternate versions. Streaming catalogues are
 * full of slowed/reverb/remix uploads whose titles are close enough to the
 * original to outrank it. The classifier is deliberately conservative: a
 * variant keyword only counts when it appears inside brackets, or after a
 * separator such as " - ", "|" or ":". A song literally called
 * "Live and Let Die" therefore stays classified as the original.
 */
enum class TrackVersion(val rank: Int, val label: String?) {
    ORIGINAL(0, null),
    REMASTER(1, "Remaster"),
    LIVE(2, "Live"),
    ACOUSTIC(3, "Akustik"),
    COVER(4, "Cover"),
    REMIX(5, "Remix"),
    SLOWED(6, "Slowed"),
    SPED_UP(7, "Speed up"),
    INSTRUMENTAL(8, "Instrumental"),
    KARAOKE(9, "Karaoke"),
    LOOP(10, "Loop"),
    ;

    val isVariant: Boolean
        get() = this != ORIGINAL && this != REMASTER

    /** Remasters keep the original recording, so they still pass an "Ori" filter. */
    val countsAsOriginal: Boolean
        get() = this == ORIGINAL || this == REMASTER
}

data class TrackVersionInfo(
    val version: TrackVersion,
    val keyword: String? = null,
)

object TrackVersionDetector {

    private data class Rule(val version: TrackVersion, val keywords: List<String>)

    // Ordered by severity. The first matching group wins.
    private val rules = listOf(
        Rule(
            TrackVersion.LOOP,
            listOf(
                "1 hour", "1hour", "one hour", "10 hours", "10hours", "loop", "looped",
                "full album", "full ep", "mega mix", "megamix", "mashup", "medley",
                "compilation", "nonstop", "non stop",
            ),
        ),
        Rule(
            TrackVersion.KARAOKE,
            listOf("karaoke", "backing track", "minus one", "minusone"),
        ),
        Rule(
            TrackVersion.INSTRUMENTAL,
            listOf("instrumental", "inst.", "no vocals", "off vocal", "offvocal"),
        ),
        Rule(
            TrackVersion.SLOWED,
            listOf(
                "slowed", "slowed + reverb", "slowed and reverb", "reverb", "reverb version",
                "daycore", "half speed", "slow version", "slow ver", "versi lambat",
                "diperlambat", "dilambatkan", "slow",
            ),
        ),
        Rule(
            TrackVersion.SPED_UP,
            listOf(
                "sped up", "spedup", "speed up", "speedup", "nightcore", "fast version",
                "versi cepat", "dipercepat",
            ),
        ),
        Rule(
            TrackVersion.REMIX,
            listOf(
                "remix", "rmx", "bootleg", "flip", "rework", "vip mix", "club mix",
                "extended mix", "radio edit", "dj", "8d", "8d audio", "spatial audio",
                "bass boosted", "bass boost", "tiktok", "viral", "trending",
            ),
        ),
        Rule(
            TrackVersion.COVER,
            listOf(
                "cover", "cover by", "tribute", "in the style of", "rendition",
                "originally performed by", "dinyanyikan oleh",
            ),
        ),
        Rule(
            TrackVersion.LIVE,
            listOf(
                "live", "live at", "live from", "live version", "in concert", "concert",
                "live performance", "live session", "session", "unplugged",
            ),
        ),
        Rule(
            TrackVersion.ACOUSTIC,
            listOf(
                "acoustic", "akustik", "piano version", "piano", "stripped",
                "orchestral", "strings version",
            ),
        ),
        Rule(
            TrackVersion.REMASTER,
            listOf(
                "remaster", "remastered", "remasterizado", "digitally remastered",
                "anniversary edition", "deluxe edition", "deluxe", "expanded edition",
                "bonus track",
            ),
        ),
    )

    private val originalPhrases = listOf(
        "original mix", "original version", "original audio", "versi asli", "original",
    )

    private val bracketRegex = Regex("[\\[(\\{]([^\\])\\}]+)[\\])}]")
    private val separatorRegex = Regex("\\s+[-–—|~:]\\s+")

    private val genericTitles = setOf(
        "intro", "outro", "interlude", "skit", "prelude", "untitled",
    )

    private val noisePhrases = listOf(
        "official music video", "official video", "official audio", "official lyric video",
        "lyric video", "lyrics", "visualizer", "audio", "hd", "4k", "mv", "m/v",
        "explicit", "clean version", "clean", "from the album", "album version",
    )

    fun detect(track: Track): TrackVersionInfo = detect(track.title)

    fun detect(title: String): TrackVersionInfo {
        val normalized = title.lowercase()
        val segments = modifierSegments(normalized)
        if (segments.isEmpty()) return TrackVersionInfo(TrackVersion.ORIGINAL)

        // "Original Mix" is a DJ term for the original recording, not a remix.
        segments.forEach { segment ->
            originalPhrases.forEach { phrase ->
                if (segment.containsWord(phrase)) {
                    return TrackVersionInfo(TrackVersion.ORIGINAL, phrase)
                }
            }
        }

        rules.forEach { rule ->
            rule.keywords.forEach { keyword ->
                if (segments.any { it.containsWord(keyword) }) {
                    return TrackVersionInfo(rule.version, keyword)
                }
            }
        }
        return TrackVersionInfo(TrackVersion.ORIGINAL)
    }

    /** Groups alternate uploads of the same work: normalised title + main artist. */
    fun workKey(track: Track): String {
        val title = normalizedTitle(track.title)
        val artist = track.primaryArtist
            .lowercase()
            .substringBefore(" - topic")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
        if (title.isBlank() || title in genericTitles) {
            return "${title.ifBlank { track.title.lowercase() }}|$artist|${track.id}"
        }
        return "$title|$artist"
    }

    /** Strips variant suffixes, feature lists and upload noise for grouping. */
    fun normalizedTitle(title: String): String {
        var result = title.lowercase()

        result = bracketRegex.replace(result) { match ->
            val inner = match.groupValues[1]
            val removable = containsVariantKeyword(inner) ||
                noisePhrases.any { inner.containsWord(it) }
            if (removable) " " else " ${match.value} "
        }

        val parts = result.split(separatorRegex)
        if (parts.size > 1) {
            val head = parts.first()
            val tail = parts.drop(1).filterNot { part ->
                containsVariantKeyword(part) || noisePhrases.any { part.containsWord(it) }
            }
            result = (listOf(head) + tail).joinToString(" ")
        }

        result = result.replace(
            Regex("(?i)\\b(feat\\.?|ft\\.?|featuring)\\b.*$"),
            " ",
        )
        noisePhrases.forEach { phrase ->
            result = result.replace(Regex("(?i)\\b${Regex.escape(phrase)}\\b"), " ")
        }
        return result
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /** Label shown next to search results, e.g. "Slowed" or "Live". */
    fun labelFor(track: Track): String? = detect(track).version.label

    /**
     * When the user explicitly types "remix", "slowed", "live" and so on,
     * alternate versions are the intended result and must not be penalised.
     */
    fun queryRequestsVariant(query: String): Boolean {
        val text = query.lowercase()
        return rules.any { rule -> rule.keywords.any { text.containsWord(it) } }
    }

    private fun modifierSegments(lowercaseTitle: String): List<String> {
        val segments = mutableListOf<String>()
        bracketRegex.findAll(lowercaseTitle).forEach { match ->
            segments += match.groupValues[1]
        }
        val parts = lowercaseTitle.split(separatorRegex)
        if (parts.size > 1) {
            segments += parts.drop(1)
        }
        return segments.filter { it.isNotBlank() }
    }

    private fun containsVariantKeyword(segment: String): Boolean {
        val text = segment.lowercase()
        if (originalPhrases.any { text.containsWord(it) }) return true
        return rules.any { rule -> rule.keywords.any { text.containsWord(it) } }
    }

    private fun String.containsWord(keyword: String): Boolean {
        if (keyword.isEmpty()) return false
        val escaped = Regex.escape(keyword)
        return Regex("(?<![\\p{L}\\p{N}])$escaped(?![\\p{L}\\p{N}])").containsMatchIn(this)
    }
}

/**
 * Keeps one representative per work, favouring the original studio recording.
 * Groups keep their first appearance order so charts and rails stay stable.
 */
object OriginalityFilter {

    fun preferOriginals(tracks: List<Track>): List<Track> {
        if (tracks.size < 2) return tracks

        val groups = LinkedHashMap<String, MutableList<IndexedTrack>>()
        tracks.forEachIndexed { index, track ->
            groups.getOrPut(TrackVersionDetector.workKey(track)) { mutableListOf() }
                .add(IndexedTrack(index, track))
        }
        if (groups.size == tracks.size) return tracks

        val result = ArrayList<Track>(groups.size)
        groups.values.forEach { group ->
            val best = group.minWithOrNull(
                compareBy<IndexedTrack> { TrackVersionDetector.detect(it.track).version.rank }
                    .thenByDescending { it.track.officialSignals() }
                    .thenBy { it.index },
            )
            best?.track?.let(result::add)
        }
        return result
    }

    private data class IndexedTrack(val index: Int, val track: Track)

    private fun Track.officialSignals(): Int {
        var signals = 0
        if (!album.isNullOrBlank()) signals += 2
        if (albumId != null) signals += 1
        val duration = durationSeconds ?: 0
        if (duration in 60..600) signals += 2
        if (duration > 900) signals -= 2
        return signals
    }
}

fun Track.versionInfo(): TrackVersionInfo = TrackVersionDetector.detect(this)

fun Track.versionLabel(): String? = versionInfo().version.label
