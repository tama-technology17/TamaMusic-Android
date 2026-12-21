package com.tamamusic.di

import android.content.Context
import androidx.media3.common.util.UnstableApi
import com.tamamusic.data.download.DownloadService
import com.tamamusic.data.image.ImageTextRecognizer
import com.tamamusic.data.image.MlKitImageTextRecognizer
import com.tamamusic.data.download.OfflineStore
import com.tamamusic.data.local.DetailCacheStore
import com.tamamusic.data.local.HiddenArtistsStore
import com.tamamusic.data.local.HomeCacheStore
import com.tamamusic.data.local.LibraryStore
import com.tamamusic.data.local.LibraryTransfer
import com.tamamusic.data.local.ListeningHistoryStore
import com.tamamusic.data.local.ListeningStatsStore
import com.tamamusic.data.local.LyricsStore
import com.tamamusic.data.local.PreferencesStore
import com.tamamusic.data.local.SearchCacheStore
import com.tamamusic.data.local.TrackCacheStore
import com.tamamusic.data.lyrics.LyricsManager
import com.tamamusic.data.lyrics.LyricsProviders
import com.tamamusic.data.remote.InnerTubeClient
import com.tamamusic.data.remote.InnerTubeStreamProvider
import com.tamamusic.data.remote.StreamProvider
import com.tamamusic.data.update.AndroidApkInstaller
import com.tamamusic.data.update.AndroidApkPackageValidator
import com.tamamusic.data.update.AndroidUpdateDownloader
import com.tamamusic.data.update.FileUpdateFileStore
import com.tamamusic.data.update.GitHubLatestReleaseFetcher
import com.tamamusic.data.update.UpdateManager
import com.tamamusic.data.update.UpdateRepository
import com.tamamusic.data.update.installedSignerDigests
import com.tamamusic.data.update.installedVersion
import com.tamamusic.data.repository.InnerTubeMusicRepository
import com.tamamusic.data.repository.MusicRepository
import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.player.AudioCacheHolder
import com.tamamusic.player.PlayerManager
import com.tamamusic.ui.components.ArtworkPrefetcher
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Minimal manual dependency container. One instance lives in the Application.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext
    val innerTubeClient: InnerTubeClient = InnerTubeClient()
    val streamProvider: StreamProvider = InnerTubeStreamProvider(innerTubeClient)
    val listeningHistoryStore: ListeningHistoryStore = ListeningHistoryStore(context)
    val listeningStatsStore: ListeningStatsStore = ListeningStatsStore(context)
    val libraryStore: LibraryStore = LibraryStore(context)
    val trackCacheStore: TrackCacheStore = TrackCacheStore(context)
    val libraryTransfer: LibraryTransfer = LibraryTransfer(context, libraryStore, trackCacheStore)
    val hiddenArtistsStore: HiddenArtistsStore = HiddenArtistsStore(context)
    val preferencesStore: PreferencesStore = PreferencesStore(context)
    val homeCacheStore: HomeCacheStore = HomeCacheStore(context)
    val searchCacheStore: SearchCacheStore = SearchCacheStore(context)
    val detailCacheStore: DetailCacheStore = DetailCacheStore(context)
    val lyricsStore: LyricsStore = LyricsStore(context)
    /** Set in [init]; breaks the LyricsManager <-> OfflineStore cycle. */
    @Volatile
    private var offlineLyricsSource: (suspend (String) -> LyricsDocument?)? = null

    val lyricsManager: LyricsManager = LyricsManager(
        providers = LyricsProviders(
            httpClient = innerTubeClient.httpClient,
            innerTubeClient = innerTubeClient,
            clientIdProvider = { lyricsStore.clientId() },
        ),
        store = lyricsStore,
        offlineLyrics = { trackId -> offlineLyricsSource?.invoke(trackId) },
    )
    val artworkPrefetcher: ArtworkPrefetcher = ArtworkPrefetcher(context)
    val audioCacheHolder: AudioCacheHolder = AudioCacheHolder(context)

    /** Process-lifetime IO scope shared by cache warm-up and offline downloads. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val offlineStore: OfflineStore = OfflineStore(
        context = context,
        streamProvider = streamProvider,
        httpClient = innerTubeClient.httpClient,
        lyricsManager = lyricsManager,
        scope = scope,
        onQueueActiveChanged = { active ->
            // The service observes queueState and stops itself once the queue
            // drains, so only the idle -> active transition needs a start.
            // A background-started process may be denied a foreground service;
            // the queue still runs while the process lives, so don't crash.
            if (active) {
                try {
                    DownloadService.start(context)
                } catch (_: IllegalStateException) {
                    // ForegroundServiceStartNotAllowedException on Android 12+.
                }
            }
        },
    )

    val updateManager: UpdateManager = UpdateManager(
        repository = UpdateRepository(
            fetcher = GitHubLatestReleaseFetcher(innerTubeClient.httpClient),
            packageName = context.packageName,
            installedVersion = { installedVersion(context) },
            installedSignerDigests = { installedSignerDigests(context) },
        ),
        downloader = AndroidUpdateDownloader(context),
        validator = AndroidApkPackageValidator(context),
        installer = AndroidApkInstaller(context),
        store = FileUpdateFileStore(File(context.filesDir, "updates")),
        installedVersion = { installedVersion(context) },
        scope = scope,
    )
    val musicRepository: MusicRepository = InnerTubeMusicRepository(
        client = innerTubeClient,
        historyStore = listeningHistoryStore,
        preferencesStore = preferencesStore,
        homeCacheStore = homeCacheStore,
        trackCacheStore = trackCacheStore,
        searchCacheStore = searchCacheStore,
        detailCacheStore = detailCacheStore,
        hiddenArtistsStore = hiddenArtistsStore,
    )

    /** New instance per image-search ViewModel; closed in onCleared(). */
    fun createImageTextRecognizer(): ImageTextRecognizer =
        MlKitImageTextRecognizer(appContext)

    @Volatile
    var lyricsPrefetchEnabled: Boolean = true
        private set

    val playerManager: PlayerManager = PlayerManager(
        context = context,
        historyStore = listeningHistoryStore,
        statsStore = listeningStatsStore,
        trackCacheStore = trackCacheStore,
        streamPrefetch = { videoId -> streamProvider.prefetch(videoId) },
        artworkPrefetch = { track -> artworkPrefetcher.prefetchTrack(track) },
        lyricsPrefetch = { track -> lyricsManager.prefetch(track) },
        lyricsPrefetchEnabled = { lyricsPrefetchEnabled },
        videoPrefetch = { videoId -> streamProvider.prefetch(videoId, wantVideo = true) },
        preferencesStore = preferencesStore,
    )

    init {
        offlineLyricsSource = offlineStore::lyricsDocument
        // Load file-backed caches off the main thread so first keys/snapshots
        // are answered from memory where possible.
        scope.launch {
            // Fold the pre-existing raw history into the long-range stats
            // buckets before playback can finalize a session in this process.
            runCatching {
                listeningStatsStore.backfillIfNeeded(listeningHistoryStore.events())
            }
        }
        scope.launch {
            runCatching { trackCacheStore.warmUp() }
            runCatching { searchCacheStore.warmUp() }
            runCatching { detailCacheStore.warmUp() }
            runCatching { lyricsStore.warmUp() }
            runCatching { offlineStore.warmUp() }
        }
        updateManager.restorePending()
        scope.launch {
            preferencesStore.audioCacheEnabledFlow.collect { enabled ->
                audioCacheHolder.applyEnabled(enabled)
            }
        }
        scope.launch {
            preferencesStore.audioCacheMaxBytesFlow.collect { bytes ->
                audioCacheHolder.applyMaxBytes(bytes)
            }
        }
        scope.launch {
            preferencesStore.lyricsPrefetchFlow.collect { enabled ->
                lyricsPrefetchEnabled = enabled
            }
        }
    }
}
