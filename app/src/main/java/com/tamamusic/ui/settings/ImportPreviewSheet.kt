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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamamusic.R
import com.tamamusic.data.local.ImportDestination
import com.tamamusic.data.local.ImportMatchKind
import com.tamamusic.data.local.ImportPreviewRow
import com.tamamusic.data.local.LibraryData
import com.tamamusic.ui.components.GhostPillButton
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
import com.tamamusic.ui.theme.SuccessGreen
import com.tamamusic.ui.theme.ErrorRed
import com.tamamusic.ui.theme.TamaRadius

private enum class DestinationChoice {
    NEW_PLAYLIST,
    EXISTING_PLAYLIST,
    FAVORITES,
}

/**
 * Preview of a pending import: per-row match status with checkboxes, a
 * destination chooser (new playlist / existing playlist / favorites), and
 * the confirm action. Matching itself runs in the caller; this sheet only
 * reflects [rows] and [progress].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportPreviewSheet(
    library: LibraryData,
    defaultNewPlaylistName: String,
    rows: List<ImportPreviewRow>,
    matching: Boolean,
    matchDone: Int,
    matchTotal: Int,
    matchingTitle: String = "",
    matchingArtist: String = "",
    onCancelMatching: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (tracks: List<com.tamamusic.domain.model.Track>, destination: ImportDestination) -> Unit,
) {
    var selected by remember(rows) {
        mutableStateOf(
            rows.mapIndexedNotNull { index, row ->
                if (row.isFound && !row.duplicateInFile) index else null
            }.toSet(),
        )
    }
    // Recompute indices against the unfiltered list so toggles survive
    // search filtering (rows.indexOf is only a fallback).
    fun originalIndexOf(row: ImportPreviewRow): Int = rows.indexOf(row)
    var choice by remember { mutableStateOf(DestinationChoice.NEW_PLAYLIST) }
    var newName by remember(defaultNewPlaylistName) { mutableStateOf(defaultNewPlaylistName) }
    var existingPlaylistId by remember(library.playlists) {
        mutableStateOf(library.playlists.firstOrNull()?.id)
    }
    var query by remember { mutableStateOf("") }

    // A resolved track that already lives in the chosen destination is a
    // duplicate for that destination (new playlists never collide).
    val destinationIds: Set<String> = remember(choice, existingPlaylistId, library) {
        when (choice) {
            DestinationChoice.FAVORITES -> library.favorites.map { it.id }.toSet()
            DestinationChoice.EXISTING_PLAYLIST -> library.playlists
                .firstOrNull { it.id == existingPlaylistId }
                ?.tracks?.map { it.id }?.toSet().orEmpty()
            DestinationChoice.NEW_PLAYLIST -> emptySet()
        }
    }

    val visibleRows = remember(rows, query) {
        val q = query.trim().lowercase()
        if (q.isBlank()) {
            rows
        } else {
            rows.filter { row ->
                row.track.title.lowercase().contains(q) ||
                    row.track.artist.lowercase().contains(q)
            }
        }
    }
    val foundCount = rows.count { it.isFound }
    // Count what would actually be imported: resolved, non-duplicate tracks.
    val effectiveCount = remember(rows, selected, destinationIds) {
        selected.mapNotNull { rows.getOrNull(it)?.track }
            .filter { it.id !in destinationIds }
            .distinctBy { it.id }
            .size
    }
    val canConfirm = !matching && effectiveCount > 0 && rows.isNotEmpty() &&
        (choice != DestinationChoice.EXISTING_PLAYLIST || !existingPlaylistId.isNullOrBlank())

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
                    text = stringResource(R.string.transfer_import_preview_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = Cream,
                )
            }

            if (matching) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(
                            R.string.transfer_import_matching,
                            matchDone,
                            matchTotal.coerceAtLeast(1),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                    if (matchingTitle.isNotBlank()) {
                        Text(
                            text = listOf(matchingTitle, matchingArtist)
                                .filter { it.isNotBlank() }
                                .joinToString(" — "),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = Gold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    LinearProgressIndicator(
                        progress = {
                            if (matchTotal > 0) matchDone.toFloat() / matchTotal.toFloat() else 0f
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        color = Gold,
                        trackColor = Cream.copy(alpha = 0.12f),
                    )
                    GhostPillButton(
                        text = stringResource(R.string.transfer_import_cancel),
                        onClick = onCancelMatching,
                    )
                }
            }

            if (rows.isNotEmpty()) {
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            R.string.transfer_status_found,
                        ) + " $foundCount/" + rows.size,
                        style = MaterialTheme.typography.labelLarge,
                        color = Gold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(R.string.transfer_import_select_found),
                        style = MaterialTheme.typography.labelLarge,
                        color = Gold,
                        modifier = Modifier.clickableWithoutRipple {
                            selected = rows.mapIndexedNotNull { index, row ->
                                if (row.isFound && !row.duplicateInFile) index else null
                            }.toSet()
                        },
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(
                    items = visibleRows,
                    key = { index, row -> "imp-${originalIndexOf(row)}-$index" },
                ) { _, row ->
                    val originalIndex = originalIndexOf(row)
                    val duplicateVsDestination = row.isFound &&
                        row.track.id in destinationIds
                    val checked = originalIndex in selected && !duplicateVsDestination
                    val canCheck = row.isFound && !row.duplicateInFile &&
                        !duplicateVsDestination
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (canCheck) {
                                    Modifier.clickableWithoutRipple {
                                        selected = if (checked) {
                                            selected - originalIndex
                                        } else {
                                            selected + originalIndex
                                        }
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TrackArtwork(
                            url = row.track.artworkUrl,
                            modifier = Modifier.size(44.dp),
                            cornerRadius = TamaRadius.sm,
                            placeholderIconSize = 18.dp,
                        )
                        Spacer(Modifier.size(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = row.track.title.ifBlank { row.source.title },
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = Cream,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            StatusLine(
                                row = row,
                                forceDuplicate = duplicateVsDestination,
                            )
                        }
                        if (canCheck) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selected = if (it) {
                                        selected + originalIndex
                                    } else {
                                        selected - originalIndex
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

            if (!matching && rows.isNotEmpty()) {
                SectionEyebrow(text = stringResource(R.string.transfer_import_destination))
                DestinationRow(
                    label = stringResource(R.string.transfer_import_new_playlist),
                    selected = choice == DestinationChoice.NEW_PLAYLIST,
                    onClick = { choice = DestinationChoice.NEW_PLAYLIST },
                )
                if (choice == DestinationChoice.NEW_PLAYLIST) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = {
                            Text(
                                text = stringResource(R.string.transfer_import_new_name),
                                color = Muted,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(TamaRadius.md),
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
                if (library.playlists.isNotEmpty()) {
                DestinationRow(
                    label = stringResource(R.string.transfer_import_existing_playlist),
                    selected = choice == DestinationChoice.EXISTING_PLAYLIST,
                    onClick = { choice = DestinationChoice.EXISTING_PLAYLIST },
                )
                if (choice == DestinationChoice.EXISTING_PLAYLIST) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        itemsIndexed(library.playlists, key = { _, p -> "dest-${p.id}" }) { _, playlist ->
                            DestinationRow(
                                label = playlist.name,
                                selected = existingPlaylistId == playlist.id,
                                onClick = { existingPlaylistId = playlist.id },
                            )
                        }
                    }
                }
                }
                DestinationRow(
                    label = stringResource(R.string.transfer_import_favorites),
                    selected = choice == DestinationChoice.FAVORITES,
                    onClick = { choice = DestinationChoice.FAVORITES },
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.transfer_export_selected, effectiveCount),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (canConfirm) Gold else Muted,
                    modifier = Modifier.weight(1f),
                )
                GoldPillButton(
                    text = stringResource(R.string.transfer_import_confirm),
                    onClick = {
                        if (!canConfirm) return@GoldPillButton
                        val tracks = selected.sorted()
                            .mapNotNull { rows.getOrNull(it)?.track }
                            .filter { it.id !in destinationIds }
                            .distinctBy { it.id }
                        val destination = when (choice) {
                            DestinationChoice.NEW_PLAYLIST ->
                                ImportDestination.NewPlaylist(newName.ifBlank { defaultNewPlaylistName })
                            DestinationChoice.EXISTING_PLAYLIST ->
                                ImportDestination.ExistingPlaylist(existingPlaylistId.orEmpty())
                            DestinationChoice.FAVORITES -> ImportDestination.Favorites
                        }
                        onConfirm(tracks, destination)
                    },
                    iconRes = R.drawable.ic_check_circle,
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun StatusLine(row: ImportPreviewRow, forceDuplicate: Boolean = false) {
    val (label, color) = when {
        forceDuplicate || row.duplicateInFile ->
            stringResource(R.string.transfer_status_duplicate) to Muted
        row.kind == ImportMatchKind.NOT_FOUND ->
            stringResource(R.string.transfer_status_notfound) to ErrorRed
        else -> stringResource(R.string.transfer_status_found) to SuccessGreen
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.size(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
            color = color,
        )
        val artist = row.track.artist.ifBlank { row.source.artist }
        if (artist.isNotBlank()) {
            Spacer(Modifier.size(8.dp))
            Text(
                text = artist,
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

@Composable
private fun DestinationRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickableWithoutRipple(onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(
                selectedColor = Gold,
                unselectedColor = Muted,
            ),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (selected) Cream else Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
