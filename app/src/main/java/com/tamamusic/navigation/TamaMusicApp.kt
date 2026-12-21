package com.tamamusic.navigation

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.tamamusic.data.local.LibraryData
import com.tamamusic.di.AppContainer
import com.tamamusic.domain.model.ChartRegion
import com.tamamusic.domain.model.HomeSection
import com.tamamusic.domain.model.HomeSectionLookup
import com.tamamusic.domain.model.SIGNAL_DISLIKE_ARTIST
import com.tamamusic.domain.model.SIGNAL_DISLIKE_TRACK
import com.tamamusic.domain.model.SIGNAL_FAVORITE
import com.tamamusic.domain.model.SIGNAL_PLAYLIST_ADD
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.album.AlbumDetailScreen
import com.tamamusic.ui.artist.ArtistDetailScreen
import com.tamamusic.ui.components.LocalDownloadedIds
import com.tamamusic.ui.components.LocalFavoriteIds
import com.tamamusic.ui.components.LocalTrackActions
import com.tamamusic.ui.components.MiniPlayer
import com.tamamusic.ui.components.TamaBottomBar
import com.tamamusic.ui.components.TrackActions
import com.tamamusic.ui.home.HomeScreen
import com.tamamusic.ui.home.SectionTrackListScreen
import com.tamamusic.ui.imagesearch.ImageSearchScreen
import com.tamamusic.ui.library.CollectionKind
import com.tamamusic.ui.library.CollectionScreen
import com.tamamusic.ui.library.LibraryScreen
import com.tamamusic.ui.library.PlaylistPickerSheet
import com.tamamusic.ui.player.AboutTrackSheet
import com.tamamusic.ui.player.LyricsFullScreen
import com.tamamusic.ui.player.LyricsSettingsSheet
import com.tamamusic.ui.player.rememberSmoothedPlaybackPosition
import com.tamamusic.ui.player.PlayerScreen
import com.tamamusic.ui.player.QueueSheet
import com.tamamusic.ui.search.SearchScreen
import com.tamamusic.ui.settings.SettingsScreen
import com.tamamusic.ui.stats.ListeningStatsScreen
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.TamaMotion
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun TamaMusicApp(container: AppContainer) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: "home"
    val playerManager = container.playerManager
    val playerState by playerManager.state.collectAsStateWithLifecycle()
    // Kept so the mini player can animate out after the queue is cleared.
    var lastMiniState by remember { mutableStateOf(playerState) }
    val libraryState by container.libraryStore.libraryFlow.collectAsStateWithLifecycle(
        initialValue = LibraryData(),
    )
    val favoriteIds = remember(libraryState.favorites) {
        libraryState.favorites.map { it.id }.toSet()
    }
    val downloadedEntries by container.offlineStore.entries.collectAsStateWithLifecycle(emptyList())
    val downloadedIds = remember(downloadedEntries) {
        downloadedEntries.mapTo(HashSet()) { it.track.id }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var playerAboutTrack by remember { mutableStateOf<Track?>(null) }
    var playerLyricsSettingsOpen by remember { mutableStateOf(false) }
    var playlistTrack by remember { mutableStateOf<Track?>(null) }
    var queueOpen by remember { mutableStateOf(false) }
    var lyricsOpen by remember { mutableStateOf(false) }
    // Kept in memory so "Lihat semua" opens the exact section the user tapped
    // without starting playback. Falls back to the home cache after recreation.
    var chartSection by remember { mutableStateOf<HomeSection?>(null) }

    LaunchedEffect(Unit) {
        playerManager.connect()
    }

    LaunchedEffect(playerState.currentTrack) {
        if (playerState.currentTrack == null) {
            playerOpen = false
            queueOpen = false
            lyricsOpen = false
        } else {
            lastMiniState = playerState
        }
    }

    val playerOpenState = rememberUpdatedState(playerOpen)

    LaunchedEffect(playerState.errorMessage) {
        val message = playerState.errorMessage
        if (message != null && !playerOpen) {
            snackbarHostState.showSnackbar(message)
            // Opening the player dismisses the snackbar (effect below); that
            // return must not clear the error the player may still offer to
            // retry. Only dismiss when the player is closed and the message
            // is still the one that was shown.
            if (!playerOpenState.value &&
                playerManager.state.value.errorMessage == message
            ) {
                playerManager.dismissError()
            }
        }
    }

    LaunchedEffect(playerOpen) {
        if (playerOpen) {
            snackbarHostState.currentSnackbarData?.dismiss()
        }
    }

    LaunchedEffect(Unit) {
        container.offlineStore.message.collect { message ->
            if (message == null) return@collect
            // Take the message before showing it so a second one is not lost
            // while the first snackbar is still on screen.
            container.offlineStore.dismissMessage()
            snackbarHostState.showSnackbar(message)
        }
    }

    val toggleFavorite: (Track) -> Unit = { track ->
        scope.launch {
            val isNowFavorite = container.libraryStore.toggleFavorite(track)
            if (isNowFavorite) {
                playerManager.recordFeedback(track, SIGNAL_FAVORITE)
            }
        }
    }

    val trackActions = TrackActions(
        onToggleFavorite = toggleFavorite,
        onAddToPlaylist = { track -> playlistTrack = track },
        onPlayNext = { track -> playerManager.playNext(track) },
        onAddToQueue = { track -> playerManager.addToQueue(track) },
        onDislikeTrack = { track -> playerManager.recordFeedback(track, SIGNAL_DISLIKE_TRACK) },
        onDislikeArtist = { track ->
            scope.launch {
                runCatching { container.hiddenArtistsStore.hide(track) }
                playerManager.recordFeedback(track, SIGNAL_DISLIKE_ARTIST)
            }
        },
        onShare = { track ->
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "https://music.youtube.com/watch?v=${track.id}")
            }
            context.startActivity(Intent.createChooser(intent, null))
        },
        onToggleDownload = { track ->
            if (track.id in downloadedIds) {
                scope.launch { container.offlineStore.remove(track.id) }
            } else {
                container.offlineStore.enqueue(listOf(track))
            }
        },
    )

    val onPlay: (List<Track>, Int, String?) -> Unit = { tracks, startIndex, sourceTag ->
        playerManager.play(tracks, startIndex, sourceTag)
    }

    val playbackPositionState = rememberSmoothedPlaybackPosition(
        positionMs = playerState.positionMs,
        isPlaying = playerState.isPlaying,
        isBuffering = playerState.isBuffering,
        playbackSpeed = playerState.playbackSpeed,
        trackId = playerState.currentTrack?.id,
        durationMs = playerState.durationMs,
    )

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val bottomRoute = when (currentRoute) {
        "library", "favorites", "recent", "mostPlayed", "downloads", "stats", "settings" -> "library"
        "image-search" -> "search"
        else -> when {
            currentRoute.startsWith("playlist/") -> "library"
            currentRoute.startsWith("chart/") -> "home"
            else -> currentRoute
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Ink)) {
        Scaffold(
            containerColor = Ink,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(top = 8.dp),
                ) {
                    AnimatedVisibility(
                        visible = playerState.currentTrack != null,
                        // Height + fade: the panel rises out of the dock and
                        // the dock never jumps when the queue is cleared.
                        enter = expandVertically(
                            animationSpec = tween(
                                TamaMotion.emphasized,
                                easing = TamaMotion.enter,
                            ),
                            expandFrom = Alignment.Bottom,
                        ) + fadeIn(tween(TamaMotion.standard)),
                        exit = shrinkVertically(
                            animationSpec = tween(
                                TamaMotion.standard,
                                easing = TamaMotion.exit,
                            ),
                            shrinkTowards = Alignment.Bottom,
                        ) + fadeOut(tween(TamaMotion.quick)),
                    ) {
                        Column {
                            MiniPlayer(
                                state = if (playerState.currentTrack != null) {
                                    playerState
                                } else {
                                    lastMiniState
                                },
                                onOpen = { playerOpen = true },
                                onTogglePlayPause = playerManager::togglePlayPause,
                                onNext = playerManager::next,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    TamaBottomBar(
                        currentRoute = bottomRoute,
                        onNavigate = navigateToTab,
                    )
                }
            },
        ) { contentPadding ->
            CompositionLocalProvider(
                LocalFavoriteIds provides favoriteIds,
                LocalDownloadedIds provides downloadedIds,
                LocalTrackActions provides trackActions,
            ) {
                NavHost(
                    navController = navController,
                    startDestination = "home",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
                    enterTransition = {
                        fadeIn(tween(260)) +
                            slideInHorizontally(tween(320)) { full -> full / 14 }
                    },
                    exitTransition = { fadeOut(tween(160)) },
                    popEnterTransition = {
                        fadeIn(tween(240)) +
                            slideInHorizontally(tween(300)) { full -> -full / 14 }
                    },
                    popExitTransition = {
                        fadeOut(tween(160)) +
                            slideOutHorizontally(tween(240)) { full -> full / 16 }
                    },
                ) {
                    composable("home") {
                        HomeScreen(
                            container = container,
                            onPlay = onPlay,
                            onAlbumClick = { albumId -> navController.navigate("album/$albumId") },
                            onArtistClick = { artistId -> navController.navigate("artist/$artistId") },
                            onSeeAllSection = { section ->
                                chartSection = section
                                navController.navigate("chart/${section.chartRegion?.name ?: "GLOBAL"}")
                            },
                            onSearchClick = { navigateToTab("search") },
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                            onTogglePlayPause = playerManager::togglePlayPause,
                        )
                    }
                    composable("search") {
                        SearchScreen(
                            container = container,
                            onPlay = onPlay,
                            onImageSearchClick = { navController.navigate("image-search") },
                        )
                    }
                    composable("image-search") {
                        ImageSearchScreen(
                            container = container,
                            onBack = { navController.popBackStack() },
                            onPlay = onPlay,
                        )
                    }
                    composable("library") {
                        LibraryScreen(
                            container = container,
                            onFavoritesClick = { navController.navigate("favorites") },
                            onRecentClick = { navController.navigate("recent") },
                            onMostPlayedClick = { navController.navigate("mostPlayed") },
                            onStatsClick = { navController.navigate("stats") },
                            onDownloadsClick = { navController.navigate("downloads") },
                            onPlaylistClick = { playlistId -> navController.navigate("playlist/$playlistId") },
                            onSettingsClick = { navController.navigate("settings") },
                        )
                    }
                    composable("favorites") {
                        CollectionScreen(
                            container = container,
                            kind = CollectionKind.Favorites,
                            onBack = { navController.popBackStack() },
                            onPlay = onPlay,
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                        )
                    }
                    composable("recent") {
                        CollectionScreen(
                            container = container,
                            kind = CollectionKind.Recent,
                            onBack = { navController.popBackStack() },
                            onPlay = onPlay,
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                        )
                    }
                    composable("mostPlayed") {
                        CollectionScreen(
                            container = container,
                            kind = CollectionKind.MostPlayed,
                            onBack = { navController.popBackStack() },
                            onPlay = onPlay,
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                        )
                    }
                    composable("downloads") {
                        CollectionScreen(
                            container = container,
                            kind = CollectionKind.Downloads,
                            onBack = { navController.popBackStack() },
                            onPlay = onPlay,
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                        )
                    }
                    composable("stats") {
                        ListeningStatsScreen(
                            container = container,
                            onBack = { navController.popBackStack() },
                            onPlay = onPlay,
                            onArtistClick = { artistId -> navController.navigate("artist/$artistId") },
                            onAlbumClick = { albumId -> navController.navigate("album/$albumId") },
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                        )
                    }
                    composable(
                        route = "playlist/{playlistId}",
                        arguments = listOf(
                            navArgument("playlistId") { type = NavType.StringType },
                        ),
                    ) { entry ->
                        CollectionScreen(
                            container = container,
                            kind = CollectionKind.Playlist(
                                entry.arguments?.getString("playlistId").orEmpty(),
                            ),
                            onBack = { navController.popBackStack() },
                            onPlay = onPlay,
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                        )
                    }
                    composable(
                        route = "chart/{region}",
                        arguments = listOf(
                            navArgument("region") { type = NavType.StringType },
                        ),
                    ) { entry ->
                        val regionArg = entry.arguments?.getString("region")
                        val region = regionArg?.let {
                            runCatching { ChartRegion.valueOf(it) }.getOrNull()
                        }
                        val liveSection = chartSection?.takeIf { section ->
                            region == null || section.chartRegion == region
                        }
                        var cachedSection by remember(regionArg) {
                            mutableStateOf<HomeSection?>(null)
                        }
                        var loadingSection by remember(regionArg) {
                            mutableStateOf(liveSection == null)
                        }
                        LaunchedEffect(regionArg, liveSection) {
                            if (liveSection == null) {
                                loadingSection = true
                                cachedSection = HomeSectionLookup.findChart(
                                    container.homeCacheStore.load(),
                                    region,
                                )
                                loadingSection = false
                            }
                        }
                        SectionTrackListScreen(
                            section = liveSection ?: cachedSection,
                            isLoading = loadingSection,
                            onBack = { navController.popBackStack() },
                            onPlay = onPlay,
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                        )
                    }
                    composable("settings") {
                        SettingsScreen(
                            container = container,
                            onBack = { navController.popBackStack() },
                        )
                    }
                    composable(
                        route = "album/{albumId}",
                        arguments = listOf(
                            navArgument("albumId") { type = NavType.StringType },
                        ),
                    ) { entry ->
                        AlbumDetailScreen(
                            container = container,
                            albumId = entry.arguments?.getString("albumId").orEmpty(),
                            onBack = { navController.popBackStack() },
                            onPlay = onPlay,
                            onAlbumClick = { albumId -> navController.navigate("album/$albumId") },
                            onArtistClick = { artistId -> navController.navigate("artist/$artistId") },
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                        )
                    }
                    composable(
                        route = "artist/{artistId}",
                        arguments = listOf(
                            navArgument("artistId") { type = NavType.StringType },
                        ),
                    ) { entry ->
                        ArtistDetailScreen(
                            container = container,
                            artistId = entry.arguments?.getString("artistId").orEmpty(),
                            onBack = { navController.popBackStack() },
                            onPlay = onPlay,
                            onAlbumClick = { albumId -> navController.navigate("album/$albumId") },
                            onArtistClick = { artistId -> navController.navigate("artist/$artistId") },
                            currentTrackId = playerState.currentTrack?.id,
                            isPlaying = playerState.isPlaying,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = playerOpen && playerState.currentTrack != null,
            enter = slideInVertically(
                animationSpec = tween(durationMillis = 360),
                initialOffsetY = { fullHeight -> fullHeight },
            ),
            exit = slideOutVertically(
                animationSpec = tween(durationMillis = 280),
                targetOffsetY = { fullHeight -> fullHeight },
            ),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val currentTrack = playerState.currentTrack
            PlayerScreen(
                state = playerState,
                onClose = { playerOpen = false },
                onTogglePlayPause = playerManager::togglePlayPause,
                onNext = playerManager::next,
                onPrevious = playerManager::previous,
                onSeek = playerManager::seekTo,
                onRetry = playerManager::retry,
                isFavorite = currentTrack != null && currentTrack.id in favoriteIds,
                onToggleFavorite = { currentTrack?.let(toggleFavorite) },
                onOpenQueue = { queueOpen = true },
                onOpenLyrics = { lyricsOpen = true },
                onShuffleClick = { playerManager.setShuffleEnabled(!playerState.shuffleEnabled) },
                onRepeatClick = playerManager::cycleRepeatMode,
                onSleepTimerSelected = { minutes -> playerManager.setSleepTimer(minutes) },
                onAddToPlaylist = {
                    currentTrack?.let { playlistTrack = it }
                },
                onAboutClick = {
                    playerAboutTrack = currentTrack
                },
                onLyricsSettingsClick = {
                    playerLyricsSettingsOpen = true
                },
                onShareClick = currentTrack?.let { track ->
                    {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "https://music.youtube.com/watch?v=${track.id}")
                        }
                        context.startActivity(Intent.createChooser(intent, null))
                    }
                },
                onPlayNextClick = currentTrack?.let { track ->
                    { playerManager.playNext(track) }
                },
                onAddToQueueClick = currentTrack?.let { track ->
                    { playerManager.addToQueue(track) }
                },
                onVideoModeChange = { enabled ->
                    playerManager.setVideoMode(enabled)
                },
                onVideoSurfaceChanged = { view ->
                    playerManager.attachVideoTexture(view)
                },
                positionState = playbackPositionState,
                modifier = Modifier.fillMaxSize(),
            )
        }

        playerAboutTrack?.let { aboutTrack ->
            AboutTrackSheet(
                container = container,
                track = aboutTrack,
                onDismiss = { playerAboutTrack = null },
                onArtistClick = { artistId ->
                    playerAboutTrack = null
                    // Close the full-screen player first; otherwise the
                    // destination mounts invisibly underneath its overlay.
                    playerOpen = false
                    navController.navigate("artist/$artistId")
                },
                onAlbumClick = { albumId ->
                    playerAboutTrack = null
                    playerOpen = false
                    navController.navigate("album/$albumId")
                },
            )
        }

        if (playerLyricsSettingsOpen) {
            LyricsSettingsSheet(
                container = container,
                onDismiss = { playerLyricsSettingsOpen = false },
            )
        }

        playlistTrack?.let { track ->
            PlaylistPickerSheet(
                playlists = libraryState.playlists,
                onDismiss = { playlistTrack = null },
                onSelect = { playlistId ->
                    scope.launch {
                        container.libraryStore.addToPlaylist(playlistId, track)
                        playerManager.recordFeedback(track, SIGNAL_PLAYLIST_ADD)
                        playlistTrack = null
                    }
                },
                onCreate = { name ->
                    scope.launch {
                        val playlistId = container.libraryStore.createPlaylist(name)
                        if (playlistId != null) {
                            container.libraryStore.addToPlaylist(playlistId, track)
                            playerManager.recordFeedback(track, SIGNAL_PLAYLIST_ADD)
                        }
                        playlistTrack = null
                    }
                },
            )
        }

        if (queueOpen && playerState.currentTrack != null) {
            QueueSheet(
                state = playerState,
                onDismiss = { queueOpen = false },
                onSeekToIndex = { index -> playerManager.seekToIndex(index) },
                onClear = {
                    playerManager.clearQueue()
                    queueOpen = false
                },
            )
        }

        AnimatedVisibility(
            visible = lyricsOpen && playerState.currentTrack != null,
            enter = fadeIn(animationSpec = tween(durationMillis = 220)) +
                slideInVertically(
                    animationSpec = tween(durationMillis = 300),
                    initialOffsetY = { fullHeight -> fullHeight / 4 },
                ),
            exit = fadeOut(animationSpec = tween(durationMillis = 180)) +
                slideOutVertically(
                    animationSpec = tween(durationMillis = 240),
                    targetOffsetY = { fullHeight -> fullHeight / 4 },
                ),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            playerState.currentTrack?.let { track ->
                LyricsFullScreen(
                    container = container,
                    track = track,
                    positionState = playbackPositionState,
                    isPlaying = playerState.isPlaying,
                    onTogglePlayPause = playerManager::togglePlayPause,
                    onNext = playerManager::next,
                    hasNext = playerState.hasNext,
                    onSeek = playerManager::seekTo,
                    onDismiss = { lyricsOpen = false },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
