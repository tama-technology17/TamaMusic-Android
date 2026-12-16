package com.tamamusic.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.graphics.Brush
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
import com.tamamusic.domain.model.versionLabel
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkRaised
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.TamaRadius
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
    val onToggleDownload: ((Track) -> Unit)? = null,
) {
    val hasAny: Boolean
        get() = onToggleFavorite != null || onAddToPlaylist != null || onPlayNext != null ||
            onAddToQueue != null || onDislikeTrack != null || onDislikeArtist != null ||
            onShare != null || onRemoveFromCollection != null || onToggleDownload != null
}

val LocalFavoriteIds = staticCompositionLocalOf<Set<String>> { emptySet() }
val LocalDownloadedIds = staticCompositionLocalOf<Set<String>> { emptySet() }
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
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
            )
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (artworkUrl != null) {
            TrackArtwork(
                url = artworkUrl,
                modifier = Modifier.size(46.dp),
                cornerRadius = 23.dp,
                placeholderIconSize = 18.dp,
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            if (eyebrow != null) {
                Text(
                    text = eyebrow.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Gold.copy(alpha = 0.9f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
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
        if (onClick != null) {
            Spacer(Modifier.width(8.dp))
            Icon(
                painter = painterResource(R.drawable.ic_arrow_forward),
                contentDescription = null,
                tint = Muted,
                modifier = Modifier.size(18.dp),
            )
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
    val isDownloaded = track.id in LocalDownloadedIds.current
    val artworkShape = RoundedCornerShape(TamaRadius.md)
    val interaction = remember { MutableInteractionSource() }

    Column(
        modifier = modifier
            .width(width)
            .pressScale(interaction)
            .clip(RoundedCornerShape(TamaRadius.lg))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(bottom = 4.dp),
    ) {
        Box {
            TrackArtwork(
                url = track.artworkUrl,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                cornerRadius = TamaRadius.md,
                placeholderIconSize = 36.dp,
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(artworkShape)
                    .background(
                        Brush.verticalGradient(
                            0.55f to Color.Transparent,
                            1f to Ink.copy(alpha = 0.42f),
                        ),
                    ),
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .border(2.dp, Gold, artworkShape),
                )
            }
            if (isDownloaded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(9.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Ink.copy(alpha = 0.62f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_check_circle),
                        contentDescription = stringResource(R.string.track_downloaded),
                        tint = Gold,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            val favoriteAction = effectiveActions?.onToggleFavorite
            if (favoriteAction != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Ink.copy(alpha = 0.52f))
                        .clickable { favoriteAction(track) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_favorite),
                        contentDescription = stringResource(
                            if (effectiveFavorite) R.string.track_menu_remove_favorite
                            else R.string.track_menu_add_favorite,
                        ),
                        tint = if (effectiveFavorite) Gold else Cream,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            val playAction = onTogglePlayPause ?: onClick
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(9.dp)
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (isCurrent) Gold else Ink.copy(alpha = 0.62f))
                    .border(
                        1.dp,
                        if (isCurrent) Gold else Color.White.copy(alpha = 0.16f),
                        CircleShape,
                    )
                    .clickable(onClick = playAction),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(
                        if (isCurrent && isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                    ),
                    contentDescription = stringResource(
                        if (isCurrent && isPlaying) R.string.player_pause else R.string.player_play,
                    ),
                    tint = if (isCurrent) Ink else Cream,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = if (isCurrent) Gold else Cream,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 3.dp),
        )
        Spacer(Modifier.height(3.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 3.dp),
        ) {
            Text(
                text = track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            track.versionLabel()?.let { label ->
                Spacer(Modifier.width(5.dp))
                VersionBadge(label = label)
            }
        }
    }
}

@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    artworkSize: Dp = 54.dp,
    artworkCorner: Dp = TamaRadius.sm,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    actions: TrackActions? = null,
    isFavorite: Boolean? = null,
    index: Int? = null,
    showVersionBadge: Boolean = false,
    /** Playlist rows hide the inline heart (favorite lives on swipe/menu). */
    showFavoriteButton: Boolean = true,
    /** Drag-reorder handle modifier supplied by a reorderable item scope. */
    dragHandleModifier: Modifier? = null,
) {
    val effectiveActions = actions ?: LocalTrackActions.current
    val effectiveFavorite = isFavorite ?: (track.id in LocalFavoriteIds.current)
    val isDownloaded = track.id in LocalDownloadedIds.current
    var menuExpanded by remember(track.id) { mutableStateOf(false) }
    val subtitle = listOfNotNull(track.artist, track.album).joinToString(" · ")
    val background by animateColorAsState(
        targetValue = if (isCurrent) Gold.copy(alpha = 0.07f) else Color.Transparent,
        animationSpec = androidx.compose.animation.core.tween(220),
        label = "row-background",
    )
    val rowShape = RoundedCornerShape(TamaRadius.md)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            Text(
                text = index.toString().padStart(2, '0'),
                style = MaterialTheme.typography.labelMedium,
                color = if (isCurrent) Gold else Muted.copy(alpha = 0.7f),
                modifier = Modifier.width(28.dp),
            )
        }
        Box {
            TrackArtwork(
                url = track.artworkUrl,
                modifier = Modifier.size(artworkSize),
                cornerRadius = artworkCorner,
                placeholderIconSize = 20.dp,
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(artworkCorner))
                        .background(Ink.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center,
                ) {
                    PlayingBars()
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                    ),
                    color = if (isCurrent) Gold else Cream,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (track.explicit) {
                    Spacer(Modifier.width(5.dp))
                    ExplicitBadge()
                }
                if (showVersionBadge) {
                    track.versionLabel()?.let { label ->
                        Spacer(Modifier.width(5.dp))
                        VersionBadge(label = label)
                    }
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (isDownloaded) {
            Icon(
                painter = painterResource(R.drawable.ic_check_circle),
                contentDescription = stringResource(R.string.track_downloaded),
                tint = Muted,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        if (isCurrent) {
            PlayingBars()
            Spacer(Modifier.width(8.dp))
        } else {
            val duration = formatDuration(track.durationSeconds)
            if (duration.isNotEmpty()) {
                Text(
                    text = duration,
                    style = MaterialTheme.typography.labelMedium,
                    color = Muted.copy(alpha = 0.8f),
                )
                Spacer(Modifier.width(4.dp))
            }
        }
        val favoriteAction = if (showFavoriteButton) effectiveActions?.onToggleFavorite else null
        if (favoriteAction != null) {
            IconButton(onClick = { favoriteAction(track) }, modifier = Modifier.size(38.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_favorite),
                    contentDescription = stringResource(
                        if (effectiveFavorite) R.string.track_menu_remove_favorite
                        else R.string.track_menu_add_favorite,
                    ),
                    tint = if (effectiveFavorite) Gold else Muted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        // Playlist reorder handle (shown only where a drag scope supplies it).
        // Removal lives on swipe-left + the overflow menu, not an inline icon.
        dragHandleModifier?.let { handleModifier ->
            Box(
                modifier = Modifier.size(38.dp).then(handleModifier),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_drag_handle),
                    contentDescription = stringResource(R.string.playlist_drag_handle),
                    tint = Muted.copy(alpha = 0.8f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (effectiveActions?.hasAny == true) {
            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(38.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more_vert),
                        contentDescription = stringResource(R.string.track_menu_more),
                        tint = Muted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                TrackOverflowMenu(
                    track = track,
                    actions = effectiveActions,
                    isFavorite = effectiveFavorite,
                    isDownloaded = isDownloaded,
                    expanded = menuExpanded,
                    onDismiss = { menuExpanded = false },
                )
            }
        }
    }
}

@Composable
fun VersionBadge(
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = Gold.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, Gold.copy(alpha = 0.28f)),
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.5.sp,
                letterSpacing = 0.8.sp,
            ),
            color = Gold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun TrackOverflowMenu(
    track: Track,
    actions: TrackActions,
    isFavorite: Boolean,
    isDownloaded: Boolean,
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
                            if (isFavorite) R.string.track_menu_remove_favorite
                            else R.string.track_menu_add_favorite,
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
        actions.onToggleDownload?.let { action ->
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (isDownloaded) R.string.track_menu_remove_download
                            else R.string.track_menu_download,
                        ),
                    )
                },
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
        listOf(8, 15, 11).forEachIndexed { index, height ->
            val animated by animateFloatAsState(
                targetValue = if (index == 1) 1f else 0.72f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow,
                ),
                label = "bar-$index",
            )
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height((height * animated).dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (index == 1) Gold else Gold.copy(alpha = 0.7f)),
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
            .background(Color.White.copy(alpha = 0.16f)),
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
    GlassPanel(
        modifier = modifier
            .fillMaxWidth()
            .clickableWithoutRipple(onClick),
        shape = CircleShape,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = 16.dp,
            vertical = 14.dp,
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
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
