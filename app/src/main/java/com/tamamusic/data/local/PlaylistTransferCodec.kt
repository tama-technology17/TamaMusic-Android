package com.tamamusic.data.local

import com.tamamusic.domain.model.Track
import java.nio.charset.Charset

/** One playlist recovered from an imported file. */
data class ImportedPlaylist(
    val name: String,
    val tracks: List<Track>,
)

/**
 * One row of an imported file before any matching against the library.
 * Only [title] is required by the import spec; everything else is a hint
 * used to resolve the row to a playable [Track].
 */
data class ImportedRow(
    val title: String,
    val artist: String = "",
    val album: String? = null,
    val durationSeconds: Int? = null,
    val videoId: String? = null,
    val path: String? = null,
    val artworkUrl: String? = null,
    val artistId: String? = null,
    val albumId: String? = null,
    val explicit: Boolean = false,
    /** Playlist this row belonged to in the source file, if it said so. */
    val sourcePlaylist: String? = null,
    /** True when the source marked the row as a favorite. */
    val fromFavorites: Boolean = false,
)

/** Result of parsing an imported file: recoverable playlists plus a count of
 *  rows/lines that could not be understood (reported, never fatal). */
data class ParsedImport(
    val playlists: List<ImportedPlaylist>,
    val skippedRows: Int = 0,
    val format: TransferFormat = TransferFormat.CSV,
)

enum class TransferFormat {
    CSV,
    M3U,
}

private const val CSV_HEADER =
    "videoId,judul,artis,album,durasiDetik,artworkUrl,playlistId,playlist,lokasi"
private const val TAMAMUSIC_MARKER_PREFIX = "#TAMAMUSIC:"
private const val FAVORITES_LOCATION = "FAVORIT"
private const val PLAYLIST_LOCATION = "PLAYLIST"

/**
 * Pure export/import codec for CSV and M3U8 library transfers.
 *
 * Import is intentionally forgiving because real-world files are messy:
 * the format is detected from content (never the file name), CSV delimiter
 * and header aliases are sniffed from the first lines, UTF-8/UTF-16 BOMs
 * and Windows-1252 bytes are tolerated, and unusable rows are counted and
 * skipped instead of aborting the whole import.
 */
object PlaylistTransferCodec {

    // -- Export -------------------------------------------------------------

    fun exportCsv(library: LibraryData): String {
        val out = StringBuilder()
        out.append('\uFEFF').append(CSV_HEADER).append("\r\n")
        fun row(track: Track, playlistId: String, playlist: String, location: String) {
            out.append(csvRow(listOf(
                track.id,
                track.title,
                track.artist,
                track.album.orEmpty(),
                track.durationSeconds?.toString().orEmpty(),
                track.artworkUrl.orEmpty(),
                playlistId,
                playlist,
                location,
            ))).append("\r\n")
        }
        library.favorites.forEach { row(it, "", "", FAVORITES_LOCATION) }
        library.playlists.forEach { playlist ->
            playlist.tracks.forEach { row(it, playlist.id, playlist.name, PLAYLIST_LOCATION) }
        }
        return out.toString()
    }

    fun exportM3u(name: String, tracks: List<Track>, playlistId: String? = null): String {
        val out = StringBuilder()
        out.append("#EXTM3U\n")
        out.append("$TAMAMUSIC_MARKER_PREFIX")
            .append("name=").append(percentEncode(name))
        if (!playlistId.isNullOrBlank()) {
            out.append(";playlistId=").append(percentEncode(playlistId))
        }
        out.append("\n")
        tracks.forEach { track ->
            val duration = track.durationSeconds ?: -1
            // Display line only: raw newlines would split the #EXTINF line.
            // The lossless title/artist ride in the marker below.
            val displayTitle = track.title.replace('\n', ' ').replace('\r', ' ')
            val displayArtist = track.artist.replace('\n', ' ').replace('\r', ' ')
            out.append("#EXTINF:").append(duration).append(",")
                .append(displayTitle).append(" - ").append(displayArtist).append("\n")
            val extras = buildList {
                add("title" to track.title)
                track.artworkUrl?.takeIf { it.isNotBlank() }?.let { add("artworkUrl" to it) }
                track.album?.takeIf { it.isNotBlank() }?.let { add("album" to it) }
                track.artist.takeIf { it.isNotBlank() }?.let { add("artist" to it) }
                track.artistId?.takeIf { it.isNotBlank() }?.let { add("artistId" to it) }
                track.albumId?.takeIf { it.isNotBlank() }?.let { add("albumId" to it) }
                if (track.explicit) add("explicit" to "true")
                if (track.durationSeconds != null) add("duration" to track.durationSeconds.toString())
            }
            if (extras.isNotEmpty()) {
                out.append("$TAMAMUSIC_MARKER_PREFIX")
                    .append(extras.joinToString(";") { "${it.first}=${percentEncode(it.second)}" })
                    .append("\n")
            }
            out.append("https://music.youtube.com/watch?v=").append(track.id).append("\n")
        }
        return out.toString()
    }

    // -- Import: format detection ------------------------------------------

    /**
     * Parses [text] into raw rows for the preview/matching flow. Unlike
     * [parseImport] this keeps title-only rows (no videoId) so the matcher
     * can resolve them through the library or a search. Rows that are
     * completely empty are dropped; unusable lines are counted nowhere —
     * the matcher reports them as not found.
     */
    fun parseRows(text: String): Pair<List<ImportedRow>, TransferFormat> {
        val format = detectFormat(text)
        val rows = when (format) {
            TransferFormat.CSV -> parseCsvRows(text)
            TransferFormat.M3U -> parseM3uRows(text)
        }
        return rows to format
    }

    private fun parseCsvRows(rawText: String): List<ImportedRow> {
        val text = rawText.removePrefix("\uFEFF")
        if (text.isBlank()) return emptyList()
        val lines = text.lineSequence().toList()
        val delimiter = sniffDelimiter(lines)
        val headerIndex = lines.indexOfFirst { it.isNotBlank() }
        if (headerIndex < 0) return emptyList()

        val headerCells = parseCsvLine(lines[headerIndex], delimiter)
            .map { normalizeHeader(it) }
        val detectedIndex = buildColumnIndex(headerCells)
        val aliasHits = headerCells.count { headerAliases.containsKey(it) }
        val hasHeader = detectedIndex.isNotEmpty() &&
            (aliasHits >= 2 && aliasHits * 2 >= headerCells.size ||
                (headerCells.size == 1 && aliasHits == 1))
        val columnIndex = if (hasHeader) detectedIndex else canonicalColumnIndex
        val dataStart = if (hasHeader) headerIndex + 1 else headerIndex

        fun cell(cells: List<String>, column: CsvColumn): String =
            columnIndex[column]?.let { cells.getOrElse(it) { "" } }.orEmpty().trim()

        val rows = mutableListOf<ImportedRow>()
        var lineIndex = dataStart
        while (lineIndex < lines.size) {
            var logical = lines[lineIndex]
            while (hasOpenQuote(logical.trimEnd()) && lineIndex + 1 < lines.size) {
                lineIndex++
                logical += "\n" + lines[lineIndex]
            }
            lineIndex++
            if (logical.isBlank()) continue
            val cells = parseCsvLine(logical, delimiter)
            if (cells.all { it.isBlank() }) continue
            val title = cell(cells, CsvColumn.TITLE)
            val path = cell(cells, CsvColumn.PATH)
            val videoId = cell(cells, CsvColumn.VIDEO_ID)
                .takeIf { isPlausibleVideoId(it) }
                ?: extractVideoId(path)
            val playlistName = cell(cells, CsvColumn.PLAYLIST_NAME)
            val location = cell(cells, CsvColumn.LOCATION).uppercase()
            if (title.isBlank() && videoId == null && path.isBlank()) continue
            rows += ImportedRow(
                title = title,
                artist = cell(cells, CsvColumn.ARTIST),
                album = cell(cells, CsvColumn.ALBUM).takeIf { it.isNotBlank() },
                durationSeconds = parseDurationSeconds(cell(cells, CsvColumn.DURATION)),
                videoId = videoId,
                path = path.takeIf { it.isNotBlank() },
                artworkUrl = cell(cells, CsvColumn.ARTWORK_URL).takeIf { it.isNotBlank() },
                artistId = cell(cells, CsvColumn.ARTIST_ID).takeIf { it.isNotBlank() },
                albumId = cell(cells, CsvColumn.ALBUM_ID).takeIf { it.isNotBlank() },
                explicit = cell(cells, CsvColumn.EXPLICIT)
                    .equals("true", ignoreCase = true) ||
                    cell(cells, CsvColumn.EXPLICIT) == "1",
                sourcePlaylist = playlistName.takeIf { it.isNotBlank() },
                fromFavorites = location == FAVORITES_LOCATION,
            )
        }
        return rows
    }

    private fun parseM3uRows(rawText: String): List<ImportedRow> {
        val text = rawText.removePrefix("\uFEFF")
        val rows = mutableListOf<ImportedRow>()
        var pendingTitle: String? = null
        var pendingDuration: Int? = null
        var pendingMeta: Map<String, String> = emptyMap()
        var playlistName: String? = null

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> Unit
                line.startsWith(TAMAMUSIC_MARKER_PREFIX, ignoreCase = true) -> {
                    val pairs = parseMarkerPairs(line.substring(TAMAMUSIC_MARKER_PREFIX.length))
                    if (pendingTitle == null && rows.isEmpty()) {
                        pairs["name"]?.let { percentDecode(it) }?.takeIf { it.isNotBlank() }
                            ?.let { playlistName = it }
                    } else {
                        pendingMeta = pairs
                    }
                }
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val comma = line.indexOf(',')
                    val durationPart = if (comma > 7) line.substring(8, comma) else ""
                    pendingDuration = durationPart.trim().toIntOrNull()?.takeIf { it > 0 }
                    pendingTitle = if (comma >= 0) line.substring(comma + 1).trim() else null
                }
                line.startsWith("#") -> Unit
                line.isEmpty() -> Unit
                else -> {
                    val videoId = extractVideoId(line)
                    val (splitTitle, splitArtist) = splitTitleArtist(
                        pendingTitle,
                        hasTamaMetadata = pendingMeta.isNotEmpty(),
                        artistKnown = false,
                    )
                    val markerArtist = pendingMeta["artist"]?.let { percentDecode(it) }
                    val markerTitle = pendingMeta["title"]?.let { percentDecode(it) }
                    val title = markerTitle ?: when {
                        markerArtist != null -> {
                            val label = pendingTitle.orEmpty().trim()
                            val suffix = " - $markerArtist"
                            if (label.endsWith(suffix)) label.dropLast(suffix.length).trim()
                            else label
                        }
                        pendingMeta.isNotEmpty() -> pendingTitle?.trim().orEmpty()
                        else -> splitTitle
                    }
                    rows += ImportedRow(
                        title = title,
                        artist = markerArtist ?: splitArtist,
                        album = pendingMeta["album"]?.let { percentDecode(it) },
                        durationSeconds = pendingMeta["duration"]?.toIntOrNull()
                            ?: pendingDuration,
                        videoId = videoId,
                        path = line.takeIf { it.isNotBlank() },
                        artworkUrl = pendingMeta["artworkUrl"]?.let { percentDecode(it) },
                        artistId = pendingMeta["artistId"]?.let { percentDecode(it) },
                        albumId = pendingMeta["albumId"]?.let { percentDecode(it) },
                        explicit = pendingMeta["explicit"].equals("true", ignoreCase = true),
                        sourcePlaylist = playlistName,
                        fromFavorites = false,
                    )
                    pendingTitle = null
                    pendingDuration = null
                    pendingMeta = emptyMap()
                }
            }
        }
        return rows
    }

    fun detectFormat(text: String): TransferFormat {
        val head = text.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
            .removePrefix("\uFEFF")
            .trimStart()
        return if (
            head.startsWith("#EXTM3U", ignoreCase = true) ||
            head.startsWith(TAMAMUSIC_MARKER_PREFIX, ignoreCase = true) ||
            looksLikeM3u(text)
        ) {
            TransferFormat.M3U
        } else {
            TransferFormat.CSV
        }
    }

    private fun looksLikeM3u(text: String): Boolean {
        var sawExtInf = false
        var sawUrlLine = false
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#EXTINF", ignoreCase = true)) sawExtInf = true
            if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) sawUrlLine = true
            if (sawExtInf && sawUrlLine) return true
        }
        return false
    }

    fun parseImport(text: String): ParsedImport =
        when (detectFormat(text)) {
            TransferFormat.CSV -> parseCsv(text)
            TransferFormat.M3U -> parseM3u(text, fallbackName = "Playlist impor")
        }

    // -- Import: CSV --------------------------------------------------------

    fun parseCsv(rawText: String): ParsedImport {
        val text = rawText.removePrefix("\uFEFF").let {
            if (it.startsWith("\uFEFF")) it.substring(1) else it
        }
        if (text.isBlank()) return ParsedImport(emptyList(), 0, TransferFormat.CSV)

        val lines = text.lineSequence().toList()
        val delimiter = sniffDelimiter(lines)
        val headerIndex = lines.indexOfFirst { it.isNotBlank() }
        if (headerIndex < 0) return ParsedImport(emptyList(), 0, TransferFormat.CSV)

        val headerCells = parseCsvLine(lines[headerIndex], delimiter)
            .map { normalizeHeader(it) }
        val detectedIndex = buildColumnIndex(headerCells)
        // A first line is only a header when it actually names columns:
        // at least two alias hits, or a single-cell file whose only cell is
        // an alias. Data rows that merely contain words like "album" have
        // many cells and few alias hits, so they stay data.
        val aliasHits = headerCells.count { headerAliases.containsKey(it) }
        val hasHeader = detectedIndex.isNotEmpty() &&
            (aliasHits >= 2 && aliasHits * 2 >= headerCells.size ||
                (headerCells.size == 1 && aliasHits == 1))
        // Headless foreign files follow the column order of the first data
        // row itself; fall back to our canonical export order so positional
        // files still import instead of producing anonymous tracks.
        val columnIndex = if (hasHeader) detectedIndex else canonicalColumnIndex

        val dataStart = if (hasHeader) headerIndex + 1 else headerIndex
        var skipped = 0

        // location value -> playlist name -> tracks (order-preserving)
        val favorites = mutableListOf<Track>()
        val playlists = LinkedHashMap<String, MutableList<Track>>()

        var lineIndex = dataStart
        while (lineIndex < lines.size) {
            // Support quoted fields spanning physical lines: keep joining
            // while an odd number of unescaped quotes leaves a field open.
            var logical = lines[lineIndex]
            while (hasOpenQuote(logical.trimEnd()) && lineIndex + 1 < lines.size) {
                lineIndex++
                logical += "\n" + lines[lineIndex]
            }
            lineIndex++

            if (logical.isBlank()) continue
            val cells = parseCsvLine(logical, delimiter)
            if (cells.all { it.isBlank() }) continue
            val track = csvRowToTrack(cells, columnIndex) ?: run {
                skipped++
                return@run null
            } ?: continue

            val location = cellValue(cells, columnIndex, CsvColumn.LOCATION).uppercase()
            val playlistName = cellValue(cells, columnIndex, CsvColumn.PLAYLIST_NAME)
            when {
                location == FAVORITES_LOCATION -> {
                    favorites += track
                }
                location == PLAYLIST_LOCATION || playlistName.isNotBlank() -> {
                    val name = playlistName.ifBlank { "Playlist impor" }
                    playlists.getOrPut(name) { mutableListOf() } += track
                }
                else -> favorites += track
            }
        }

        val result = mutableListOf<ImportedPlaylist>()
        if (favorites.isNotEmpty()) {
            result += ImportedPlaylist(name = "Favorit (impor)", tracks = dedupe(favorites))
        }
        playlists.forEach { (name, tracks) ->
            val cleaned = dedupe(tracks)
            if (cleaned.isNotEmpty()) result += ImportedPlaylist(name = name, tracks = cleaned)
        }
        return ParsedImport(result, skipped, TransferFormat.CSV)
    }

    private fun csvRowToTrack(
        cells: List<String>,
        columnIndex: Map<CsvColumn, Int>,
    ): Track? {
        fun value(column: CsvColumn): String =
            columnIndex[column]?.let { cells.getOrElse(it) { "" } }.orEmpty().trim()

        var videoId = value(CsvColumn.VIDEO_ID)
        if (videoId.isBlank()) {
            videoId = extractVideoId(value(CsvColumn.PATH)).orEmpty()
        }
        if (videoId.isBlank() || !isPlausibleVideoId(videoId)) return null

        val title = value(CsvColumn.TITLE).ifBlank { "Tanpa judul" }
        val artist = value(CsvColumn.ARTIST).ifBlank { "Artis tidak dikenal" }
        return Track(
            id = videoId,
            title = title,
            artist = artist,
            artistId = value(CsvColumn.ARTIST_ID).takeIf { it.isNotBlank() },
            album = value(CsvColumn.ALBUM).takeIf { it.isNotBlank() },
            albumId = value(CsvColumn.ALBUM_ID).takeIf { it.isNotBlank() },
            artworkUrl = value(CsvColumn.ARTWORK_URL).takeIf { it.isNotBlank() },
            durationSeconds = parseDurationSeconds(value(CsvColumn.DURATION)),
            explicit = value(CsvColumn.EXPLICIT).equals("true", ignoreCase = true) ||
                value(CsvColumn.EXPLICIT) == "1",
        )
    }

    private fun cellValue(
        cells: List<String>,
        columnIndex: Map<CsvColumn, Int>,
        column: CsvColumn,
    ): String = columnIndex[column]?.let { cells.getOrElse(it) { "" } }.orEmpty().trim()

    // -- Import: M3U8 --------------------------------------------------------

    fun parseM3u(rawText: String, fallbackName: String = "Playlist impor"): ParsedImport {
        val text = rawText.removePrefix("\uFEFF")
        var playlistName: String? = null
        var skipped = 0
        val tracks = mutableListOf<Track>()

        var pendingTitle: String? = null
        var pendingDuration: Int? = null
        var pendingMeta: Map<String, String> = emptyMap()

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> Unit
                line.startsWith(TAMAMUSIC_MARKER_PREFIX, ignoreCase = true) -> {
                    // Marker lines in our export sit between #EXTINF and the
                    // URL line. A marker before any EXTINF is the playlist
                    // header and only carries the name.
                    val pairs = parseMarkerPairs(line.substring(TAMAMUSIC_MARKER_PREFIX.length))
                    if (pendingTitle == null && tracks.isEmpty()) {
                        pairs["name"]?.let { percentDecode(it) }?.takeIf { it.isNotBlank() }
                            ?.let { playlistName = it }
                    } else {
                        pendingMeta = pairs
                    }
                }
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val comma = line.indexOf(',')
                    // "#EXTINF" is 7 chars; the ':' separator sits at index 7.
                    val durationPart = if (comma > 7) line.substring(8, comma) else ""
                    pendingDuration = durationPart.trim().toIntOrNull()?.takeIf { it > 0 }
                    pendingTitle = if (comma >= 0) line.substring(comma + 1).trim() else null
                }
                line.startsWith("#") -> Unit // other directives ignored
                line.isEmpty() -> Unit
                else -> {
                    val videoId = extractVideoId(line)
                    if (videoId == null) {
                        skipped++
                    } else {
                        val (splitTitle, splitArtist) = splitTitleArtist(
                            pendingTitle,
                            hasTamaMetadata = pendingMeta.isNotEmpty(),
                            artistKnown = false,
                        )
                        val markerArtist = pendingMeta["artist"]?.let { percentDecode(it) }
                        val markerTitle = pendingMeta["title"]?.let { percentDecode(it) }
                        // Our own export writes "Title - Artist" in #EXTINF
                        // and also stores the artist in the marker; the
                        // marker wins and the label's title half is kept.
                        // The marker title also preserves characters the
                        // display line cannot (newlines).
                        val resolvedTitle = markerTitle ?: when {
                            markerArtist != null -> {
                                val label = pendingTitle.orEmpty().trim()
                                val suffix = " - $markerArtist"
                                if (label.endsWith(suffix)) {
                                    label.dropLast(suffix.length).trim()
                                } else {
                                    label
                                }
                            }
                            pendingMeta.isNotEmpty() -> pendingTitle?.trim().orEmpty()
                            else -> splitTitle
                        }
                        val resolvedArtist = markerArtist ?: splitArtist
                        tracks += Track(
                            id = videoId,
                            title = resolvedTitle.ifBlank { "Tanpa judul" },
                            artist = resolvedArtist.ifBlank { "Artis tidak dikenal" },
                            artistId = pendingMeta["artistId"]?.let { percentDecode(it) },
                            album = pendingMeta["album"]?.let { percentDecode(it) },
                            albumId = pendingMeta["albumId"]?.let { percentDecode(it) },
                            artworkUrl = pendingMeta["artworkUrl"]?.let { percentDecode(it) },
                            durationSeconds = pendingMeta["duration"]?.toIntOrNull()
                                ?: pendingDuration,
                            explicit = pendingMeta["explicit"].equals("true", ignoreCase = true),
                        )
                    }
                    pendingTitle = null
                    pendingDuration = null
                    pendingMeta = emptyMap()
                }
            }
        }

        val cleaned = dedupe(tracks)
        val playlists = if (cleaned.isEmpty()) {
            emptyList()
        } else {
            listOf(ImportedPlaylist(name = playlistName ?: fallbackName, tracks = cleaned))
        }
        return ParsedImport(playlists, skipped, TransferFormat.M3U)
    }

    // -- Shared helpers ------------------------------------------------------

    fun uniquePlaylistName(desired: String, existing: Collection<String>): String {
        val base = desired.trim().ifBlank { "Playlist impor" }
        if (existing.none { it.equals(base, ignoreCase = true) }) return base
        var suffix = 2
        while (true) {
            val candidate = "$base ($suffix)"
            if (existing.none { it.equals(candidate, ignoreCase = true) }) return candidate
            suffix++
        }
    }

    /**
     * Artwork for a track that has none anywhere yet: the standard YouTube
     * thumbnail URL for its videoId. Reliable for public videos and far
     * cheaper than a search; only used as a last resort at import time.
     */
    fun thumbnailUrlFor(videoId: String): String? =
        videoId.takeIf { isPlausibleVideoId(it) }
            ?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }

    /** True for artwork URLs minted by [thumbnailUrlFor]. Real album
     *  artwork from the app always outranks these placeholders. */
    fun isThumbnailFallback(url: String?): Boolean =
        url != null && url.contains("i.ytimg.com/vi/") && url.endsWith("hqdefault.jpg")

    /** Sanitizes a name for use as a file name (no path separators). */
    fun safeFileName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .replace(Regex("\\s+"), " ")
            .replace(Regex("^[_\\s.]+"), "")
            .replace(Regex("[_\\s.]+$"), "")
            .trim()
        return cleaned.ifBlank { "playlist" }
    }

    fun decodeBytes(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, charset("UTF-16LE"))
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, charset("UTF-16BE"))
        }
        val utf8 = String(bytes, Charsets.UTF_8)
        // Heuristic: heavy replacement-char damage means the file was
        // actually legacy Windows encoding; re-decode losslessly.
        val replacements = utf8.count { it == '\uFFFD' }
        return if (replacements > bytes.size / 200 && replacements > 3) {
            String(bytes, charset("windows-1252"))
        } else {
            utf8
        }
    }

    private fun dedupe(tracks: List<Track>): List<Track> = tracks.distinctBy { it.id }

    private fun splitTitleArtist(raw: String?): Pair<String, String> =
        splitTitleArtist(raw, hasTamaMetadata = false, artistKnown = false)

    private fun splitTitleArtist(
        raw: String?,
        hasTamaMetadata: Boolean,
        artistKnown: Boolean,
    ): Pair<String, String> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return "" to ""
        if (artistKnown) {
            // Metadata already carries the artist; the whole label is title.
            return text to ""
        }
        val separator = text.indexOf(" - ")
        if (separator <= 0) return text to ""
        val left = text.substring(0, separator).trim()
        val right = text.substring(separator + 3).trim()
        // TamaMusic's own export writes "Title - Artist" and repeats the
        // artist in metadata; foreign files more often write
        // "Artist - Title". Without metadata we follow the foreign
        // convention, which is also what media players display.
        return if (hasTamaMetadata) left to right else right to left
    }

    internal fun extractVideoId(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (isPlausibleVideoId(text)) return text
        // watch?v=..., youtu.be/..., music.youtube.com/watch?v=..., /shorts/...
        val markers = listOf("watch?v=", "v=", "youtu.be/", "/shorts/", "/embed/")
        for (marker in markers) {
            val index = text.indexOf(marker, ignoreCase = true)
            if (index >= 0) {
                val candidate = text.substring(index + marker.length)
                    .takeWhile { it.isLetterOrDigit() || it == '_' || it == '-' }
                if (isPlausibleVideoId(candidate)) return candidate
            }
        }
        return null
    }

    private fun isPlausibleVideoId(value: String): Boolean =
        value.length in 6..20 && value.all { it.isLetterOrDigit() || it == '_' || it == '-' }

    private fun parseDurationSeconds(raw: String): Int? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        text.toIntOrNull()?.let { return it.takeIf { seconds -> seconds > 0 } }
        // "3:45" or "1:02:30" clock format from foreign spreadsheets.
        val parts = text.split(":")
        if (parts.size in 2..3 && parts.all { it.toIntOrNull() != null }) {
            val seconds = parts.fold(0) { acc, part -> acc * 60 + part.toInt() }
            return seconds.takeIf { it > 0 }
        }
        return null
    }

    private fun parseMarkerPairs(body: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        body.split(";").forEach { part ->
            val equals = part.indexOf('=')
            if (equals > 0) {
                result[part.substring(0, equals).trim()] = part.substring(equals + 1).trim()
            }
        }
        return result
    }

    private fun percentEncode(value: String): String =
        value.map { ch ->
            when (ch) {
                ';', '=', '#', '%', '+', '\n', '\r' ->
                    "%" + ch.code.toString(16).uppercase().padStart(2, '0')

                else -> ch.toString()
            }
        }.joinToString("")

    // Manual %XX decoding: URLDecoder would also turn '+' into a space, which
    // corrupts values containing a literal plus (encode escapes it as %2B).
    // Literal runs are encoded whole so surrogate pairs (emoji) survive.
    private fun percentDecode(value: String): String {
        if (!value.contains('%')) return value
        val bytes = mutableListOf<Byte>()
        var literalStart = 0
        var i = 0
        fun flushLiteral(end: Int) {
            if (end > literalStart) {
                bytes += value.substring(literalStart, end).toByteArray(Charsets.UTF_8).toList()
            }
        }
        while (i < value.length) {
            val ch = value[i]
            val byteValue = if (ch == '%' && i + 2 < value.length) {
                value.substring(i + 1, i + 3).toIntOrNull(16)
            } else {
                null
            }
            if (byteValue != null) {
                flushLiteral(i)
                bytes += byteValue.toByte()
                i += 3
                literalStart = i
            } else {
                i++
            }
        }
        flushLiteral(value.length)
        return runCatching { String(bytes.toByteArray(), Charsets.UTF_8) }.getOrDefault(value)
    }

    // -- CSV primitives -------------------------------------------------------

    internal fun csvRow(fields: List<String>): String =
        fields.joinToString(",") { field ->
            if (field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
                "\"" + field.replace("\"", "\"\"") + "\""
            } else {
                field
            }
        }

    /** Single logical CSV line parser (handles quoted fields and "" escapes).
     *  A quote only opens a quoted field at the very start of a field;
     *  quotes inside an unquoted value are literal text. */
    internal fun parseCsvLine(line: String, delimiter: Char): List<String> {
        val fields = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var fieldStarted = false
        var index = 0
        while (index < line.length) {
            val ch = line[index]
            when {
                inQuotes && ch == '"' && line.getOrNull(index + 1) == '"' -> {
                    current.append('"')
                    index++
                }
                ch == '"' && !fieldStarted && !inQuotes -> {
                    inQuotes = true
                    fieldStarted = true
                }
                ch == '"' && inQuotes -> inQuotes = false
                ch == delimiter && !inQuotes -> {
                    fields += current.toString()
                    current.clear()
                    fieldStarted = false
                }
                else -> {
                    current.append(ch)
                    if (ch != ' ') fieldStarted = true
                }
            }
            index++
        }
        fields += current.toString()
        return fields
    }

    private fun sniffDelimiter(firstLine: String): Char =
        sniffDelimiter(listOf(firstLine))

    /** Scores delimiters over the first few non-blank lines: a header like
     *  "Track Name;Artist Name(s)" must beat commas that only appear inside
     *  quoted data fields of later rows. */
    private fun sniffDelimiter(lines: List<String>): Char {
        val sample = lines.filter { it.isNotBlank() }.take(5)
        if (sample.isEmpty()) return ','
        val candidates = listOf(',', ';', '\t', '|')
        return candidates.maxByOrNull { delimiter ->
            sample.sumOf { countDelimiterOutsideQuotes(it, delimiter) }
        } ?: ','
    }

    /** True when quote state is still open at end of line ("" escapes aside). */
    private fun hasOpenQuote(line: String): Boolean {
        var inQuotes = false
        var index = 0
        while (index < line.length) {
            if (line[index] == '"') {
                if (inQuotes && line.getOrNull(index + 1) == '"') index++ else inQuotes = !inQuotes
            }
            index++
        }
        return inQuotes
    }

    private fun countDelimiterOutsideQuotes(line: String, delimiter: Char): Int {
        var inQuotes = false
        var count = 0
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == delimiter && !inQuotes -> count++
            }
        }
        return count
    }

    private enum class CsvColumn {
        VIDEO_ID, URL, TITLE, ARTIST, ARTIST_ID, ALBUM, ALBUM_ID,
        DURATION, ARTWORK_URL, PLAYLIST_NAME, LOCATION, EXPLICIT, PATH,
    }

    /** Column order of our own CSV export, used for headless foreign files. */
    private val canonicalColumnIndex: Map<CsvColumn, Int> = mapOf(
        CsvColumn.VIDEO_ID to 0,
        CsvColumn.TITLE to 1,
        CsvColumn.ARTIST to 2,
        CsvColumn.ALBUM to 3,
        CsvColumn.DURATION to 4,
        CsvColumn.ARTWORK_URL to 5,
        CsvColumn.PLAYLIST_NAME to 7,
        CsvColumn.LOCATION to 8,
    )

    private val headerAliases: Map<String, CsvColumn> = mapOf(
        "videoid" to CsvColumn.VIDEO_ID,
        "video_id" to CsvColumn.VIDEO_ID,
        "id" to CsvColumn.VIDEO_ID,
        "url" to CsvColumn.PATH,
        "link" to CsvColumn.PATH,
        "tautan" to CsvColumn.PATH,
        "path" to CsvColumn.PATH,
        "lokasi_file" to CsvColumn.PATH,
        "filepath" to CsvColumn.PATH,
        "judul" to CsvColumn.TITLE,
        "title" to CsvColumn.TITLE,
        "track_name" to CsvColumn.TITLE,
        "track_title" to CsvColumn.TITLE,
        "track" to CsvColumn.TITLE,
        "lagu" to CsvColumn.TITLE,
        "song" to CsvColumn.TITLE,
        "name" to CsvColumn.TITLE,
        "nama_lagu" to CsvColumn.TITLE,
        "artis" to CsvColumn.ARTIST,
        "artist" to CsvColumn.ARTIST,
        "artist_name" to CsvColumn.ARTIST,
        "artist_names" to CsvColumn.ARTIST,
        "penyanyi" to CsvColumn.ARTIST,
        "artistid" to CsvColumn.ARTIST_ID,
        "artist_id" to CsvColumn.ARTIST_ID,
        "album" to CsvColumn.ALBUM,
        "albumid" to CsvColumn.ALBUM_ID,
        "album_id" to CsvColumn.ALBUM_ID,
        "durasi" to CsvColumn.DURATION,
        "durasidetik" to CsvColumn.DURATION,
        "duration" to CsvColumn.DURATION,
        "durationseconds" to CsvColumn.DURATION,
        "artworkurl" to CsvColumn.ARTWORK_URL,
        "artwork_url" to CsvColumn.ARTWORK_URL,
        "thumbnail" to CsvColumn.ARTWORK_URL,
        "playlist" to CsvColumn.PLAYLIST_NAME,
        "playlists" to CsvColumn.PLAYLIST_NAME,
        "lokasi" to CsvColumn.LOCATION,
        "location" to CsvColumn.LOCATION,
        "sumber" to CsvColumn.LOCATION,
        "explicit" to CsvColumn.EXPLICIT,
    )

    private fun normalizeHeader(cell: String): String =
        cell.trim()
            .removeSurrounding("\"")
            .lowercase()
            // "Artist Name(s)" is a common foreign header; drop the
            // parenthesized plural so it normalizes to "artist_name".
            .replace("(s)", "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), "_")
            .trim('_')

    private fun buildColumnIndex(headerCells: List<String>): Map<CsvColumn, Int> {
        val index = LinkedHashMap<CsvColumn, Int>()
        headerCells.forEachIndexed { position, cell ->
            headerAliases[cell]?.let { column ->
                if (!index.containsKey(column)) index[column] = position
            }
        }
        // A row is only treated as headed when a title/video column exists;
        // otherwise the first line is data (headless foreign files).
        return if (index.containsKey(CsvColumn.VIDEO_ID) ||
            index.containsKey(CsvColumn.PATH) ||
            index.containsKey(CsvColumn.TITLE)
        ) index else emptyMap()
    }
}
