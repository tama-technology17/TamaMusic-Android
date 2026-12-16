package com.tamamusic.ui.settings

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import android.net.Uri
import com.tamamusic.data.download.OfflineStore
import com.tamamusic.data.local.DetailCacheStore
import com.tamamusic.data.local.HomeCacheStore
import com.tamamusic.data.local.ImportDestination
import com.tamamusic.data.local.ImportMatcher
import com.tamamusic.data.local.ImportPreviewRow
import com.tamamusic.data.local.ImportSummary
import com.tamamusic.data.local.LibraryData
import com.tamamusic.data.local.LibraryTransfer
import com.tamamusic.data.local.PlaylistTransferCodec
import com.tamamusic.domain.model.Track
import com.tamamusic.data.local.ListeningHistoryStore
import com.tamamusic.data.local.ListeningStatsStore
import com.tamamusic.data.local.LyricsBackgroundBlur
import com.tamamusic.data.local.LyricsPreferences
import com.tamamusic.data.local.LyricsStore
import com.tamamusic.data.local.PreferencesStore
import com.tamamusic.data.local.SearchCacheStore
import com.tamamusic.data.local.TrackCacheStore
import com.tamamusic.player.AudioCacheHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One finished transfer operation, rendered as a status line in Settings. */
sealed interface TransferStatus {
    data class Exported(val tracks: Int) : TransferStatus
    data class Imported(val summary: ImportSummary) : TransferStatus
    data class Failed(val message: String) : TransferStatus
}

/** Snapshot of on-disk cache usage shown in Settings. */
data class CacheStats(
    val imageBytes: Long = 0L,
    val lyricsBytes: Long = 0L,
    val lyricsCount: Int = 0,
    val metadataBytes: Long = 0L,
    val metadataCount: Int = 0,
    val audioBytes: Long = 0L,
    val audioMaxBytes: Long = 0L,
    val downloadsBytes: Long = 0L,
    val downloadsCount: Int = 0,
)

class SettingsViewModel(
    private val preferencesStore: PreferencesStore,
    private val libraryTransfer: LibraryTransfer,
    private val historyStore: ListeningHistoryStore,
    private val statsStore: ListeningStatsStore,
    private val lyricsStore: LyricsStore,
    private val trackCacheStore: TrackCacheStore,
    private val searchCacheStore: SearchCacheStore,
    private val detailCacheStore: DetailCacheStore,
    private val homeCacheStore: HomeCacheStore,
    private val audioCacheHolder: AudioCacheHolder,
    private val imageCacheSizeBytes: suspend () -> Long,
    private val clearImageCacheOp: suspend () -> Unit,
    private val offlineStore: OfflineStore? = null,
) : ViewModel() {

    val personalizationEnabled: StateFlow<Boolean> = preferencesStore.personalizationFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = true,
    )

    val preferOriginals: StateFlow<Boolean> = preferencesStore.preferOriginalsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = true,
    )

    val explorationLevel: StateFlow<Float> = preferencesStore.explorationFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = 0.3f,
    )

    val recentSearches: StateFlow<List<String>> = preferencesStore.recentSearchesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList(),
    )

    val lyricsPreferences: StateFlow<LyricsPreferences> = lyricsStore.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LyricsPreferences(),
    )

    val audioCacheEnabled: StateFlow<Boolean> = preferencesStore.audioCacheEnabledFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = true,
    )

    val audioCacheMaxBytes: StateFlow<Long> = preferencesStore.audioCacheMaxBytesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = com.tamamusic.data.local.AudioCacheSize.MB_256.bytes,
    )

    val lyricsPrefetchEnabled: StateFlow<Boolean> = preferencesStore.lyricsPrefetchFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = true,
    )

    private val _cacheStats = MutableStateFlow(CacheStats())
    val cacheStats: StateFlow<CacheStats> = _cacheStats.asStateFlow()

    private val _transferStatus = MutableStateFlow<TransferStatus?>(null)
    val transferStatus: StateFlow<TransferStatus?> = _transferStatus.asStateFlow()

    private val _transferBusy = MutableStateFlow(false)
    val transferBusy: StateFlow<Boolean> = _transferBusy.asStateFlow()

    // Transient transfer state lives here so rotation (which recreates the
    // composition but not the ViewModel) cannot silently drop a pending SAF
    // picker operation or cancel import matching mid-run.
    val pendingCsvLibraryState = mutableStateOf<LibraryData?>(null)
    val pendingExportState = mutableStateOf<PendingExport?>(null)
    val m3uExportQueueState = mutableStateOf<List<Pair<String, List<Track>>>>(emptyList())
    val m3uExportIndexState = mutableStateOf(0)
    val importPreviewState = mutableStateOf<List<ImportPreviewRow>>(emptyList())
    val importMatchingState = mutableStateOf(false)
    val importDoneState = mutableStateOf(0)
    val importTotalState = mutableStateOf(0)
    val importMatchingTitleState = mutableStateOf("")
    val importMatchingArtistState = mutableStateOf("")
    val importDefaultNameState = mutableStateOf("Playlist impor")
    val importJobState = mutableStateOf<Job?>(null)

    init {
        refreshCacheStats()
    }

    fun setPersonalizationEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setPersonalizationEnabled(enabled) }
    }

    fun setPreferOriginals(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setPreferOriginals(enabled) }
    }

    fun setExplorationLevel(level: Float) {
        viewModelScope.launch { preferencesStore.setExplorationLevel(level) }
    }

    fun exportCsvTo(uri: Uri, library: LibraryData) {
        if (_transferBusy.value) return
        _transferBusy.value = true
        viewModelScope.launch {
            _transferStatus.value = runCatching {
                TransferStatus.Exported(libraryTransfer.exportCsvTo(uri, library))
            }.getOrElse { error -> TransferStatus.Failed(error.message ?: "Ekspor gagal.") }
            _transferBusy.value = false
        }
    }

    fun exportM3uTo(uri: Uri, name: String, tracks: List<Track>) {
        if (_transferBusy.value) return
        _transferBusy.value = true
        viewModelScope.launch {
            _transferStatus.value = runCatching {
                libraryTransfer.exportM3uTo(uri, name, tracks)
                TransferStatus.Exported(tracks.size)
            }.getOrElse { error -> TransferStatus.Failed(error.message ?: "Ekspor gagal.") }
            _transferBusy.value = false
        }
    }

    fun importFrom(uri: Uri) {
        if (_transferBusy.value) return
        _transferBusy.value = true
        viewModelScope.launch {
            _transferStatus.value = runCatching {
                TransferStatus.Imported(libraryTransfer.importFrom(uri))
            }.getOrElse { error -> TransferStatus.Failed(error.message ?: "Impor gagal.") }
            _transferBusy.value = false
        }
    }

    /** Reads an import file into raw rows for the preview sheet. */
    suspend fun readImportRows(uri: Uri): Pair<List<com.tamamusic.data.local.ImportedRow>, com.tamamusic.data.local.TransferFormat> =
        withContext(Dispatchers.IO) {
            PlaylistTransferCodec.parseRows(libraryTransfer.readImportText(uri))
        }

    /** Commits preview-confirmed tracks to the chosen destination. */
    fun commitImport(tracks: List<Track>, destination: ImportDestination) {
        if (_transferBusy.value) return
        _transferBusy.value = true
        viewModelScope.launch {
            _transferStatus.value = runCatching {
                TransferStatus.Imported(libraryTransfer.commitImport(tracks, destination))
            }.getOrElse { error -> TransferStatus.Failed(error.message ?: "Impor gagal.") }
            _transferBusy.value = false
        }
    }

    /**
     * Runs import matching in the ViewModel scope so rotation cannot cancel
     * it mid-run; progress publishes into the transfer states above.
     */
    @Volatile
    private var importGeneration = 0

    fun startImportMatching(
        rows: List<com.tamamusic.data.local.ImportedRow>,
        libraryTracks: List<Track>,
        matcher: ImportMatcher,
        emptyFileMessage: String,
    ) {
        importJobState.value?.cancel()
        // Superseded jobs must not clobber the new run's state when their
        // cancellation lands after the new job has started.
        val generation = ++importGeneration
        importMatchingState.value = true
        importDoneState.value = 0
        importTotalState.value = rows.size
        importPreviewState.value = emptyList()
        importDefaultNameState.value =
            rows.firstOrNull { !it.sourcePlaylist.isNullOrBlank() }?.sourcePlaylist
                ?: "Playlist impor"
        importJobState.value = viewModelScope.launch {
            try {
                val matched = withContext(Dispatchers.IO) {
                    matcher.matchAll(rows, libraryTracks) { progress ->
                        importDoneState.value = progress.index + 1
                        importMatchingTitleState.value = progress.title
                        importMatchingArtistState.value = progress.artist
                    }
                }
                if (generation != importGeneration) return@launch
                importPreviewState.value = matched
                importMatchingState.value = false
            } catch (cancelled: CancellationException) {
                if (generation == importGeneration) {
                    importMatchingState.value = false
                }
                throw cancelled
            } catch (error: Throwable) {
                if (generation != importGeneration) return@launch
                importMatchingState.value = false
                importPreviewState.value = emptyList()
                importDoneState.value = 0
                failTransfer(error.message?.takeIf { it.isNotBlank() } ?: emptyFileMessage)
            }
        }
    }

    fun clearTransferStatus() {
        _transferStatus.value = null
    }

    fun failTransfer(message: String) {
        _transferStatus.value = TransferStatus.Failed(message)
    }

    fun clearHistory() {
        viewModelScope.launch {
            runCatching { historyStore.clear() }
            runCatching { statsStore.clear() }
        }
    }

    fun clearRecentSearches() {
        viewModelScope.launch { preferencesStore.clearRecentSearches() }
    }

    fun setLyricsBackgroundBlur(blur: LyricsBackgroundBlur) {
        viewModelScope.launch { lyricsStore.setBackgroundBlur(blur) }
    }

    fun setLyricsAutoScroll(enabled: Boolean) {
        viewModelScope.launch { lyricsStore.setAutoScrollEnabled(enabled) }
    }

    fun setLyricsPrefetchEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setLyricsPrefetchEnabled(enabled) }
    }

    fun setAudioCacheEnabled(enabled: Boolean) {
        audioCacheHolder.applyEnabled(enabled)
        viewModelScope.launch { preferencesStore.setAudioCacheEnabled(enabled) }
    }

    fun setAudioCacheSize(bytes: Long) {
        audioCacheHolder.applyMaxBytes(bytes)
        viewModelScope.launch { preferencesStore.setAudioCacheMaxBytes(bytes) }
    }

    fun refreshCacheStats() {
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) {
                val downloads = offlineStore?.entries?.value.orEmpty()
                CacheStats(
                    imageBytes = runCatching { imageCacheSizeBytes() }.getOrDefault(0L),
                    lyricsBytes = runCatching { lyricsStore.cachedBytes() }.getOrDefault(0L),
                    lyricsCount = runCatching { lyricsStore.cachedDocumentCount() }.getOrDefault(0),
                    metadataBytes = runCatching {
                        trackCacheStore.fileBytes() + searchCacheStore.fileBytes() +
                            detailCacheStore.fileBytes()
                    }.getOrDefault(0L),
                    metadataCount = runCatching {
                        trackCacheStore.size() + searchCacheStore.count() + detailCacheStore.count()
                    }.getOrDefault(0),
                    audioBytes = runCatching { audioCacheHolder.cacheSpaceBytes() }.getOrDefault(0L),
                    audioMaxBytes = audioCacheHolder.configuredMaxBytes(),
                    downloadsBytes = downloads.sumOf { it.sizeBytes },
                    downloadsCount = downloads.size,
                )
            }
            _cacheStats.value = stats
        }
    }

    fun clearImageCache() {
        viewModelScope.launch {
            runCatching { clearImageCacheOp() }
            refreshCacheStats()
        }
    }

    fun clearLyricsCache() {
        viewModelScope.launch {
            runCatching { lyricsStore.clearLyricsCache() }
            refreshCacheStats()
        }
    }

    fun clearAudioCache() {
        viewModelScope.launch {
            runCatching { audioCacheHolder.clear() }
            refreshCacheStats()
        }
    }

    fun clearDownloads() {
        viewModelScope.launch {
            runCatching { offlineStore?.clearAll() }
            refreshCacheStats()
        }
    }

    fun clearMetadataCache() {
        viewModelScope.launch {
            clearMetadataNow()
            refreshCacheStats()
        }
    }

    fun clearAllCaches() {
        viewModelScope.launch {
            runCatching { clearImageCacheOp() }
            runCatching { lyricsStore.clearLyricsCache() }
            runCatching { audioCacheHolder.clear() }
            clearMetadataNow()
            refreshCacheStats()
        }
    }

    private suspend fun clearMetadataNow() {
        runCatching { trackCacheStore.clear() }
        runCatching { searchCacheStore.clear() }
        runCatching { detailCacheStore.clear() }
        runCatching { homeCacheStore.clear() }
    }

    companion object {
        fun factory(
            preferencesStore: PreferencesStore,
            libraryTransfer: LibraryTransfer,
            historyStore: ListeningHistoryStore,
            statsStore: ListeningStatsStore,
            lyricsStore: LyricsStore,
            trackCacheStore: TrackCacheStore,
            searchCacheStore: SearchCacheStore,
            detailCacheStore: DetailCacheStore,
            homeCacheStore: HomeCacheStore,
            audioCacheHolder: AudioCacheHolder,
            imageCacheSizeBytes: suspend () -> Long,
            clearImageCacheOp: suspend () -> Unit,
            offlineStore: OfflineStore? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                SettingsViewModel(
                    preferencesStore,
                    libraryTransfer,
                    historyStore,
                    statsStore,
                    lyricsStore,
                    trackCacheStore,
                    searchCacheStore,
                    detailCacheStore,
                    homeCacheStore,
                    audioCacheHolder,
                    imageCacheSizeBytes,
                    clearImageCacheOp,
                    offlineStore,
                ) as T
        }
    }
}
