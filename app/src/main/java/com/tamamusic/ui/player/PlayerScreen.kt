package com.tamamusic.ui.player

import androidx.activity.compose.BackHandler
import android.view.TextureView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import androidx.media3.common.Player
import com.tamamusic.R
import com.tamamusic.domain.model.versionLabel
import com.tamamusic.player.PlayerUiState
import com.tamamusic.ui.components.RetryButton
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkRaised
import com.tamamusic.ui.theme.Muted
import com.tamamusic.util.formatMillis
import com.tamamusic.util.ArtworkUrl

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlayerScreen(
    state: PlayerUiState,
    onClose: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onRetry: () -> Unit,
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    onOpenQueue: () -> Unit = {},
    onOpenLyrics: () -> Unit = {},
    onShuffleClick: () -> Unit = {},
    onRepeatClick: () -> Unit = {},
    onSleepTimerSelected: (Int) -> Unit = {},
    onAddToPlaylist: () -> Unit = {},
    onAboutClick: () -> Unit = {},
    onLyricsSettingsClick: () -> Unit = {},
    onShareClick: (() -> Unit)? = null,
    onPlayNextClick: (() -> Unit)? = null,
    onAddToQueueClick: (() -> Unit)? = null,
    onVideoModeChange: (Boolean) -> Unit = {},
    onVideoSurfaceChanged: (TextureView?) -> Unit = {},
    positionState: State<Long>,
    modifier: Modifier = Modifier,
) {
    val track = state.currentTrack ?: return
    BackHandler(onBack = onClose)
    val effectiveDurationMs = state.durationMs.takeIf { it > 0L } ?: track.durationMs ?: 0L
    val reduceMotion = rememberReducedMotion()
    var showPlayerMenu by remember { mutableStateOf(false) }
    val normalizedTitle = track.title.trim().lowercase()
    val normalizedAlbum = track.album?.trim()?.lowercase().orEmpty()
    val showAlbum = normalizedAlbum.isNotBlank() && normalizedAlbum != normalizedTitle
    val videoStatus = videoModeStatus(
        enabled = state.videoModeEnabled,
        firstFrameRendered = state.videoFirstFrameRendered,
        notice = state.videoNotice,
    )
    // Match the real clip once its size is known; until then keep the square.
    // The size only drives the aspect ratio — visibility waits for the first
    // rendered frame so an empty texture never covers the artwork.
    val videoAspect = if (state.videoWidth > 0 && state.videoHeight > 0) {
        state.videoWidth.toFloat() / state.videoHeight.toFloat()
    } else {
        1f
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Ink)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        if (track.artworkUrl != null) {
            AsyncImage(
                model = ArtworkUrl.sized(track.artworkUrl, 1024),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(80.dp)
                    .background(Ink.copy(alpha = 0.2f)),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Ink.copy(alpha = 0.32f),
                        0.42f to Ink.copy(alpha = 0.78f),
                        1f to Ink,
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassIconButton(
                    iconRes = R.drawable.ic_chevron_down,
                    contentDescription = stringResource(R.string.player_close),
                    onClick = onClose,
                )
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.player_now_playing).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Gold.copy(alpha = 0.9f),
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .width(18.dp)
                            .height(1.dp)
                            .background(Cream.copy(alpha = 0.35f)),
                    )
                }
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(
                        onClick = { showPlayerMenu = true },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_more_vert),
                            contentDescription = stringResource(R.string.player_overflow_menu),
                            tint = Cream,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    if (showPlayerMenu) {
                        PlayerMenuSheet(
                            track = track,
                            sleepTimerMinutes = state.sleepTimerMinutes,
                            onDismiss = { showPlayerMenu = false },
                            onAddToPlaylist = {
                                showPlayerMenu = false
                                onAddToPlaylist()
                            },
                            onAbout = {
                                showPlayerMenu = false
                                onAboutClick()
                            },
                            onLyricsSettings = {
                                showPlayerMenu = false
                                onLyricsSettingsClick()
                            },
                            onSleepTimerSelected = { minutes ->
                                onSleepTimerSelected(minutes)
                                showPlayerMenu = false
                            },
                            onShare = onShareClick?.let { action ->
                                {
                                    showPlayerMenu = false
                                    action()
                                }
                            },
                            onPlayNext = onPlayNextClick?.let { action ->
                                {
                                    showPlayerMenu = false
                                    action()
                                }
                            },
                            onAddToQueue = onAddToQueueClick?.let { action ->
                                {
                                    showPlayerMenu = false
                                    action()
                                }
                            },
                        )
                    }
                }
            }

            AudioVideoSwitch(
                videoEnabled = state.videoModeEnabled,
                onModeChange = onVideoModeChange,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 2.dp, bottom = 8.dp),
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 360.dp)
                            .aspectRatio(videoAspect),
                    ) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .offset(x = 8.dp, y = 8.dp)
                                .clip(RoundedCornerShape(30.dp))
                                .background(Gold.copy(alpha = 0.10f)),
                        )
                        TrackArtwork(
                            url = track.artworkUrl,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 28.dp,
                            placeholderIconSize = 72.dp,
                            requestSizePx = 1024,
                        )
                        if (videoStatus == VideoModeStatus.PREPARING || videoStatus == VideoModeStatus.READY) {
                            VideoSurface(
                                visible = videoStatus == VideoModeStatus.READY,
                                onSurfaceChanged = onVideoSurfaceChanged,
                                modifier = Modifier
                                    .matchParentSize()
                                    .clip(RoundedCornerShape(28.dp)),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clip(RoundedCornerShape(28.dp))
                                .background(
                                    Brush.verticalGradient(
                                        0.72f to Color.Transparent,
                                        1f to Ink.copy(alpha = 0.3f),
                                    ),
                                ),
                        )
                    }
                    when (videoStatus) {
                        VideoModeStatus.PREPARING -> {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.player_video_preparing),
                                style = MaterialTheme.typography.labelSmall,
                                color = Muted,
                            )
                        }

                        VideoModeStatus.UNAVAILABLE -> {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = state.videoNotice.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = Muted,
                            )
                        }

                        else -> Unit
                    }
                    if (state.videoModeEnabled && state.videoDebugInfo.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = state.videoDebugInfo,
                            style = MaterialTheme.typography.labelSmall,
                            color = Muted.copy(alpha = 0.65f),
                            maxLines = 2,
                        )
                    }
                    Spacer(Modifier.height(30.dp))
                    Text(
                        text = (
                            track.versionLabel()
                                ?: stringResource(R.string.player_now_playing)
                            ).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Gold.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.headlineLarge,
                        color = Cream,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (reduceMotion) {
                            Modifier.fillMaxWidth()
                        } else {
                            Modifier
                                .fillMaxWidth()
                                .basicMarquee()
                        },
                    )
                    Spacer(Modifier.height(7.dp))
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.titleMedium,
                        color = Gold.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (showAlbum) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = track.album.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(26.dp))
                    Seekbar(
                        positionState = positionState,
                        durationMs = effectiveDurationMs,
                        bufferedMs = state.bufferedPositionMs,
                        enabled = state.errorMessage.isNullOrBlank(),
                        onSeek = onSeek,
                    )
                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        PlaybackControls(
                            state = state,
                            onTogglePlayPause = onTogglePlayPause,
                            onNext = onNext,
                            onPrevious = onPrevious,
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    PlayerActionRow(
                        state = state,
                        isFavorite = isFavorite,
                        onToggleFavorite = onToggleFavorite,
                        onOpenQueue = onOpenQueue,
                        onOpenLyrics = onOpenLyrics,
                        onShuffleClick = onShuffleClick,
                        onRepeatClick = onRepeatClick,
                    )
                    if (!state.errorMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(22.dp))
                        PlayerErrorCard(
                            message = state.errorMessage,
                            onRetry = onRetry,
                        )
                    }
                    Spacer(Modifier.height(22.dp))
                }
            }
        }
    }
}

@Composable
private fun PlayerActionRow(
    state: PlayerUiState,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLyrics: () -> Unit,
    onShuffleClick: () -> Unit,
    onRepeatClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onShuffleClick, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_shuffle),
                contentDescription = stringResource(R.string.player_shuffle),
                tint = if (state.shuffleEnabled) Gold else Muted,
                modifier = Modifier.size(21.dp),
            )
        }
        IconButton(onClick = onRepeatClick, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_repeat),
                contentDescription = stringResource(R.string.player_repeat),
                tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) Gold else Muted,
                modifier = Modifier.size(21.dp),
            )
        }
        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_favorite),
                contentDescription = stringResource(
                    if (isFavorite) R.string.track_menu_remove_favorite else R.string.track_menu_add_favorite,
                ),
                tint = if (isFavorite) Gold else Cream,
                modifier = Modifier.size(22.dp),
            )
        }
        IconButton(onClick = onOpenLyrics, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_lyrics),
                contentDescription = stringResource(R.string.player_lyrics_title),
                tint = Cream,
                modifier = Modifier.size(21.dp),
            )
        }
        IconButton(onClick = onOpenQueue, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_queue_music),
                contentDescription = stringResource(R.string.player_queue_title),
                tint = Cream,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}

@Composable
private fun Seekbar(
    positionState: State<Long>,
    durationMs: Long,
    bufferedMs: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
) {
    var draggingFraction by remember { mutableStateOf<Float?>(null) }
    val positionMs = positionState.value
    val duration = durationMs.coerceAtLeast(1L)
    val displayedPositionMs = draggingFraction?.let { (it * duration.toFloat()).toLong() } ?: positionMs
    val fraction = (displayedPositionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val bufferedFraction = (bufferedMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val seekDescription = stringResource(R.string.player_seek_position)

    Column(modifier = Modifier.fillMaxWidth()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .semantics {
                    contentDescription = seekDescription
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = displayedPositionMs.toFloat(),
                        range = 0f..durationMs.toFloat().coerceAtLeast(1f),
                    )
                }
                .pointerInput(enabled, durationMs) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val tapFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onSeek((tapFraction * duration.toFloat()).toLong())
                    }
                }
                .pointerInput(enabled, durationMs) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            draggingFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        },
                        onHorizontalDrag = { change, _ ->
                            draggingFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            change.consume()
                        },
                        onDragEnd = {
                            draggingFraction?.let { onSeek((it * duration.toFloat()).toLong()) }
                            draggingFraction = null
                        },
                        onDragCancel = { draggingFraction = null },
                    )
                },
        ) {
            val thumbSize = if (draggingFraction != null) 18.dp else 13.dp
            val thumbX = (maxWidth - thumbSize) * fraction

            if (draggingFraction != null) {
                Box(
                    modifier = Modifier
                        .offset(
                            x = (thumbX - 22.dp)
                                .coerceAtLeast(0.dp)
                                .coerceAtMost((maxWidth - 64.dp).coerceAtLeast(0.dp)),
                            y = 0.dp,
                        )
                        .clip(RoundedCornerShape(10.dp))
                        .background(InkRaised)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = formatMillis(displayedPositionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = Cream,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.14f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(bufferedFraction)
                        .height(4.dp)
                        .background(Color.White.copy(alpha = 0.32f)),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(4.dp)
                        .background(Gold),
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = thumbX)
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(if (enabled) Gold else Muted),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatMillis(displayedPositionMs),
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
            )
            Text(
                text = formatMillis(durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
            )
        }
    }
}

@Composable
private fun PlaybackControls(
    state: PlayerUiState,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        CircleIconButton(
            iconRes = R.drawable.ic_skip_previous,
            contentDescription = stringResource(R.string.player_previous),
            onClick = onPrevious,
            enabled = state.hasPrevious || state.positionMs > 3_000L,
            size = 48.dp,
            iconSize = 26.dp,
        )

        Box(
            modifier = Modifier.size(80.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (state.isBuffering) {
                CircularProgressIndicator(
                    modifier = Modifier.size(80.dp),
                    color = Gold.copy(alpha = 0.5f),
                    strokeWidth = 1.5.dp,
                )
            }
            Box(
                modifier = Modifier
                    .size(70.dp)
                    .clip(CircleShape)
                    .background(Gold)
                    .clickable(onClick = onTogglePlayPause),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(
                        if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                    ),
                    contentDescription = stringResource(
                        if (state.isPlaying) R.string.player_pause else R.string.player_play,
                    ),
                    tint = Ink,
                    modifier = Modifier.size(32.dp),
                )
            }
        }

        CircleIconButton(
            iconRes = R.drawable.ic_skip_next,
            contentDescription = stringResource(R.string.player_next),
            onClick = onNext,
            enabled = state.hasNext,
            size = 48.dp,
            iconSize = 26.dp,
        )
    }
}

@Composable
private fun GlassIconButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(InkRaised.copy(alpha = 0.72f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = Cream,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun CircleIconButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean,
    size: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = if (enabled) Cream else Muted.copy(alpha = 0.35f),
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun PlayerErrorCard(
    message: String,
    onRetry: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = InkRaised.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, Hairline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.player_error_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = Cream,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                )
            }
            Spacer(Modifier.width(12.dp))
            RetryButton(onClick = onRetry, label = stringResource(R.string.retry_short))
        }
    }
}

/**
 * Audio | Video segmented control. The active segment reads as a light pill on
 * the dark panel, so the mode is obvious without an extra icon in the top bar.
 */
@Composable
private fun AudioVideoSwitch(
    videoEnabled: Boolean,
    onModeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(percent = 50),
        color = InkRaised.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, Hairline),
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModeSegment(
                iconRes = R.drawable.ic_audio_lines,
                label = stringResource(R.string.player_mode_audio),
                selected = !videoEnabled,
                onClick = { onModeChange(false) },
            )
            ModeSegment(
                iconRes = R.drawable.ic_video_play,
                label = stringResource(R.string.player_mode_video),
                selected = videoEnabled,
                onClick = { onModeChange(true) },
            )
        }
    }
}

@Composable
private fun ModeSegment(
    iconRes: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(percent = 50)
    val contentColor = if (selected) Ink else Cream.copy(alpha = 0.72f)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) Cream else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
        )
    }
}

/**
 * Hosts the ExoPlayer video surface. The factory runs once per composition,
 * and leaving the composition detaches the surface so audio keeps playing
 * without a decoder writing to an abandoned view. The view stays transparent
 * until the first frame is rendered, so the artwork remains visible meanwhile.
 */
@Composable
private fun VideoSurface(
    visible: Boolean,
    onSurfaceChanged: (TextureView?) -> Unit,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        factory = { context ->
            TextureView(context).apply {
                alpha = if (visible) 1f else 0f
                onSurfaceChanged(this)
            }
        },
        update = { view -> view.alpha = if (visible) 1f else 0f },
        modifier = modifier,
    )
    DisposableEffect(Unit) {
        onDispose { onSurfaceChanged(null) }
    }
}
