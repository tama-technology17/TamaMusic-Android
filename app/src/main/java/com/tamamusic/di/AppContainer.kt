package com.tamamusic.di

import android.content.Context
import androidx.media3.common.util.UnstableApi
import com.tamamusic.data.local.HomeCacheStore
import com.tamamusic.data.local.LibraryStore
import com.tamamusic.data.local.ListeningHistoryStore
import com.tamamusic.data.local.LyricsStore
import com.tamamusic.data.local.PreferencesStore
import com.tamamusic.data.lyrics.LyricsManager
import com.tamamusic.data.lyrics.LyricsProviders
import com.tamamusic.data.remote.InnerTubeClient
import com.tamamusic.data.remote.InnerTubeStreamProvider
import com.tamamusic.data.remote.StreamProvider
import com.tamamusic.data.repository.InnerTubeMusicRepository
import com.tamamusic.data.repository.MusicRepository
import com.tamamusic.player.PlayerManager

/**
 * Minimal manual dependency container. One instance lives in the Application.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class AppContainer(context: Context) {
    val innerTubeClient: InnerTubeClient = InnerTubeClient()
    val streamProvider: StreamProvider = InnerTubeStreamProvider(innerTubeClient)
    val listeningHistoryStore: ListeningHistoryStore = ListeningHistoryStore(context)
    val libraryStore: LibraryStore = LibraryStore(context)
    val preferencesStore: PreferencesStore = PreferencesStore(context)
    val homeCacheStore: HomeCacheStore = HomeCacheStore(context)
    val lyricsStore: LyricsStore = LyricsStore(context)
    val lyricsManager: LyricsManager = LyricsManager(
        providers = LyricsProviders(
            httpClient = innerTubeClient.httpClient,
            innerTubeClient = innerTubeClient,
            clientIdProvider = { lyricsStore.clientId() },
        ),
        store = lyricsStore,
    )
    val musicRepository: MusicRepository = InnerTubeMusicRepository(
        client = innerTubeClient,
        historyStore = listeningHistoryStore,
        preferencesStore = preferencesStore,
        homeCacheStore = homeCacheStore,
    )
    val playerManager: PlayerManager = PlayerManager(context, listeningHistoryStore)
}
