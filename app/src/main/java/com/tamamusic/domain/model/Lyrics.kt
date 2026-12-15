package com.tamamusic.domain.model

enum class LyricsSyncLevel(val rank: Int) {
    SYLLABLE(3),
    WORD(2),
    LINE(1),
    PLAIN(0),
}

data class LyricsWord(
    val text: String,
    val startMs: Int,
    val endMs: Int,
    /** Provider phonetic/romanization for this word or syllable, when the
     *  source supplies one (TTML). Null otherwise; generation happens at
     *  mapping time in the provider layer, never in the renderer. */
    val phonetic: String? = null,
    /** Separator to render before this segment's phonetic (TTML carries
     *  apostrophes etc. between syllables). Null means a plain space. */
    val phoneticSeparatorBefore: String? = null,
)

data class LyricsLine(
    val text: String,
    val startMs: Int? = null,
    val endMs: Int? = null,
    val words: List<LyricsWord> = emptyList(),
    /** Line-level phonetic/romanization when the source only provides one
     *  per line (or when generated for a plain synced line). */
    val phonetic: String? = null,
)

data class LyricsDocument(
    val trackId: String,
    val providerId: String,
    val providerName: String,
    val syncLevel: LyricsSyncLevel,
    val lines: List<LyricsLine>,
    val attribution: String? = null,
)

data class LyricsRequest(
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long,
) {
    val primaryArtist: String
        get() = artist.substringBefore(",").trim().ifBlank { artist }

    val durationSeconds: Long
        get() = if (durationMs > 0L) durationMs / 1000L else 0L
}

data class LyricsProviderDescriptor(
    val id: String,
    val displayName: String,
    val available: Boolean = true,
    val unavailableReason: String? = null,
    val attributionRequired: Boolean = false,
)

object LyricsValidator {

    fun isValid(document: LyricsDocument, request: LyricsRequest): Boolean {
        if (document.lines.isEmpty()) return false
        val nonBlank = document.lines.count { it.text.isNotBlank() }
        if (nonBlank == 0) return false

        if (document.syncLevel == LyricsSyncLevel.PLAIN) return true

        var previousStart = -1
        for (line in document.lines) {
            val start = line.startMs ?: return false
            val end = line.endMs ?: return false
            if (start < 0 || end < start || start < previousStart) return false
            previousStart = start
            if (request.durationMs > 0L) {
                if (start.toLong() > request.durationMs + 5_000L) return false
                if (end.toLong() > request.durationMs + 10_000L) return false
            }
            for (word in line.words) {
                if (word.startMs < 0 || word.endMs < word.startMs) return false
            }
        }
        return true
    }

    fun metadataMatches(
        candidateTitle: String,
        candidateArtist: String,
        candidateDurationSeconds: Double,
        request: LyricsRequest,
        durationToleranceSeconds: Double = 5.0,
    ): Boolean {
        if (!titlesMatch(candidateTitle, request.title)) return false
        if (!artistsMatch(candidateArtist, request.artist)) return false
        if (candidateDurationSeconds > 0.0 && request.durationSeconds > 0L) {
            val diff = kotlin.math.abs(candidateDurationSeconds - request.durationSeconds.toDouble())
            if (diff > durationToleranceSeconds) return false
        }
        return true
    }

    fun titlesMatch(left: String, right: String): Boolean {
        val a = normalizeTitle(left)
        val b = normalizeTitle(right)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        return tokenJaccard(a, b) >= 0.6
    }

    fun artistsMatch(left: String, right: String): Boolean {
        val a = normalizeArtist(left)
        val b = normalizeArtist(right)
        if (a.isEmpty() || b.isEmpty()) return true
        if (a == b || a in b || b in a) return true
        return tokenJaccard(a, b) >= 0.5
    }

    fun normalizeTitle(value: String): String {
        var text = value.lowercase()
        text = Regex("\\([^)]*\\)|\\[[^\\]]*\\]").replace(text, " ")
        text = text.substringBefore(" feat")
        text = text.substringBefore(" ft.")
        text = text.substringBefore(" - remaster")
        text = text.substringBefore(" - live")
        return normalizeTokens(text)
    }

    fun normalizeArtist(value: String): String {
        val primary = value.substringBefore(",").substringBefore(" feat").substringBefore(" ft.")
        return normalizeTokens(primary.lowercase())
    }

    private fun normalizeTokens(value: String): String =
        value.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().replace(Regex("\\s+"), " ")

    private fun tokenJaccard(left: String, right: String): Double {
        val a = left.split(" ").filter { it.isNotBlank() }.toSet()
        val b = right.split(" ").filter { it.isNotBlank() }.toSet()
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = a.intersect(b).size.toDouble()
        val union = a.union(b).size.toDouble()
        return if (union == 0.0) 0.0 else intersection / union
    }
}

object LyricsPositioning {

    /**
     * Upper-bound binary search over precomputed start times (milliseconds).
     * Untimed slots should be [Long.MAX_VALUE] so they never become active.
     * Returns the index of the last start <= [positionMs], or -1.
     */
    fun activeIndex(startsMs: LongArray, positionMs: Long): Int {
        if (startsMs.isEmpty()) return -1
        var low = 0
        var high = startsMs.lastIndex
        var candidate = -1
        while (low <= high) {
            val mid = (low + high).ushr(1)
            if (startsMs[mid] <= positionMs) {
                candidate = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return candidate
    }

    /**
     * Upper-bound binary search over the timed lines. Returns the index of the
     * last line whose start is <= [positionMs], or -1 when the position is
     * before the first line / the document is untimed.
     *
     * [lines] must be sorted by [LyricsLine.startMs] (the parser and validator
     * guarantee this). Untimed lines are treated as "not started yet" so plain
     * LRC documents never produce a false active line.
     */
    fun activeLineIndex(lines: List<LyricsLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var low = 0
        var high = lines.lastIndex
        var candidate = -1
        while (low <= high) {
            val mid = (low + high).ushr(1)
            val start = lines[mid].startMs?.toLong() ?: Long.MAX_VALUE
            if (start <= positionMs) {
                candidate = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return candidate
    }
}
