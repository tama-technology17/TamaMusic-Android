package com.tamamusic.data.local

import android.content.Context
import android.net.Uri
import com.tamamusic.domain.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where confirmed import tracks go. */
sealed interface ImportDestination {
    data class NewPlaylist(val name: String) : ImportDestination
    data class ExistingPlaylist(val playlistId: String) : ImportDestination
    data object Favorites : ImportDestination
}

/** Outcome shown to the user after an import. */
data class ImportSummary(
    val playlistsCreated: Int,
    val tracksImported: Int,
    val skippedRows: Int,
    val format: TransferFormat,
)

/**
 * File-backed entry points for [PlaylistTransferCodec]. Reads/writes go
 * through SAF Uris chosen by the user, so no storage permission is needed.
 * Import always creates new playlists (never merges into existing ones),
 * which keeps a bad file from corrupting the library.
 */
class LibraryTransfer(
    context: Context,
    private val libraryStore: LibraryStore,
    private val trackCacheStore: TrackCacheStore? = null,
) {

    private val appContext = context.applicationContext

    /** Writes the given library subset as one CSV (used by selective export). */
    suspend fun exportCsvTo(uri: Uri, library: LibraryData): Int = withContext(Dispatchers.IO) {
        val text = PlaylistTransferCodec.exportCsv(library)
        writeText(uri, text)
        library.favorites.size + library.playlists.sumOf { it.tracks.size }
    }

    suspend fun exportCsvTo(uri: Uri): Int = exportCsvTo(uri, libraryStore.library())

    suspend fun exportM3uTo(uri: Uri, name: String, tracks: List<Track>) {
        withContext(Dispatchers.IO) {
            writeText(uri, PlaylistTransferCodec.exportM3u(name, tracks))
        }
    }

    private fun writeText(uri: Uri, text: String) {
        appContext.contentResolver.openOutputStream(uri, "wt")?.use { stream ->
            stream.write(text.toByteArray(Charsets.UTF_8))
        } ?: error("Tidak dapat membuka file tujuan.")
    }

    /** Reads and decodes an import file; throws with a clear message on
     *  unreadable, oversized, or empty input instead of crashing. */
    suspend fun readImportText(uri: Uri): String = withContext(Dispatchers.IO) {
        val bytes = appContext.contentResolver.openInputStream(uri)?.use { stream ->
            val buffer = ByteArray(MAX_IMPORT_BYTES + 1)
            var total = 0
            var read: Int
            while (stream.read(buffer, total, buffer.size - total).also { read = it } > 0) {
                total += read
                if (total >= buffer.size) break
            }
            if (total > MAX_IMPORT_BYTES) {
                error("File terlalu besar untuk diimpor (maks 10 MB).")
            }
            buffer.copyOf(total)
        } ?: error("Tidak dapat membaca file.")
        val text = PlaylistTransferCodec.decodeBytes(bytes)
        if (text.isBlank()) error("File kosong atau tidak terbaca.")
        text
    }

    /** Commits preview-selected tracks to [destination]: a new playlist,
     *  an existing playlist, or favorites ([ImportDestination.Favorites]).
     *  Artwork priority: the app's own cache/library artwork always wins;
     *  the YouTube thumbnail URL is only a last resort for tracks nothing
     *  in the app knows yet, and a real cached artwork later replaces it. */
    suspend fun commitImport(
        tracks: List<Track>,
        destination: ImportDestination,
    ): ImportSummary = withContext(Dispatchers.IO) {
        val enriched = tracks.map { track ->
            val fromCache = trackCacheStore?.mergeInto(track) ?: track
            val withArtwork = when {
                !fromCache.artworkUrl.isNullOrBlank() &&
                    !PlaylistTransferCodec.isThumbnailFallback(fromCache.artworkUrl) -> {
                    fromCache
                }
                !track.artworkUrl.isNullOrBlank() &&
                    !PlaylistTransferCodec.isThumbnailFallback(track.artworkUrl) -> {
                    fromCache.copy(artworkUrl = track.artworkUrl)
                }
                else -> fromCache.copy(
                    artworkUrl = PlaylistTransferCodec.thumbnailUrlFor(track.id)
                        ?: fromCache.artworkUrl,
                )
            }
            withArtwork
        }
        runCatching { trackCacheStore?.upsertAll(enriched) }

        var created = 0
        val importedCount: Int
        when (destination) {
            is ImportDestination.NewPlaylist -> {
                val existingNames = libraryStore.library().playlists.map { it.name }
                val uniqueName = PlaylistTransferCodec.uniquePlaylistName(
                    destination.name, existingNames,
                )
                val playlistId = libraryStore.createPlaylist(uniqueName)
                enriched.forEach { libraryStore.addToPlaylist(playlistId, it) }
                created = 1
                importedCount = enriched.size
            }
            is ImportDestination.ExistingPlaylist -> {
                enriched.forEach { libraryStore.addToPlaylist(destination.playlistId, it) }
                importedCount = enriched.size
            }
            ImportDestination.Favorites -> {
                val existing = libraryStore.library().favorites.map { it.id }.toSet()
                enriched.filter { it.id !in existing }.forEach { track ->
                    libraryStore.toggleFavorite(track)
                }
                importedCount = enriched.count { it.id !in existing }
            }
        }

        ImportSummary(
            playlistsCreated = created,
            tracksImported = importedCount,
            skippedRows = 0,
            format = TransferFormat.CSV,
        )
    }

    suspend fun importFrom(uri: Uri): ImportSummary = withContext(Dispatchers.IO) {
        val parsed = PlaylistTransferCodec.parseImport(readImportText(uri))
        var created = 0
        var importedTracks = 0
        val usedNames = libraryStore.library().playlists.map { it.name }.toMutableList()
        parsed.playlists.forEach { playlist ->
            if (playlist.tracks.isEmpty()) return@forEach
            val uniqueName = PlaylistTransferCodec.uniquePlaylistName(playlist.name, usedNames)
            usedNames += uniqueName
            val summary = commitImport(
                playlist.tracks,
                ImportDestination.NewPlaylist(uniqueName),
            )
            created += summary.playlistsCreated
            importedTracks += summary.tracksImported
        }
        ImportSummary(
            playlistsCreated = created,
            tracksImported = importedTracks,
            skippedRows = parsed.skippedRows,
            format = parsed.format,
        )
    }

    companion object {
        const val MAX_IMPORT_BYTES = 10 * 1024 * 1024
    }
}
