package com.tamamusic.ui.library

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamamusic.R
import com.tamamusic.data.local.UserPlaylist
import com.tamamusic.di.AppContainer
import com.tamamusic.ui.components.AmbientWash
import com.tamamusic.ui.components.ArtworkMosaic
import com.tamamusic.ui.components.ConfirmDialog
import com.tamamusic.ui.components.GlassIconButton
import com.tamamusic.ui.components.GlassPanel
import com.tamamusic.ui.components.SectionEyebrow
import com.tamamusic.ui.components.TextInputDialog
import com.tamamusic.ui.components.clickableWithoutRipple
import com.tamamusic.ui.components.pressScale
import com.tamamusic.ui.components.rememberArtworkColor
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.TamaMotion
import com.tamamusic.ui.theme.TamaRadius
import com.tamamusic.util.formatBytes
import com.tamamusic.util.formatListeningDuration
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LibraryScreen(
    container: AppContainer,
    onFavoritesClick: () -> Unit,
    onRecentClick: () -> Unit,
    onMostPlayedClick: () -> Unit,
    onStatsClick: () -> Unit,
    onDownloadsClick: () -> Unit,
    onPlaylistClick: (String) -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: LibraryViewModel = viewModel(
        factory = LibraryViewModel.factory(
            container.libraryStore,
            container.listeningHistoryStore,
            container.listeningStatsStore,
        ),
    )
    val library by viewModel.libraryState.collectAsStateWithLifecycle()
    val recent by viewModel.recentTracks.collectAsStateWithLifecycle()
    val mostPlayed by viewModel.mostPlayedTracks.collectAsStateWithLifecycle()
    val weekListenedMs by viewModel.weekListenedMs.collectAsStateWithLifecycle()
    val downloads by container.offlineStore.entries.collectAsStateWithLifecycle(emptyList())

    val sortedPlaylists = remember(library.playlists) {
        library.playlists.sortedByDescending { it.updatedAtMs }
    }
    val playlistCount by animateIntAsState(
        targetValue = sortedPlaylists.size,
        animationSpec = tween(TamaMotion.standard),
        label = "playlist-count",
    )
    var showCreate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<UserPlaylist?>(null) }
    var deleteTarget by remember { mutableStateOf<UserPlaylist?>(null) }
    val washColor = rememberArtworkColor(library.favorites.firstOrNull()?.artworkUrl)
    val animatedWash by animateColorAsState(
        targetValue = washColor,
        animationSpec = tween(TamaMotion.long),
        label = "library-wash",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        AmbientWash(
            color = animatedWash,
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp),
            intensity = 0.75f,
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "masthead") {
                LibraryMasthead(
                    onCreate = { showCreate = true },
                    onSettings = onSettingsClick,
                )
            }

            item(key = "bento") {
                LibraryBento(
                    favoriteCount = library.favorites.size,
                    recentCount = recent.size,
                    mostPlayedCount = mostPlayed.size,
                    favoriteArtwork = library.favorites.map { it.artworkUrl },
                    recentArtwork = recent.map { it.artworkUrl },
                    onFavoritesClick = onFavoritesClick,
                    onRecentClick = onRecentClick,
                    onMostPlayedClick = onMostPlayedClick,
                )
            }

            item(key = "stats-entry") {
                StatsEntryCard(
                    weekListenedMs = weekListenedMs,
                    onClick = onStatsClick,
                )
            }

            item(key = "downloads-entry") {
                DownloadsEntryCard(
                    count = downloads.size,
                    bytes = downloads.sumOf { it.sizeBytes },
                    onClick = onDownloadsClick,
                )
            }

            item(key = "playlists-title") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 18.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(Modifier.weight(1f)) {
                        SectionEyebrow(text = stringResource(R.string.library_playlists_eyebrow))
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.library_my_playlists),
                            style = MaterialTheme.typography.headlineSmall,
                            color = Cream,
                        )
                    }
                    Text(
                        text = playlistCount.toString().padStart(2, '0'),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontSize = 30.sp,
                            lineHeight = 30.sp,
                        ),
                        color = Gold.copy(alpha = 0.75f),
                    )
                }
            }

            if (library.playlists.isEmpty()) {
                item(key = "playlists-empty") {
                    EmptyPlaylistPrompt(onCreate = { showCreate = true })
                }
            } else {
                items(sortedPlaylists, key = { it.id }) { playlist ->
                    PlaylistRow(
                        playlist = playlist,
                        onClick = { onPlaylistClick(playlist.id) },
                        onRename = { renameTarget = playlist },
                        onDelete = { deleteTarget = playlist },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }

    if (showCreate) {
        TextInputDialog(
            title = stringResource(R.string.library_create_playlist),
            label = stringResource(R.string.playlist_name_hint),
            confirmLabel = stringResource(R.string.common_save),
            onDismiss = { showCreate = false },
            onConfirm = { name ->
                viewModel.createPlaylist(name)
                showCreate = false
            },
        )
    }

    renameTarget?.let { playlist ->
        TextInputDialog(
            title = stringResource(R.string.playlist_rename),
            label = stringResource(R.string.playlist_name_hint),
            initialValue = playlist.name,
            confirmLabel = stringResource(R.string.common_save),
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                viewModel.renamePlaylist(playlist.id, name)
                renameTarget = null
            },
        )
    }

    deleteTarget?.let { playlist ->
        ConfirmDialog(
            title = stringResource(R.string.playlist_delete),
            body = stringResource(R.string.playlist_delete_confirm),
            confirmLabel = stringResource(R.string.common_delete),
            onDismiss = { deleteTarget = null },
            onConfirm = {
                viewModel.deletePlaylist(playlist.id)
                deleteTarget = null
            },
        )
    }
}

@Composable
private fun LibraryMasthead(
    onCreate: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionEyebrow(text = stringResource(R.string.library_eyebrow))
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.library_title),
                    style = MaterialTheme.typography.displayMedium,
                    color = Cream,
                )
            }
            GlassIconButton(
                iconRes = R.drawable.ic_settings,
                contentDescription = stringResource(R.string.library_settings),
                onClick = onSettings,
                size = 42.dp,
                iconSize = 19.dp,
            )
            Spacer(Modifier.width(8.dp))
            GlassIconButton(
                iconRes = R.drawable.ic_add,
                contentDescription = stringResource(R.string.library_create_playlist),
                onClick = onCreate,
                size = 42.dp,
                iconSize = 19.dp,
                tint = Gold,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.library_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
        )
    }
}

@Composable
private fun LibraryBento(
    favoriteCount: Int,
    recentCount: Int,
    mostPlayedCount: Int,
    favoriteArtwork: List<String?>,
    recentArtwork: List<String?>,
    onFavoritesClick: () -> Unit,
    onRecentClick: () -> Unit,
    onMostPlayedClick: () -> Unit,
) {
    val favoriteInteraction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1.25f)
                .height(188.dp)
                .clip(RoundedCornerShape(TamaRadius.lg))
                .pressScale(favoriteInteraction)
                .clickableWithoutRipple(favoriteInteraction, onFavoritesClick),
        ) {
            ArtworkMosaic(
                urls = favoriteArtwork,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 0.dp,
                placeholderIconSize = 34.dp,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Ink.copy(alpha = 0.15f),
                            0.5f to Ink.copy(alpha = 0.45f),
                            1f to Ink.copy(alpha = 0.95f),
                        ),
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = Gold,
                    contentColor = Ink,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_favorite),
                        contentDescription = null,
                        tint = Ink,
                        modifier = Modifier.padding(9.dp).size(17.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.library_favorites),
                    style = MaterialTheme.typography.headlineSmall,
                    color = Cream,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = pluralStringResource(
                        R.plurals.search_results_count,
                        favoriteCount,
                        favoriteCount,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = Cream.copy(alpha = 0.72f),
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .height(188.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MiniStatCard(
                title = stringResource(R.string.library_recent),
                count = recentCount,
                artwork = recentArtwork.firstOrNull(),
                iconRes = R.drawable.ic_history,
                onClick = onRecentClick,
                modifier = Modifier.weight(1f),
            )
            MiniStatCard(
                title = stringResource(R.string.library_most_played),
                count = mostPlayedCount,
                artwork = null,
                iconRes = R.drawable.ic_trending_up,
                onClick = onMostPlayedClick,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MiniStatCard(
    title: String,
    count: Int,
    artwork: String?,
    iconRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    GlassPanel(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .clickableWithoutRipple(interaction, onClick),
        shape = RoundedCornerShape(TamaRadius.md),
        borderColor = Hairline,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (artwork != null) {
                    com.tamamusic.ui.components.TrackArtwork(
                        url = artwork,
                        modifier = Modifier.size(40.dp),
                        cornerRadius = TamaRadius.xs,
                        placeholderIconSize = 15.dp,
                    )
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(TamaRadius.xs))
                            .background(Ink.copy(alpha = 0.4f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(iconRes),
                            contentDescription = null,
                            tint = Cream,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(TamaRadius.xs))
                            .background(Gold.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(iconRes),
                            contentDescription = null,
                            tint = Gold,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Cream,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = count.toString().padStart(2, '0'),
                    style = MaterialTheme.typography.labelMedium,
                    color = Gold.copy(alpha = 0.85f),
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_arrow_forward),
                contentDescription = null,
                tint = Muted.copy(alpha = 0.7f),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun StatsEntryCard(
    weekListenedMs: Long,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
            .pressScale(interaction)
            .clickableWithoutRipple(interaction, onClick),
        shape = RoundedCornerShape(TamaRadius.lg),
        borderColor = Gold.copy(alpha = 0.18f),
        contentPadding = PaddingValues(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(Gold),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_stat_music),
                    contentDescription = null,
                    tint = Ink,
                    modifier = Modifier.size(21.dp),
                )
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                SectionEyebrow(text = stringResource(R.string.stats_library_eyebrow))
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.stats_library_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Cream,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (weekListenedMs > 0L) {
                        stringResource(
                            R.string.stats_library_week,
                            formatListeningDuration(weekListenedMs),
                        )
                    } else {
                        stringResource(R.string.stats_library_subtitle)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Gold.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_arrow_forward),
                contentDescription = null,
                tint = Gold,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
private fun DownloadsEntryCard(
    count: Int,
    bytes: Long,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .clickableWithoutRipple(interaction, onClick),
        shape = RoundedCornerShape(TamaRadius.lg),
        borderColor = Hairline,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(R.drawable.ic_download),
                contentDescription = null,
                tint = Gold,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.downloads_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Cream,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (count > 0) {
                        "${stringResource(R.string.home_songs_count, count)} · ${formatBytes(bytes)}"
                    } else {
                        stringResource(R.string.downloads_empty_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Icon(
                painter = painterResource(R.drawable.ic_arrow_forward),
                contentDescription = null,
                tint = Gold,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
private fun EmptyPlaylistPrompt(onCreate: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .clickableWithoutRipple(interaction, onCreate),
        shape = RoundedCornerShape(TamaRadius.lg),
        borderColor = Gold.copy(alpha = 0.18f),
        contentPadding = PaddingValues(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Gold.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_add),
                    contentDescription = null,
                    tint = Gold,
                    modifier = Modifier.size(19.dp),
                )
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.library_empty_playlists),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Cream,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.library_empty_playlists_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_arrow_forward),
                contentDescription = null,
                tint = Gold,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
private fun PlaylistRow(
    playlist: UserPlaylist,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember(playlist.id) { mutableStateOf(false) }
    val interaction = remember(playlist.id) { MutableInteractionSource() }
    val updatedText = remember(playlist.updatedAtMs) {
        DateFormat.getDateInstance(DateFormat.MEDIUM, Locale("id", "ID"))
            .format(Date(playlist.updatedAtMs))
    }

    GlassPanel(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .clickableWithoutRipple(interaction, onClick),
        shape = RoundedCornerShape(TamaRadius.md),
        borderColor = Hairline,
    ) {
        Row(
            modifier = Modifier.padding(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArtworkMosaic(
                urls = playlist.tracks.map { it.artworkUrl },
                modifier = Modifier.size(56.dp),
                cornerRadius = TamaRadius.sm,
                placeholderIconSize = 18.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Cream,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = pluralStringResource(
                        R.plurals.search_results_count,
                        playlist.tracks.size,
                        playlist.tracks.size,
                    ) + " · " + updatedText,
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more_vert),
                        contentDescription = stringResource(R.string.track_menu_more),
                        tint = Muted,
                        modifier = Modifier.size(20.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.playlist_rename)) },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.playlist_delete)) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}
