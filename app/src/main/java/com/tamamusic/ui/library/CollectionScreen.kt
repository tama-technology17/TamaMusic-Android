package com.tamamusic.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamamusic.R
import com.tamamusic.di.AppContainer
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.components.CenteredMessage
import com.tamamusic.ui.components.ConfirmDialog
import com.tamamusic.ui.components.LocalTrackActions
import com.tamamusic.ui.components.TextInputDialog
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.components.TrackRow
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.Muted
import com.tamamusic.util.formatMillis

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
        ),
    )
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val playlist by viewModel.playlistState.collectAsStateWithLifecycle()

    var menuExpanded by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }

    val title = when (kind) {
        CollectionKind.Favorites -> stringResource(R.string.library_favorites)
        CollectionKind.Recent -> stringResource(R.string.library_recent)
        CollectionKind.MostPlayed -> stringResource(R.string.library_most_played)
        is CollectionKind.Playlist -> playlist?.name ?: stringResource(R.string.library_my_playlists)
    }
    val sourceTag = when (kind) {
        CollectionKind.Favorites -> "favorites"
        CollectionKind.Recent -> "recent"
        CollectionKind.MostPlayed -> "most_played"
        is CollectionKind.Playlist -> "playlist"
    }
    val globalActions = LocalTrackActions.current
    val rowActions = globalActions?.copy(
        onRemoveFromCollection = if (kind is CollectionKind.Playlist) {
            { track -> viewModel.remove(track) }
        } else {
            null
        },
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.detail_back),
                    tint = Cream,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = stringResource(R.string.library_title).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
                modifier = Modifier.weight(1f),
            )
            if (kind is CollectionKind.Playlist && playlist != null) {
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_more_vert),
                            contentDescription = stringResource(R.string.track_menu_more),
                            tint = Cream,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.playlist_rename)) },
                            onClick = {
                                menuExpanded = false
                                showRename = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.playlist_delete)) },
                            onClick = {
                                menuExpanded = false
                                showDelete = true
                            },
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "collection-header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TrackArtwork(
                        url = tracks.firstOrNull()?.artworkUrl,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 190.dp)
                            .aspectRatio(1f),
                        cornerRadius = 20.dp,
                        placeholderIconSize = 56.dp,
                    )
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.displayMedium,
                        color = Cream,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(7.dp))
                    val totalMs = tracks.sumOf { it.durationMs ?: 0L }
                    val subtitle = listOf(
                        pluralStringResource(R.plurals.search_results_count, tracks.size, tracks.size),
                        formatMillis(totalMs),
                    ).joinToString(" · ")
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                    if (tracks.isNotEmpty()) {
                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(
                                onClick = { onPlay(tracks, 0, sourceTag) },
                                shape = CircleShape,
                                color = Gold,
                                contentColor = Ink,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_play),
                                        contentDescription = null,
                                        tint = Ink,
                                        modifier = Modifier.size(17.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.collection_play_all),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Ink,
                                    )
                                }
                            }
                            Surface(
                                onClick = { onPlay(tracks.shuffled(), 0, sourceTag) },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = Cream,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_shuffle),
                                        contentDescription = null,
                                        tint = Cream,
                                        modifier = Modifier.size(17.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.collection_shuffle),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Cream,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (tracks.isEmpty()) {
                item(key = "collection-empty") {
                    CenteredMessage(
                        title = stringResource(R.string.collection_empty),
                        body = "",
                        iconRes = R.drawable.ic_music_note,
                    )
                }
            } else {
                item(key = "collection-tracks") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, start = 16.dp, end = 16.dp),
                    ) {
                        tracks.forEachIndexed { index, track ->
                            TrackRow(
                                track = track,
                                artworkSize = 56.dp,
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
}
