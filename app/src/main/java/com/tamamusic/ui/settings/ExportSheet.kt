package com.tamamusic.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamamusic.R
import com.tamamusic.data.local.LibraryData
import com.tamamusic.data.local.TransferFormat
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.components.GoldPillButton
import com.tamamusic.ui.components.SectionEyebrow
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.components.clickableWithoutRipple
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.TamaRadius

/** What the user picked in the export sheet. The caller turns this into
 *  concrete SAF writes (one CSV, or one M3U file per source playlist). */
data class ExportSelection(
    /** Track ids chosen one-by-one (empty when a whole-source mode won). */
    val trackIds: Set<String>,
    val includeFavorites: Boolean,
    val playlistIds: Set<String>,
    val format: TransferFormat,
)

/**
 * Selective export picker: per-playlist multi-select, per-song selection
 * with search, favorites, or everything — then CSV/M3U format choice.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(
    library: LibraryData,
    onDismiss: () -> Unit,
    onConfirm: (ExportSelection) -> Unit,
) {
    var mode by remember { mutableStateOf(ExportMode.PLAYLISTS) }
    var selectedPlaylistIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedTrackIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var includeFavorites by remember { mutableStateOf(false) }
    var includeAll by remember { mutableStateOf(false) }
    var format by remember { mutableStateOf(TransferFormat.CSV) }
    var query by remember { mutableStateOf("") }

    val allTracks = remember(library) {
        val byId = LinkedHashMap<String, Track>()
        library.favorites.forEach { byId.putIfAbsent(it.id, it) }
        library.playlists.forEach { playlist ->
            playlist.tracks.forEach { byId.putIfAbsent(it.id, it) }
        }
        byId.values.toList()
    }
    val visibleTracks = remember(allTracks, query) {
        val q = query.trim().lowercase()
        if (q.isBlank()) {
            allTracks
        } else {
            allTracks.filter { track ->
                track.title.lowercase().contains(q) || track.artist.lowercase().contains(q)
            }
        }
    }

    val selectedCount = when {
        includeAll -> library.favorites.size + library.playlists.sumOf { it.tracks.size }
        mode == ExportMode.PLAYLISTS -> {
            val fromPlaylists = library.playlists
                .filter { it.id in selectedPlaylistIds }
                .sumOf { it.tracks.size }
            fromPlaylists + if (includeFavorites) library.favorites.size else 0
        }
        mode == ExportMode.SONGS -> selectedTrackIds.size +
            if (includeFavorites && !includeAll) library.favorites.size else 0
        else -> if (includeFavorites) library.favorites.size else 0
    }
    val canContinue = selectedCount > 0

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = InkElevated,
        contentColor = Cream,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(Cream.copy(alpha = 0.25f)),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column {
                SectionEyebrow(text = stringResource(R.string.settings_group_transfer))
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.transfer_export_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = Cream,
                )
            }

            // Mode tabs
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExportModeTab(
                    label = stringResource(R.string.transfer_export_playlists),
                    selected = mode == ExportMode.PLAYLISTS && !includeAll,
                    onClick = {
                        mode = ExportMode.PLAYLISTS; includeAll = false; includeFavorites = false
                    },
                    modifier = Modifier.weight(1f),
                )
                ExportModeTab(
                    label = stringResource(R.string.transfer_export_songs),
                    selected = mode == ExportMode.SONGS && !includeAll,
                    onClick = {
                        mode = ExportMode.SONGS; includeAll = false; includeFavorites = false
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExportCheckRow(
                    label = stringResource(R.string.transfer_export_favorites),
                    checked = includeFavorites,
                    onCheckedChange = { includeFavorites = it; if (it) includeAll = false },
                    modifier = Modifier.weight(1f),
                )
                ExportCheckRow(
                    label = stringResource(R.string.transfer_export_all),
                    checked = includeAll,
                    onCheckedChange = { includeAll = it; if (it) includeFavorites = false },
                    modifier = Modifier.weight(1f),
                )
            }

            when {
                includeAll -> {
                    Text(
                        text = stringResource(R.string.settings_transfer_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                }
                mode == ExportMode.PLAYLISTS -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(library.playlists, key = { "pl-${it.id}" }) { playlist ->
                            val checked = playlist.id in selectedPlaylistIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(TamaRadius.md))
                                    .background(Cream.copy(alpha = 0.05f))
                                    .clickableWithoutRipple {
                                        selectedPlaylistIds = if (checked) {
                                            selectedPlaylistIds - playlist.id
                                        } else {
                                            selectedPlaylistIds + playlist.id
                                        }
                                    }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TrackArtwork(
                                    url = playlist.tracks.firstOrNull()?.artworkUrl,
                                    modifier = Modifier.size(44.dp),
                                    cornerRadius = TamaRadius.sm,
                                    placeholderIconSize = 18.dp,
                                )
                                Spacer(Modifier.size(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = playlist.name,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = Cream,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = pluralStringResource(
                                            R.plurals.search_results_count,
                                            playlist.tracks.size,
                                            playlist.tracks.size,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Muted,
                                    )
                                }
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        selectedPlaylistIds = if (it) {
                                            selectedPlaylistIds + playlist.id
                                        } else {
                                            selectedPlaylistIds - playlist.id
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = Gold,
                                        uncheckedColor = Muted,
                                        checkmarkColor = Ink,
                                    ),
                                )
                            }
                        }
                    }
                }
                mode == ExportMode.SONGS -> {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.transfer_export_search_hint),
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
                    Text(
                        text = stringResource(R.string.transfer_export_select_all),
                        style = MaterialTheme.typography.labelLarge,
                        color = Gold,
                        modifier = Modifier.clickableWithoutRipple {
                            selectedTrackIds = visibleTracks.map { it.id }.toSet()
                        },
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(visibleTracks, key = { "song-${it.id}" }) { track ->
                            val checked = track.id in selectedTrackIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickableWithoutRipple {
                                        selectedTrackIds = if (checked) {
                                            selectedTrackIds - track.id
                                        } else {
                                            selectedTrackIds + track.id
                                        }
                                    }
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TrackArtwork(
                                    url = track.artworkUrl,
                                    modifier = Modifier.size(44.dp),
                                    cornerRadius = TamaRadius.sm,
                                    placeholderIconSize = 18.dp,
                                )
                                Spacer(Modifier.size(11.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = Cream,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = track.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        selectedTrackIds = if (it) {
                                            selectedTrackIds + track.id
                                        } else {
                                            selectedTrackIds - track.id
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = Gold,
                                        uncheckedColor = Muted,
                                        checkmarkColor = Ink,
                                    ),
                                )
                            }
                        }
                    }
                }
                else -> {
                    Text(
                        text = stringResource(R.string.transfer_hidden_none).let {
                            if (library.favorites.isEmpty()) it else ""
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                }
            }

            // Format choice
            SectionEyebrow(text = stringResource(R.string.transfer_export_format))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExportModeTab(
                    label = "CSV",
                    selected = format == TransferFormat.CSV,
                    onClick = { format = TransferFormat.CSV },
                    modifier = Modifier.weight(1f),
                )
                ExportModeTab(
                    label = "M3U",
                    selected = format == TransferFormat.M3U,
                    onClick = { format = TransferFormat.M3U },
                    modifier = Modifier.weight(1f),
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.transfer_export_selected, selectedCount),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (canContinue) Gold else Muted,
                    modifier = Modifier.weight(1f),
                )
                GoldPillButton(
                    text = stringResource(R.string.transfer_export_continue),
                    onClick = {
                        if (!canContinue) return@GoldPillButton
                        onConfirm(
                            ExportSelection(
                                trackIds = if (mode == ExportMode.SONGS && !includeAll) {
                                    selectedTrackIds
                                } else {
                                    emptySet()
                                },
                                includeFavorites = includeFavorites || includeAll,
                                playlistIds = when {
                                    includeAll -> library.playlists.map { it.id }.toSet()
                                    mode == ExportMode.PLAYLISTS -> selectedPlaylistIds
                                    else -> emptySet()
                                },
                                format = format,
                            ),
                        )
                    },
                    iconRes = R.drawable.ic_arrow_forward,
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

private enum class ExportMode {
    PLAYLISTS,
    SONGS,
}

@Composable
private fun ExportModeTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (selected) Gold else Cream.copy(alpha = 0.07f))
            .clickableWithoutRipple(onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            ),
            color = if (selected) Ink else Cream,
            maxLines = 1,
        )
    }
}

@Composable
private fun ExportCheckRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(TamaRadius.md))
            .background(Cream.copy(alpha = 0.05f))
            .clickableWithoutRipple { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = Gold,
                uncheckedColor = Muted,
                checkmarkColor = Ink,
            ),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = Cream,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
