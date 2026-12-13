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
)

data class LyricsLine(
    val text: String,
    val startMs: Int? = null,
    val endMs: Int? = null,
    val words: List<LyricsWord> = emptyList(),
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

    fun activeLineIndex(lines: List<LyricsLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var active = -1
        for (index in lines.indices) {
            val start = lines[index].startMs ?: continue
            if (positionMs >= start.toLong()) {
                active = index
            } else {
                break
            }
        }
        return active
    }
}
