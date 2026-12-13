package com.tamamusic.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamamusic.R
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.Muted
import com.tamamusic.util.formatDuration

data class TrackActions(
    val onToggleFavorite: ((Track) -> Unit)? = null,
    val onAddToPlaylist: ((Track) -> Unit)? = null,
    val onPlayNext: ((Track) -> Unit)? = null,
    val onAddToQueue: ((Track) -> Unit)? = null,
    val onDislikeTrack: ((Track) -> Unit)? = null,
    val onDislikeArtist: ((Track) -> Unit)? = null,
    val onShare: ((Track) -> Unit)? = null,
    val onRemoveFromCollection: ((Track) -> Unit)? = null,
) {
    val hasAny: Boolean
        get() = onToggleFavorite != null || onAddToPlaylist != null || onPlayNext != null ||
            onAddToQueue != null || onDislikeTrack != null || onDislikeArtist != null ||
            onShare != null || onRemoveFromCollection != null
}

val LocalFavoriteIds = staticCompositionLocalOf<Set<String>> { emptySet() }
val LocalTrackActions = staticCompositionLocalOf<TrackActions?> { null }

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    subtitle: String? = null,
    artworkUrl: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 20.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (artworkUrl != null) {
            TrackArtwork(
                url = artworkUrl,
                modifier = Modifier.size(44.dp),
                cornerRadius = 22.dp,
                placeholderIconSize = 18.dp,
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            if (eyebrow != null) {
                Text(
                    text = eyebrow,
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 22.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = Cream,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun TrackCard(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 164.dp,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    onTogglePlayPause: (() -> Unit)? = null,
    actions: TrackActions? = null,
    isFavorite: Boolean? = null,
) {
    val effectiveActions = actions ?: LocalTrackActions.current
    val effectiveFavorite = isFavorite ?: (track.id in LocalFavoriteIds.current)
    val artworkShape = RoundedCornerShape(16.dp)

    Column(
        modifier = modifier
            .width(width)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(bottom = 4.dp),
    ) {
        Box {
            TrackArtwork(
                url = track.artworkUrl,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                cornerRadius = 16.dp,
                placeholderIconSize = 36.dp,
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .border(2.dp, Gold, artworkShape),
                )
            }
            val favoriteAction = effectiveActions?.onToggleFavorite
            if (favoriteAction != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Ink.copy(alpha = 0.55f))
                        .clickable { favoriteAction(track) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_favorite),
                        contentDescription = stringResource(
                            if (effectiveFavorite) R.string.track_menu_remove_favorite else R.string.track_menu_add_favorite,
                        ),
                        tint = if (effectiveFavorite) Gold else Cream,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            if (isCurrent && onTogglePlayPause != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Gold)
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                        contentDescription = stringResource(
                            if (isPlaying) R.string.player_pause else R.string.player_play,
                        ),
                        tint = Ink,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = track.title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = if (isCurrent) Gold else Cream,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = track.artist,
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    artworkSize: Dp = 52.dp,
    artworkCorner: Dp = 12.dp,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    actions: TrackActions? = null,
    isFavorite: Boolean? = null,
) {
    val effectiveActions = actions ?: LocalTrackActions.current
    val effectiveFavorite = isFavorite ?: (track.id in LocalFavoriteIds.current)
    var menuExpanded by remember(track.id) { mutableStateOf(false) }
    val subtitle = listOfNotNull(
        track.artist,
        track.album,
    ).joinToString(" · ")
    val rowShape = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(if (isCurrent) Gold.copy(alpha = 0.07f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArtwork(
            url = track.artworkUrl,
            modifier = Modifier.size(artworkSize),
            cornerRadius = artworkCorner,
            placeholderIconSize = 20.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                ),
                color = if (isCurrent) Gold else Cream,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (track.explicit) {
                    ExplicitBadge()
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        if (isCurrent) {
            PlayingBars()
        } else {
            val duration = formatDuration(track.durationSeconds)
            if (duration.isNotEmpty()) {
                Text(
                    text = duration,
                    style = MaterialTheme.typography.labelMedium,
                    color = Muted.copy(alpha = 0.85f),
                )
            }
        }
        val favoriteAction = effectiveActions?.onToggleFavorite
        if (favoriteAction != null) {
            IconButton(onClick = { favoriteAction(track) }, modifier = Modifier.size(40.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_favorite),
                    contentDescription = stringResource(
                        if (effectiveFavorite) R.string.track_menu_remove_favorite else R.string.track_menu_add_favorite,
                    ),
                    tint = if (effectiveFavorite) Gold else Muted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (effectiveActions?.hasAny == true) {
            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more_vert),
                        contentDescription = stringResource(R.string.track_menu_more),
                        tint = Muted,
                        modifier = Modifier.size(20.dp),
                    )
                }
                TrackOverflowMenu(
                    track = track,
                    actions = effectiveActions,
                    isFavorite = effectiveFavorite,
                    expanded = menuExpanded,
                    onDismiss = { menuExpanded = false },
                )
            }
        }
    }
}

@Composable
private fun TrackOverflowMenu(
    track: Track,
    actions: TrackActions,
    isFavorite: Boolean,
    expanded: Boolean,
    onDismiss: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        actions.onPlayNext?.let { action ->
            DropdownMenuItem(
                text = { Text(stringResource(R.string.track_menu_play_next)) },
                onClick = { action(track); onDismiss() },
            )
        }
        actions.onAddToQueue?.let { action ->
            DropdownMenuItem(
                text = { Text(stringResource(R.string.track_menu_add_queue)) },
                onClick = { action(track); onDismiss() },
            )
        }
        actions.onToggleFavorite?.let { action ->
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (isFavorite) R.string.track_menu_remove_favorite else R.string.track_menu_add_favorite,
                        ),
                    )
                },
                onClick = { action(track); onDismiss() },
            )
        }
        actions.onAddToPlaylist?.let { action ->
            DropdownMenuItem(
                text = { Text(stringResource(R.string.track_menu_add_playlist)) },
                onClick = { action(track); onDismiss() },
            )
        }
        actions.onRemoveFromCollection?.let { action ->
            DropdownMenuItem(
                text = { Text(stringResource(R.string.track_menu_remove_collection)) },
                onClick = { action(track); onDismiss() },
            )
        }
        actions.onDislikeTrack?.let { action ->
            DropdownMenuItem(
                text = { Text(stringResource(R.string.track_menu_dislike_track)) },
                onClick = { action(track); onDismiss() },
            )
        }
        actions.onDislikeArtist?.let { action ->
            DropdownMenuItem(
                text = { Text(stringResource(R.string.track_menu_dislike_artist)) },
                onClick = { action(track); onDismiss() },
            )
        }
        actions.onShare?.let { action ->
            DropdownMenuItem(
                text = { Text(stringResource(R.string.track_menu_share)) },
                onClick = { action(track); onDismiss() },
            )
        }
    }
}

@Composable
private fun PlayingBars(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        listOf(10, 16, 12).forEach { height ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(height.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Gold),
            )
        }
    }
}

@Composable
private fun ExplicitBadge() {
    Box(
        modifier = Modifier
            .size(15.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Color.White.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "E",
            color = Cream,
            fontSize = 9.sp,
            lineHeight = 9.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun SearchEntry(
    hint: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = InkElevated,
        border = BorderStroke(1.dp, Hairline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_search),
                contentDescription = null,
                tint = Muted,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = hint,
                style = MaterialTheme.typography.bodyLarge,
                color = Muted,
                maxLines = 1,
            )
        }
    }
}
