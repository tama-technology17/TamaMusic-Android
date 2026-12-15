package com.tamamusic.data.local

import com.tamamusic.domain.model.AppResult
import com.tamamusic.domain.model.LyricsValidator
import com.tamamusic.domain.model.Track
import com.tamamusic.data.repository.MusicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** How an imported row was resolved to a playable track. The videoId in the
 *  file is only a lookup key: the track (and its artwork) always comes from
 *  the app — cache, library, or an InnerTubeX search — never invented. */
enum class ImportMatchKind {
    /** The same videoId was found in the app's track cache, fully enriched. */
    BY_CACHE,

    /** The same videoId was found in library/favorites by id. */
    BY_LIBRARY_ID,

    /** Matched an existing library/favorite entry by title + artist. */
    BY_LIBRARY,

    /** Matched through an InnerTubeX search. */
    BY_SEARCH,

    /** Nothing matched in the app; [ImportPreviewRow.track] is the row
     *  snapshot (artwork may still be filled from the file itself). */
    NOT_FOUND,
}

data class ImportPreviewRow(
    val source: ImportedRow,
    val kind: ImportMatchKind,
    /** Resolved track when found; the row's own snapshot otherwise. */
    val track: Track,
    /** True when this videoId already appeared earlier in the file. */
    val duplicateInFile: Boolean,
) {
    val isFound: Boolean get() = kind != ImportMatchKind.NOT_FOUND
}

/** One matching progress report: which row is being looked up right now. */
data class ImportMatchProgress(
    val index: Int,
    val total: Int,
    val title: String,
    val artist: String,
)

/**
 * Resolves raw imported rows to the same songs inside the app, in order:
 * app track cache by videoId → library/favorites by videoId → library by
 * title+artist → InnerTubeX search. The file's videoId is a lookup key,
 * never a shortcut: artwork and metadata always come from the app when a
 * match exists. Runs sequentially so progress can name the current song;
 * search results are cached per normalized query within one run.
 * Cancellation is honoured between rows.
 */
class ImportMatcher(
    private val repository: MusicRepository,
    private val trackCacheStore: TrackCacheStore? = null,
) {

    // NOTE: trackCacheStore may be null in previews/tests; cache lookups
    // then simply miss and matching falls through to library/search.

    suspend fun matchAll(
        rows: List<ImportedRow>,
        libraryTracks: List<Track>,
        onProgress: (ImportMatchProgress) -> Unit = {},
    ): List<ImportPreviewRow> {
        val byId: Map<String, Track> = libraryTracks.associateBy { it.id }
        val searchCache = mutableMapOf<String, Track?>()
        val seenIds = mutableSetOf<String>()
        val result = ArrayList<ImportPreviewRow>(rows.size)

        rows.forEachIndexed { index, row ->
            currentCoroutineContext().ensureActive()
            onProgress(
                ImportMatchProgress(
                    index = index,
                    total = rows.size,
                    title = row.title,
                    artist = row.artist,
                ),
            )
            val preview = matchRow(row, byId, searchCache, seenIds)
            result += preview
        }
        return result
    }

    private suspend fun matchRow(
        row: ImportedRow,
        byId: Map<String, Track>,
        searchCache: MutableMap<String, Track?>,
        seenIds: MutableSet<String>,
    ): ImportPreviewRow {
        fun snapshot(): Track = Track(
            id = row.videoId ?: "",
            title = row.title.ifBlank { "Tanpa judul" },
            artist = row.artist.ifBlank { "Artis tidak dikenal" },
            artistId = row.artistId,
            album = row.album,
            albumId = row.albumId,
            artworkUrl = row.artworkUrl,
            durationSeconds = row.durationSeconds,
            explicit = row.explicit,
        )

        fun duplicate(track: Track): Boolean = !seenIds.add(track.id)

        val fileVideoId = row.videoId?.takeIf { it.isNotBlank() }
            ?: PlaylistTransferCodec.extractVideoId(row.path.orEmpty())

        // 1) The file's videoId is a key into the app: cache first, then
        // library/favorites by id. Both carry the app's own metadata and
        // artwork — the snapshot from the file is never preferred over them.
        if (fileVideoId != null) {
            trackCacheStore?.getTrack(fileVideoId)?.let { cached ->
                val track = cached.copy(
                    title = cached.title.takeIf { it.isNotBlank() } ?: snapshot().title,
                )
                return ImportPreviewRow(row, ImportMatchKind.BY_CACHE, track, duplicate(track))
            }
            byId[fileVideoId]?.let { known ->
                val track = trackCacheStore?.mergeInto(known) ?: known
                return ImportPreviewRow(row, ImportMatchKind.BY_LIBRARY_ID, track, duplicate(track))
            }
        }

        // 2) exact-ish title + artist match inside the existing library.
        val fromLibrary = libraryTracksFirstMatch(row, byId.values)
        if (fromLibrary != null) {
            val track = trackCacheStore?.mergeInto(fromLibrary) ?: fromLibrary
            return ImportPreviewRow(row, ImportMatchKind.BY_LIBRARY, track, duplicate(track))
        }

        // 3) InnerTubeX search (cached per normalized query pair).
        val query = listOf(row.title, row.artist).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isNotBlank()) {
            val cacheKey = "${LyricsValidator.normalizeTitle(row.title)}|" +
                LyricsValidator.normalizeArtist(row.artist)
            val found = if (cacheKey in searchCache) {
                searchCache[cacheKey]
            } else {
                val resolved = try {
                    when (val result = repository.searchSongs(query)) {
                        is AppResult.Success -> result.value.firstOrNull { candidate ->
                            LyricsValidator.metadataMatches(
                                candidateTitle = candidate.title,
                                candidateArtist = candidate.artist,
                                candidateDurationSeconds = candidate.durationSeconds?.toDouble() ?: 0.0,
                                request = row.toLyricsRequest(),
                            )
                        }
                        is AppResult.Failure -> null
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    null
                }
                searchCache[cacheKey] = resolved
                resolved
            }
            if (found != null) {
                return ImportPreviewRow(row, ImportMatchKind.BY_SEARCH, found, duplicate(found))
            }
        }

        return ImportPreviewRow(row, ImportMatchKind.NOT_FOUND, snapshot(), duplicateInFile = false)
    }

    private fun ImportedRow.toLyricsRequest() = com.tamamusic.domain.model.LyricsRequest(
        trackId = videoId.orEmpty(),
        title = title,
        artist = artist,
        album = album,
        durationMs = (durationSeconds ?: 0) * 1_000L,
    )

    private fun libraryTracksFirstMatch(row: ImportedRow, candidates: Collection<Track>): Track? {
        // Title-only rows require an exact normalized title hit; rows with
        // an artist additionally require the artist to match.
        return candidates.firstOrNull { candidate ->
            LyricsValidator.titlesMatch(candidate.title, row.title) &&
                (row.artist.isBlank() ||
                    LyricsValidator.artistsMatch(candidate.artist, row.artist))
        }
    }
}
