package com.tamamusic.ui.library

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.shape.RoundedCornerShape
import com.tamamusic.R
import com.tamamusic.data.download.DownloadStatus
import com.tamamusic.di.AppContainer
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.components.ArtworkMosaic
import com.tamamusic.ui.components.CenteredMessage
import com.tamamusic.ui.components.ConfirmDialog
import com.tamamusic.ui.components.DeleteDialog
import com.tamamusic.ui.components.GlassIconButton
import com.tamamusic.ui.components.GhostPillButton
import com.tamamusic.ui.components.GoldPillButton
import com.tamamusic.ui.components.LocalDownloadedIds
import com.tamamusic.ui.components.LocalFavoriteIds
import com.tamamusic.ui.components.LocalTrackActions
import com.tamamusic.ui.components.SectionEyebrow
import com.tamamusic.ui.components.TextInputDialog
import com.tamamusic.ui.components.TrackActions
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.components.TrackRow
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.ErrorRed
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.TamaMotion
import com.tamamusic.ui.theme.TamaRadius
import com.tamamusic.util.formatMillis
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CollectionScreen(
    container: AppContainer,
    kind: CollectionKind,
    onBack: () -> Unit,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    currentTrackId: String?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val viewModel: CollectionViewModel = viewModel(
        key = "collection-$kind",
        factory = CollectionViewModel.factory(
            container.libraryStore,
            container.listeningHistoryStore,
            kind,
            container.trackCacheStore,
            container.playerManager,
            container.offlineStore,
        ),
    )
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val playlist by viewModel.playlistState.collectAsStateWithLifecycle()
    val downloadStatuses by viewModel.downloadStatuses.collectAsStateWithLifecycle()

    var menuExpanded by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    // Playlist-only: local search filter + pending swipe/menu removal.
    val isPlaylist = kind is CollectionKind.Playlist
    var searchQuery by remember(kind) { mutableStateOf("") }
    var pendingRemoveTrack by remember(kind) { mutableStateOf<Track?>(null) }
    val displayedTracks = if (isPlaylist) {
        filterPlaylistTracks(tracks, searchQuery)
    } else {
        tracks
    }
    val favoriteIds = LocalFavoriteIds.current
    val downloadedIds = LocalDownloadedIds.current
    // Bulk download UI: active while any track of this collection is queued
    // or downloading; the count is how many are already saved.
    val hasActiveDownload = tracks.any { track ->
        when (downloadStatuses[track.id]) {
            DownloadStatus.Queued, is DownloadStatus.Running -> true
            else -> false
        }
    }
    val downloadedCount = tracks.count { it.id in downloadedIds }

    val title = when (kind) {
        CollectionKind.Favorites -> stringResource(R.string.library_favorites)
        CollectionKind.Recent -> stringResource(R.string.library_recent)
        CollectionKind.MostPlayed -> stringResource(R.string.library_most_played)
        CollectionKind.Downloads -> stringResource(R.string.downloads_title)
        is CollectionKind.Playlist -> playlist?.name ?: stringResource(R.string.library_my_playlists)
    }
    val eyebrow = when (kind) {
        CollectionKind.Favorites -> stringResource(R.string.collection_eyebrow_favorites)
        CollectionKind.Recent -> stringResource(R.string.collection_eyebrow_recent)
        CollectionKind.MostPlayed -> stringResource(R.string.collection_eyebrow_most_played)
        CollectionKind.Downloads -> stringResource(R.string.downloads_eyebrow)
        is CollectionKind.Playlist -> stringResource(R.string.collection_eyebrow_playlist)
    }
    val sourceTag = when (kind) {
        CollectionKind.Favorites -> "favorites"
        CollectionKind.Recent -> "recent"
        CollectionKind.MostPlayed -> "most_played"
        CollectionKind.Downloads -> "downloads"
        is CollectionKind.Playlist -> "playlist"
    }
    val globalActions = LocalTrackActions.current
    val rowActions = globalActions?.copy(
        // Menu ⋮ removal routes through the same confirmation as swipe-left.
        onRemoveFromCollection = if (isPlaylist) {
            { track -> pendingRemoveTrack = track }
        } else {
            null
        },
        // On the Downloads screen "Hapus unduhan" is the collection's remove
        // action, so it asks for confirmation instead of deleting on the spot.
        onToggleDownload = if (kind == CollectionKind.Downloads) {
            { track -> pendingRemoveTrack = track }
        } else {
            globalActions?.onToggleDownload
        },
    )

    // Playlist reorder state. LazyColumn indices include the 3 rows above
    // the tracks (hero, count, sticky search), hence the -3 adjustment.
    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromIndex = from.index - 3
        val toIndex = to.index - 3
        if (fromIndex >= 0 && toIndex >= 0) {
            viewModel.move(fromIndex, toIndex)
        }
    }
    LaunchedEffect(reorderableState.isAnyItemDragging) {
        if (!reorderableState.isAnyItemDragging) {
            viewModel.commitReorder()
        }
    }

    LazyColumn(
        state = lazyListState,
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item(key = "collection-hero") {
            CollectionHero(
                title = title,
                eyebrow = eyebrow,
                tracks = tracks,
                listState = lazyListState,
                isPlaylist = kind is CollectionKind.Playlist,
                // Download-all belongs to the user's own collections; Recent
                // and MostPlayed are derived lists.
                bulkDownloadLabel = when (kind) {
                    CollectionKind.Favorites, is CollectionKind.Playlist ->
                        if (tracks.isEmpty()) {
                            null
                        } else if (hasActiveDownload) {
                            stringResource(
                                R.string.collection_downloading,
                                downloadedCount,
                                tracks.size,
                            )
                        } else {
                            stringResource(R.string.collection_download_all)
                        }
                    else -> null
                },
                onBulkDownload = { viewModel.downloadAll(tracks) },
                onBack = onBack,
                menuExpanded = menuExpanded,
                onMenuClick = { menuExpanded = true },
                onDismissMenu = { menuExpanded = false },
                onRename = {
                    menuExpanded = false
                    showRename = true
                },
                onDelete = {
                    menuExpanded = false
                    showDelete = true
                },
                // While searching a playlist, playback follows the filter.
                onPlayAll = {
                    if (displayedTracks.isNotEmpty()) onPlay(displayedTracks, 0, sourceTag)
                },
                onShuffle = {
                    if (displayedTracks.isNotEmpty()) {
                        onPlay(displayedTracks.shuffled(), 0, sourceTag)
                    }
                },
            )
        }

        if (tracks.isEmpty()) {
            item(key = "collection-empty") {
                if (kind == CollectionKind.Downloads) {
                    CenteredMessage(
                        title = stringResource(R.string.downloads_empty),
                        body = stringResource(R.string.downloads_empty_hint),
                        iconRes = R.drawable.ic_download,
                    )
                } else {
                    CenteredMessage(
                        title = stringResource(R.string.collection_empty),
                        body = "",
                        iconRes = R.drawable.ic_music_note,
                    )
                }
            }
        } else {
            item(key = "collection-count") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                        .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionEyebrow(text = stringResource(R.string.collection_tracks_eyebrow))
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = pluralStringResource(
                            R.plurals.search_results_count,
                            displayedTracks.size,
                            displayedTracks.size,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = Muted.copy(alpha = 0.8f),
                    )
                }
            }
            if (isPlaylist) {
                stickyHeader(key = "collection-search") {
                    // Pinned once the count row above has scrolled away.
                    val searchStuck by remember(lazyListState) {
                        derivedStateOf {
                            val first = lazyListState.firstVisibleItemIndex
                            first > 2 ||
                                (first == 2 && lazyListState.firstVisibleItemScrollOffset > 0)
                        }
                    }
                    val dividerColor by animateColorAsState(
                        targetValue = if (searchStuck) {
                            Gold.copy(alpha = 0.35f)
                        } else {
                            Color.Transparent
                        },
                        animationSpec = tween(TamaMotion.quick),
                        label = "playlist-search-divider",
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Ink)
                            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                    ) {
                        Column {
                            PlaylistSearchField(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(dividerColor),
                            )
                        }
                    }
                }
            }
            if (isPlaylist) {
                if (displayedTracks.isEmpty()) {
                    item(key = "collection-search-empty") {
                        CenteredMessage(
                            title = stringResource(R.string.playlist_search_empty),
                            body = "",
                            iconRes = R.drawable.ic_search,
                        )
                    }
                } else {
                    itemsIndexed(
                        items = displayedTracks,
                        key = { _, track -> track.id },
                    ) { index, track ->
                        ReorderableItem(
                            state = reorderableState,
                            key = track.id,
                            enabled = searchQuery.isBlank(),
                        ) {
                            // No drag handle while searching: reordering a
                            // filtered subset would misplace real indices.
                            val dragHandle = if (searchQuery.isBlank()) {
                                Modifier.draggableHandle()
                            } else {
                                null
                            }
                            PlaylistSwipeRow(
                                track = track,
                                isFavorite = track.id in favoriteIds,
                                isCurrent = track.id == currentTrackId,
                                isPlaying = isPlaying,
                                actions = rowActions,
                                index = index + 1,
                                dragHandleModifier = dragHandle,
                                onToggleFavorite = {
                                    rowActions?.onToggleFavorite?.invoke(track)
                                },
                                onRequestRemove = { pendingRemoveTrack = track },
                                onClick = { onPlay(displayedTracks, index, sourceTag) },
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = tracks,
                    key = { _, track -> track.id },
                ) { index, track ->
                    TrackRow(
                        track = track,
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .animateItem(),
                        index = index + 1,
                        artworkSize = 52.dp,
                        artworkCorner = 10.dp,
                        isCurrent = track.id == currentTrackId,
                        isPlaying = isPlaying,
                        actions = rowActions,
                        onClick = { onPlay(tracks, index, sourceTag) },
                    )
                }
            }
        }
    }

    if (showRename) {
        TextInputDialog(
            title = stringResource(R.string.playlist_rename),
            label = stringResource(R.string.playlist_name_hint),
            initialValue = playlist?.name.orEmpty(),
            confirmLabel = stringResource(R.string.common_save),
            onDismiss = { showRename = false },
            onConfirm = { name ->
                viewModel.rename(name)
                showRename = false
            },
        )
    }

    if (showDelete) {
        ConfirmDialog(
            title = stringResource(R.string.playlist_delete),
            body = stringResource(R.string.playlist_delete_confirm),
            confirmLabel = stringResource(R.string.common_delete),
            onDismiss = { showDelete = false },
            onConfirm = {
                showDelete = false
                viewModel.delete(onBack)
            },
        )
    }

    pendingRemoveTrack?.let { track ->
        val removingDownload = kind == CollectionKind.Downloads
        DeleteDialog(
            title = stringResource(
                if (removingDownload) R.string.downloads_remove_title
                else R.string.playlist_remove_confirm_title,
            ),
            body = if (removingDownload) {
                stringResource(R.string.downloads_remove_body, track.title)
            } else {
                stringResource(
                    R.string.playlist_remove_confirm_body,
                    track.title,
                    track.artist,
                )
            },
            confirmLabel = stringResource(R.string.common_delete),
            onDismiss = { pendingRemoveTrack = null },
            onConfirm = {
                pendingRemoveTrack = null
                viewModel.remove(track)
            },
        )
    }
}

@Composable
private fun PlaylistSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = {
            Text(
                text = stringResource(R.string.playlist_search_hint),
                color = Muted,
            )
        },
        leadingIcon = {
            Icon(
                painter = painterResource(R.drawable.ic_search),
                contentDescription = null,
                tint = Muted,
                modifier = Modifier.size(18.dp),
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.search_clear),
                        tint = Cream,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
        shape = CircleShape,
        singleLine = true,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Gold.copy(alpha = 0.5f),
            unfocusedBorderColor = Hairline,
            focusedContainerColor = Color.White.copy(alpha = 0.04f),
            unfocusedContainerColor = Color.White.copy(alpha = 0.04f),
            focusedTextColor = Cream,
            unfocusedTextColor = Cream,
            cursorColor = Gold,
        ),
    )
}

/**
 * Playlist row with horizontal swipe actions: right toggles favorite,
 * left asks for removal confirmation (handled by the caller). Every
 * settled swipe resets immediately, so a cancelled/answered swipe can
 * never leave the row stranded off-screen.
 */
@Composable
private fun PlaylistSwipeRow(
    track: Track,
    isFavorite: Boolean,
    isCurrent: Boolean,
    isPlaying: Boolean,
    actions: TrackActions?,
    index: Int,
    dragHandleModifier: Modifier?,
    modifier: Modifier = Modifier,
    onToggleFavorite: () -> Unit,
    onRequestRemove: () -> Unit,
    onClick: () -> Unit,
) {
    val dismissState = rememberSwipeToDismissBoxState()
    // Act only after the swipe settles, then reset: launching reset from
    // onDismiss races the settle animation and can strand the row.
    LaunchedEffect(dismissState.settledValue) {
        when (dismissState.settledValue) {
            SwipeToDismissBoxValue.StartToEnd -> {
                onToggleFavorite()
                dismissState.reset()
            }
            SwipeToDismissBoxValue.EndToStart -> {
                onRequestRemove()
                dismissState.reset()
            }
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }
    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier.padding(horizontal = 16.dp),
        backgroundContent = {
            PlaylistSwipeBackground(
                state = dismissState,
                isFavorite = isFavorite,
            )
        },
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = true,
    ) {
        TrackRow(
            track = track,
            modifier = Modifier.fillMaxWidth(),
            index = index,
            artworkSize = 52.dp,
            artworkCorner = 10.dp,
            isCurrent = isCurrent,
            isPlaying = isPlaying,
            actions = actions,
            showFavoriteButton = false,
            dragHandleModifier = dragHandleModifier,
            onClick = onClick,
        )
    }
}

@Composable
private fun PlaylistSwipeBackground(
    state: SwipeToDismissBoxState,
    isFavorite: Boolean,
) {
    val direction = state.targetValue
    val color = when (direction) {
        SwipeToDismissBoxValue.StartToEnd -> Gold
        SwipeToDismissBoxValue.EndToStart -> ErrorRed.copy(alpha = 0.92f)
        SwipeToDismissBoxValue.Settled -> Color.Transparent
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(TamaRadius.md))
            .background(color),
    ) {
        when (direction) {
            SwipeToDismissBoxValue.StartToEnd -> Icon(
                painter = painterResource(R.drawable.ic_favorite),
                contentDescription = null,
                // Swiping will unfavorite a favorite: dark heart reads as "on".
                tint = if (isFavorite) Ink else Cream,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 18.dp)
                    .size(22.dp),
            )
            SwipeToDismissBoxValue.EndToStart -> Icon(
                painter = painterResource(R.drawable.ic_trash),
                contentDescription = null,
                tint = Cream,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 18.dp)
                    .size(22.dp),
            )
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }
}

@Composable
private fun CollectionHero(
    title: String,
    eyebrow: String,
    tracks: List<Track>,
    listState: LazyListState,
    isPlaylist: Boolean,
    bulkDownloadLabel: String?,
    onBulkDownload: () -> Unit,
    onBack: () -> Unit,
    menuExpanded: Boolean,
    onMenuClick: () -> Unit,
    onDismissMenu: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
) {
    // Read in the layer block only: scroll never recomposes the hero.
    val heroOffset = remember(listState) {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.key == "collection-hero" }
                ?.offset ?: 0
        }
    }
    val artworkModifier = Modifier
        .fillMaxSize()
        .graphicsLayer {
            val offset = heroOffset.value
            translationY = offset * 0.35f
            val left = (-offset / size.height).coerceIn(0f, 1f)
            alpha = 1f - left * 0.25f
        }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(372.dp),
    ) {
        if (isPlaylist) {
            ArtworkMosaic(
                urls = tracks.map { it.artworkUrl },
                modifier = artworkModifier,
                cornerRadius = 0.dp,
                placeholderIconSize = 64.dp,
            )
        } else {
            TrackArtwork(
                url = tracks.firstOrNull()?.artworkUrl,
                modifier = artworkModifier,
                cornerRadius = 0.dp,
                placeholderIconSize = 64.dp,
                requestSizePx = 1024,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Ink.copy(alpha = 0.42f),
                        0.38f to Ink.copy(alpha = 0.18f),
                        0.68f to Ink.copy(alpha = 0.62f),
                        1f to Ink,
                    ),
                ),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(
                iconRes = R.drawable.ic_arrow_back,
                contentDescription = stringResource(R.string.detail_back),
                onClick = onBack,
                size = 40.dp,
                iconSize = 19.dp,
            )
            Spacer(Modifier.weight(1f))
            if (isPlaylist) {
                Box {
                    GlassIconButton(
                        iconRes = R.drawable.ic_more_vert,
                        contentDescription = stringResource(R.string.track_menu_more),
                        onClick = onMenuClick,
                        size = 40.dp,
                        iconSize = 19.dp,
                    )
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = onDismissMenu,
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.playlist_rename)) },
                            onClick = onRename,
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.playlist_delete)) },
                            onClick = onDelete,
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            SectionEyebrow(text = eyebrow)
            Spacer(Modifier.height(7.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.displaySmall,
                color = Cream,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            val totalMs = tracks.sumOf { it.durationMs ?: 0L }
            Text(
                text = listOf(
                    pluralStringResource(
                        R.plurals.search_results_count,
                        tracks.size,
                        tracks.size,
                    ),
                    formatMillis(totalMs),
                ).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = Cream.copy(alpha = 0.72f),
            )
            if (tracks.isNotEmpty()) {
                Spacer(Modifier.height(15.dp))
                // Three pills can exceed a narrow phone: scroll instead of
                // clipping the last action.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    GoldPillButton(
                        text = stringResource(R.string.collection_play_all),
                        onClick = onPlayAll,
                        iconRes = R.drawable.ic_play,
                        compact = true,
                    )
                    GhostPillButton(
                        text = stringResource(R.string.collection_shuffle),
                        onClick = onShuffle,
                        iconRes = R.drawable.ic_shuffle,
                        compact = true,
                    )
                    bulkDownloadLabel?.let { label ->
                        GhostPillButton(
                            text = label,
                            onClick = onBulkDownload,
                            iconRes = R.drawable.ic_download,
                            compact = true,
                        )
                    }
                }
            }
        }

    }
}
