package com.tamamusic.ui.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamamusic.R
import com.tamamusic.data.local.UserPlaylist
import com.tamamusic.di.AppContainer
import com.tamamusic.ui.components.ConfirmDialog
import com.tamamusic.ui.components.TextInputDialog
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.Muted
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LibraryScreen(
    container: AppContainer,
    onFavoritesClick: () -> Unit,
    onRecentClick: () -> Unit,
    onMostPlayedClick: () -> Unit,
    onPlaylistClick: (String) -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: LibraryViewModel = viewModel(
        factory = LibraryViewModel.factory(container.libraryStore, container.listeningHistoryStore),
    )
    val library by viewModel.libraryState.collectAsStateWithLifecycle()
    val recent by viewModel.recentTracks.collectAsStateWithLifecycle()
    val mostPlayed by viewModel.mostPlayedTracks.collectAsStateWithLifecycle()

    val sortedPlaylists = remember(library.playlists) {
        library.playlists.sortedByDescending { it.updatedAtMs }
    }
    var showCreate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<UserPlaylist?>(null) }
    var deleteTarget by remember { mutableStateOf<UserPlaylist?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 24.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.library_title),
                style = MaterialTheme.typography.displayMedium,
                color = Cream,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onSettingsClick) {
                Icon(
                    painter = painterResource(R.drawable.ic_settings),
                    contentDescription = stringResource(R.string.library_settings),
                    tint = Cream,
                    modifier = Modifier.size(22.dp),
                )
            }
            IconButton(onClick = { showCreate = true }) {
                Icon(
                    painter = painterResource(R.drawable.ic_add),
                    contentDescription = stringResource(R.string.library_create_playlist),
                    tint = Gold,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "summary") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SummaryCard(
                        title = stringResource(R.string.library_favorites),
                        count = pluralStringResource(
                            R.plurals.search_results_count,
                            library.favorites.size,
                            library.favorites.size,
                        ),
                        iconRes = R.drawable.ic_favorite,
                        onClick = onFavoritesClick,
                        modifier = Modifier.weight(1f),
                    )
                    SummaryCard(
                        title = stringResource(R.string.library_recent),
                        count = pluralStringResource(
                            R.plurals.search_results_count,
                            recent.size,
                            recent.size,
                        ),
                        iconRes = R.drawable.ic_queue_music,
                        onClick = onRecentClick,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            item(key = "most-played") {
                SummaryCard(
                    title = stringResource(R.string.library_most_played),
                    count = pluralStringResource(
                        R.plurals.search_results_count,
                        mostPlayed.size,
                        mostPlayed.size,
                    ),
                    iconRes = R.drawable.ic_music_note,
                    onClick = onMostPlayedClick,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item(key = "playlists-title") {
                Text(
                    text = stringResource(R.string.library_my_playlists),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = Cream,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }

            if (library.playlists.isEmpty()) {
                item(key = "playlists-empty") {
                    Text(
                        text = stringResource(R.string.library_empty_playlists),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                        modifier = Modifier.padding(vertical = 18.dp),
                    )
                }
            } else {
                items(sortedPlaylists, key = { it.id }) { playlist ->
                    PlaylistRow(
                        playlist = playlist,
                        onClick = { onPlaylistClick(playlist.id) },
                        onRename = { renameTarget = playlist },
                        onDelete = { deleteTarget = playlist },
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
private fun SummaryCard(
    title: String,
    count: String,
    iconRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = InkElevated,
        border = BorderStroke(1.dp, Hairline),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Surface(
                shape = CircleShape,
                color = Gold.copy(alpha = 0.12f),
                contentColor = Gold,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    modifier = Modifier.padding(10.dp).size(24.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Cream,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = count,
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                maxLines = 1,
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
    val updatedText = remember(playlist.updatedAtMs) {
        DateFormat.getDateInstance(DateFormat.MEDIUM, Locale("id", "ID"))
            .format(Date(playlist.updatedAtMs))
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArtwork(
            url = playlist.tracks.firstOrNull()?.artworkUrl,
            modifier = Modifier.size(56.dp),
            cornerRadius = 12.dp,
            placeholderIconSize = 22.dp,
        )
        Spacer(Modifier.width(13.dp))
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
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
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
