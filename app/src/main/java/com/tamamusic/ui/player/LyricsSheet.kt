package com.tamamusic.ui.player

import android.app.Activity
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamamusic.R
import com.tamamusic.data.local.LyricsMode
import com.tamamusic.data.local.LyricsPreferences
import com.tamamusic.data.lyrics.DEFAULT_LYRICS_ORDER
import com.tamamusic.data.lyrics.LYRICS_PROVIDER_DESCRIPTORS
import com.tamamusic.data.lyrics.PROVIDER_BETTER_LYRICS
import com.tamamusic.data.lyrics.PROVIDER_INNERTUBEX
import com.tamamusic.data.lyrics.PROVIDER_LRC_RED
import com.tamamusic.data.lyrics.PROVIDER_LRCLIB
import com.tamamusic.data.lyrics.PROVIDER_LYRICS_OVH
import com.tamamusic.di.AppContainer
import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsPositioning
import com.tamamusic.domain.model.LyricsRequest
import com.tamamusic.domain.model.LyricsSyncLevel
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.components.RetryButton
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.components.rememberArtworkColor
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.Muted
import com.tamamusic.util.ArtworkUrl
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
fun LyricsFullScreen(
    container: AppContainer,
    track: Track,
    positionState: State<Long>,
    isPlaying: Boolean,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    hasNext: Boolean,
    onSeek: (Long) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val request = remember(track.id, track.title, track.artist, track.album, track.durationMs) {
        LyricsRequest(
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationMs = track.durationMs ?: 0L,
        )
    }
    val viewModel: LyricsViewModel = viewModel(
        key = "lyrics-${track.id}",
        factory = LyricsViewModel.factory(container.lyricsManager, container.lyricsStore, request),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val preferences by container.lyricsStore.preferencesFlow.collectAsStateWithLifecycle(
        initialValue = LyricsPreferences(),
    )
    var showPicker by remember(track.id) { mutableStateOf(false) }

    val offsetMs = preferences.perTrackOffsetsMs[track.id] ?: 0L
    val reduceMotion = rememberReducedMotion()

    BackHandler {
        if (showPicker) showPicker = false else onDismiss()
    }

    val activityContext = LocalContext.current
    DisposableEffect(activityContext) {
        val activity = activityContext as? Activity
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val backgroundModel = remember(track.artworkUrl, preferences.backgroundBlur, activityContext) {
        track.artworkUrl?.let { url ->
            val targetPx = preferences.backgroundBlur.artworkPx
            ImageRequest.Builder(activityContext)
                .data(ArtworkUrl.upgraded(url, targetPx))
                .size(targetPx)
                .crossfade(true)
                .build()
        }
    }
    val dominantColor = rememberArtworkColor(track.artworkUrl)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Ink),
    ) {
        if (backgroundModel != null) {
            AsyncImage(
                model = backgroundModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.25f
                        scaleY = 1.25f
                        alpha = 0.62f
                    },
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            dominantColor.copy(alpha = 0.55f),
                            Ink.copy(alpha = 0.92f),
                        ),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.22f),
                        0.30f to Color.Black.copy(alpha = 0.42f),
                        0.60f to Color.Black.copy(alpha = 0.66f),
                        1f to Color.Black.copy(alpha = 0.90f),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_down),
                        contentDescription = stringResource(R.string.lyrics_back_to_player),
                        tint = Cream,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.lyrics_pane_now_playing),
                        style = MaterialTheme.typography.labelMedium,
                        color = Gold,
                        letterSpacing = 1.sp,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${track.title} \u00b7 ${track.artist}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Cream.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            val readyDocument = (state as? LyricsUiState.Ready)?.document
            Surface(
                onClick = { showPicker = true },
                shape = CircleShape,
                color = InkElevated.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, Hairline),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_swap_horiz),
                        contentDescription = stringResource(R.string.lyrics_source_title),
                        tint = Gold,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(modifier = Modifier.size(7.dp))
                    Text(
                        text = readyDocument?.let { document ->
                            "${document.providerName} \u2022 ${levelLabel(effectiveLevel(document))}"
                        } ?: stringResource(R.string.lyrics_source_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = Cream,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))

            when (val currentState = state) {
                LyricsUiState.Loading -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = Gold,
                        strokeWidth = 2.dp,
                    )
                }

                is LyricsUiState.Error -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.player_lyrics_load_error),
                            style = MaterialTheme.typography.bodyLarge,
                            color = Cream,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = currentState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = Cream.copy(alpha = 0.75f),
                        )
                        Spacer(Modifier.height(18.dp))
                        RetryButton(onClick = { viewModel.load() })
                        Spacer(Modifier.height(10.dp))
                        TextButton(onClick = { showPicker = true }) {
                            Text(text = stringResource(R.string.lyrics_source_title))
                        }
                    }
                }

                is LyricsUiState.Ready -> {
                    LyricsControls(
                        offsetMs = offsetMs,
                        autoScroll = preferences.autoScrollEnabled,
                        onOffsetMinus = { viewModel.addOffset(-500L) },
                        onOffsetPlus = { viewModel.addOffset(500L) },
                        onResetOffset = { viewModel.resetOffset() },
                        onReload = { viewModel.load(forceRefresh = true) },
                        onToggleAutoScroll = {
                            viewModel.setAutoScrollEnabled(!preferences.autoScrollEnabled)
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    ) {
                        SyncedLyricsList(
                            document = currentState.document,
                            positionState = positionState,
                            offsetMs = offsetMs,
                            reduceMotion = reduceMotion,
                            autoScrollPreference = preferences.autoScrollEnabled,
                            onAutoScrollPreferenceChange = viewModel::setAutoScrollEnabled,
                            onSeek = onSeek,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp)
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent),
                                    ),
                                ),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp)
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f)),
                                    ),
                                ),
                        )
                    }
                    Text(
                        text = footerAttribution(currentState.document),
                        style = MaterialTheme.typography.bodySmall,
                        color = Cream.copy(alpha = 0.72f),
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(top = 10.dp, bottom = 12.dp),
                    )
                    LyricsMiniPlayer(
                        track = track,
                        positionState = positionState,
                        isPlaying = isPlaying,
                        hasNext = hasNext,
                        onTogglePlayPause = onTogglePlayPause,
                        onNext = onNext,
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }
        }

        if (showPicker) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Ink.copy(alpha = 0.98f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    ProviderPickerContent(
                        preferences = preferences,
                        trackId = track.id,
                        onBack = { showPicker = false },
                        onUseAuto = {
                            viewModel.useAuto()
                            showPicker = false
                        },
                        onChoose = { providerId, forThisTrack, allowFallback ->
                            viewModel.chooseProvider(providerId, forThisTrack, allowFallback)
                            showPicker = false
                        },
                        onMove = viewModel::moveProvider,
                        onSetEnabled = viewModel::setProviderEnabled,
                        onSetAllowFallback = viewModel::setAllowFallback,
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsControls(
    offsetMs: Long,
    autoScroll: Boolean,
    onOffsetMinus: () -> Unit,
    onOffsetPlus: () -> Unit,
    onResetOffset: () -> Unit,
    onReload: () -> Unit,
    onToggleAutoScroll: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OffsetChip(label = "−0,5", onClick = onOffsetMinus)
        TextButton(onClick = onResetOffset) {
            Text(
                text = formatOffsetLabel(offsetMs),
                style = MaterialTheme.typography.labelLarge,
                color = Cream,
            )
        }
        OffsetChip(label = "+0,5", onClick = onOffsetPlus)
        Spacer(modifier = Modifier.weight(1f))
        IconButton(onClick = onToggleAutoScroll, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_locate),
                contentDescription = stringResource(
                    if (autoScroll) R.string.lyrics_auto_scroll_on else R.string.lyrics_auto_scroll_off,
                ),
                tint = if (autoScroll) Gold else Cream.copy(alpha = 0.55f),
                modifier = Modifier.size(21.dp),
            )
        }
        IconButton(onClick = onReload, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_refresh),
                contentDescription = stringResource(R.string.lyrics_reload),
                tint = Cream,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}

private fun formatOffsetLabel(offsetMs: Long): String {
    val seconds = offsetMs / 1000.0
    val formatted = String.format(java.util.Locale("id", "ID"), "%.1f", seconds)
    return "$formatted dtk"
}

@Composable
private fun OffsetChip(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = InkElevated,
        border = BorderStroke(1.dp, Hairline),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Cream,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

private sealed interface LyricsDisplayItem {
    val key: String

    data class LineItem(val index: Int, val line: com.tamamusic.domain.model.LyricsLine) : LyricsDisplayItem {
        override val key: String = "line-$index"
    }

    data class BreakItem(val startMs: Int, val endMs: Int) : LyricsDisplayItem {
        override val key: String = "break-$startMs-$endMs"
    }
}

private fun effectiveLevel(document: LyricsDocument): LyricsSyncLevel {
    if (document.syncLevel == LyricsSyncLevel.PLAIN) return LyricsSyncLevel.PLAIN
    val timedLines = document.lines.filter { it.startMs != null }
    if (timedLines.isEmpty()) return LyricsSyncLevel.PLAIN
    val wordLines = timedLines.count { it.words.isNotEmpty() }
    if (wordLines == 0) return LyricsSyncLevel.LINE
    val coverage = wordLines.toFloat() / timedLines.size.toFloat()
    return if (coverage < 0.5f) {
        LyricsSyncLevel.LINE
    } else if (document.syncLevel == LyricsSyncLevel.SYLLABLE) {
        LyricsSyncLevel.SYLLABLE
    } else {
        LyricsSyncLevel.WORD
    }
}

private fun footerAttribution(document: LyricsDocument): String {
    val base = "Lirik dari ${document.providerName}"
    val attribution = document.attribution.orEmpty()
    val submitter = when {
        "submitted by" in attribution -> attribution.substringAfter("submitted by").trim()
        else -> ""
    }
    val url = Regex("\\((https?://[^)]+)\\)").find(attribution)?.groupValues?.get(1).orEmpty()
    val suffix = listOfNotNull(
        submitter.takeIf { it.isNotBlank() }?.let { "dikirim oleh $it" },
        url.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    return if (suffix.isNotBlank()) "$base · $suffix" else base
}

@Composable
private fun SyncedLyricsList(
    document: LyricsDocument,
    positionState: State<Long>,
    offsetMs: Long,
    reduceMotion: Boolean,
    autoScrollPreference: Boolean,
    onAutoScrollPreferenceChange: (Boolean) -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val level = remember(document) { effectiveLevel(document) }
    val isSynced = level != LyricsSyncLevel.PLAIN

    val displayItems = remember(document) {
        val items = mutableListOf<LyricsDisplayItem>()
        var previousEnd = 0
        document.lines.forEachIndexed { index, line ->
            val start = line.startMs
            if (start != null && start - previousEnd > 5_000) {
                items += LyricsDisplayItem.BreakItem(previousEnd, start)
            }
            items += LyricsDisplayItem.LineItem(index, line)
            val end = line.endMs ?: start
            if (end != null && end > previousEnd) previousEnd = end
        }
        items
    }

    // Precompute start times once per document. Untimed slots use
    // Long.MAX_VALUE so they can never become the active line.
    val startTimesMs = remember(displayItems) {
        LongArray(displayItems.size) { index ->
            when (val item = displayItems[index]) {
                is LyricsDisplayItem.BreakItem -> item.startMs.toLong()
                is LyricsDisplayItem.LineItem -> item.line.startMs?.toLong() ?: Long.MAX_VALUE
            }
        }
    }

    val activeDisplayIndex by remember(startTimesMs, positionState, offsetMs) {
        androidx.compose.runtime.derivedStateOf {
            LyricsPositioning.activeIndex(startTimesMs, positionState.value + offsetMs)
        }
    }

    val listState = rememberLazyListState()
    var followPosition by remember(document.trackId, document.providerId) {
        mutableStateOf(autoScrollPreference)
    }
    var resumeAtMs by remember(document.trackId, document.providerId) { mutableLongStateOf(0L) }

    LaunchedEffect(autoScrollPreference) {
        followPosition = autoScrollPreference
        resumeAtMs = 0L
    }

    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start && autoScrollPreference) {
                followPosition = false
                resumeAtMs = SystemClock.elapsedRealtime() + 3_500L
            }
        }
    }

    LaunchedEffect(followPosition, resumeAtMs, autoScrollPreference) {
        if (!autoScrollPreference) return@LaunchedEffect
        if (!followPosition && resumeAtMs > 0L) {
            while (SystemClock.elapsedRealtime() < resumeAtMs) {
                delay(120L)
            }
            followPosition = true
            resumeAtMs = 0L
        }
    }

    var previousActiveDisplayIndex by remember(document.trackId) { mutableStateOf(-1) }
    LaunchedEffect(activeDisplayIndex, followPosition, isSynced) {
        if (!isSynced || !followPosition || activeDisplayIndex < 0) return@LaunchedEffect
        val previous = previousActiveDisplayIndex
        previousActiveDisplayIndex = activeDisplayIndex
        val distance = if (previous >= 0) abs(activeDisplayIndex - previous) else Int.MAX_VALUE
        val viewportHeight = listState.layoutInfo.viewportSize.height
        val anchorOffset = if (viewportHeight > 0) -(viewportHeight * 0.34f).toInt() else -220
        when {
            reduceMotion || previous < 0 || distance > 8 -> {
                listState.scrollToItem(activeDisplayIndex, anchorOffset)
            }
            else -> {
                // LazyList's animateScrollToItem uses a soft spring internally;
                // the effect is cancelled automatically when the active line
                // changes again, so no stale scroll job builds up.
                listState.animateScrollToItem(activeDisplayIndex, anchorOffset)
            }
        }
    }

    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 26.dp),
        ) {
            itemsIndexed(
                items = displayItems,
                key = { _, item -> item.key },
            ) { displayIndex, item ->
                when (item) {
                    is LyricsDisplayItem.BreakItem -> {
                        BreakDots(
                            startMs = item.startMs,
                            endMs = item.endMs,
                            positionState = positionState,
                            offsetMs = offsetMs,
                        )
                    }

                    is LyricsDisplayItem.LineItem -> {
                        val line = item.line
                        val isActiveLine = displayIndex == activeDisplayIndex
                        val distance = if (activeDisplayIndex >= 0) {
                            abs(displayIndex - activeDisplayIndex)
                        } else {
                            99
                        }
                        val targetAlpha = when {
                            !isSynced -> 0.9f
                            isActiveLine -> 1f
                            distance == 1 -> 0.74f
                            distance == 2 -> 0.52f
                            else -> 0.32f
                        }
                        val animatedAlpha by animateFloatAsState(
                            targetValue = targetAlpha,
                            animationSpec = if (reduceMotion) {
                                tween(durationMillis = 0)
                            } else {
                                tween(durationMillis = 240)
                            },
                            label = "lyric-line-alpha",
                        )
                        val animatedScale by animateFloatAsState(
                            targetValue = if (isActiveLine) 1f else 0.97f,
                            animationSpec = if (reduceMotion) {
                                tween(durationMillis = 0)
                            } else {
                                spring(dampingRatio = 1f, stiffness = 350f)
                            },
                            label = "lyric-line-scale",
                        )
                        var pressed by remember(item.key) { mutableStateOf(false) }
                        val interactionSource = remember(item.key) {
                            androidx.compose.foundation.interaction.MutableInteractionSource()
                        }
                        LaunchedEffect(interactionSource) {
                            interactionSource.interactions.collect { interaction ->
                                pressed = interaction is androidx.compose.foundation.interaction.PressInteraction.Press
                            }
                        }
                        val startMs = line.startMs
                        val useWordFill = isSynced && line.words.isNotEmpty() &&
                            (level == LyricsSyncLevel.WORD || level == LyricsSyncLevel.SYLLABLE)

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = animatedScale * if (pressed) 0.985f else 1f
                                    scaleY = animatedScale * if (pressed) 0.985f else 1f
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                                    alpha = animatedAlpha
                                }
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = androidx.compose.material3.ripple(),
                                    enabled = startMs != null && isSynced,
                                ) {
                                    val start = startMs ?: 0
                                    onSeek((start.toLong() - offsetMs).coerceAtLeast(0L))
                                }
                                // Constant padding keeps the list from shifting
                                // when the active line changes.
                                .padding(horizontal = 4.dp, vertical = 11.dp),
                        ) {
                            when {
                                useWordFill -> KaraokeWordText(
                                    line = line,
                                    positionState = positionState,
                                    offsetMs = offsetMs,
                                    syllableLevel = level == LyricsSyncLevel.SYLLABLE,
                                    reduceMotion = reduceMotion,
                                    isActiveLine = isActiveLine,
                                )

                                isSynced && startMs != null -> LineSweepText(
                                    line = line,
                                    positionState = positionState,
                                    offsetMs = offsetMs,
                                    isActive = isActiveLine,
                                    reduceMotion = reduceMotion,
                                )

                                else -> Text(
                                    text = line.text.ifBlank { " " },
                                    style = lyricTextStyle(),
                                    color = Cream.copy(alpha = 0.9f),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isSynced && autoScrollPreference && !followPosition) {
            Surface(
                onClick = {
                    followPosition = true
                    resumeAtMs = 0L
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp),
                shape = CircleShape,
                color = Gold,
                contentColor = Ink,
            ) {
                Text(
                    text = stringResource(R.string.lyrics_follow_position),
                    style = MaterialTheme.typography.labelLarge,
                    color = Ink,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                )
            }
        }
    }
}

@Composable
private fun lyricTextStyle() = MaterialTheme.typography.bodyLarge.copy(
    fontSize = 20.sp,
    lineHeight = 30.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 0.sp,
)


private data class KaraokeSegment(
    val text: String,
    val startMs: Int,
    val endMs: Int,
    val layout: TextLayoutResult,
)

/**
 * Greedy line packing: returns groups of segment indices that fit within
 * [maxWidthPx]. A single segment wider than the container stays alone on its
 * own line (callers split oversized segments by character first).
 */
internal fun karaokeLineBreaks(segmentWidthsPx: List<Float>, maxWidthPx: Float): List<List<Int>> {
    if (segmentWidthsPx.isEmpty() || maxWidthPx <= 0f) return emptyList()
    val lines = mutableListOf<List<Int>>()
    var current = mutableListOf<Int>()
    var used = 0f
    segmentWidthsPx.forEachIndexed { index, width ->
        if (current.isNotEmpty() && used + width > maxWidthPx) {
            lines += current.toList()
            current = mutableListOf()
            used = 0f
        }
        current += index
        used += width
    }
    if (current.isNotEmpty()) lines += current
    return lines
}

@Composable
private fun KaraokeWordText(
    line: com.tamamusic.domain.model.LyricsLine,
    positionState: State<Long>,
    offsetMs: Long,
    syllableLevel: Boolean,
    reduceMotion: Boolean,
    isActiveLine: Boolean,
) {
    val measurer = rememberTextMeasurer()
    val textStyle = lyricTextStyle()
    val density = androidx.compose.ui.platform.LocalDensity.current

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val maxWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)

        val packed = remember(line, textStyle, maxWidthPx) {
            val segments = mutableListOf<KaraokeSegment>()
            line.words.forEach { word ->
                if (word.text.isEmpty()) return@forEach
                val whole = measurer.measure(word.text, textStyle)
                if (whole.size.width.toFloat() <= maxWidthPx) {
                    segments += KaraokeSegment(word.text, word.startMs, word.endMs, whole)
                } else {
                    // Split an oversized word/syllable into chunks that fit.
                    var charStart = 0
                    val totalChars = word.text.length
                    while (charStart < totalChars) {
                        var charEnd = charStart + 1
                        while (charEnd < totalChars) {
                            val candidate = word.text.substring(charStart, charEnd + 1)
                            if (measurer.measure(candidate, textStyle).size.width.toFloat() > maxWidthPx) break
                            charEnd++
                        }
                        val chunkText = word.text.substring(charStart, charEnd)
                        val chunkLayout = measurer.measure(chunkText, textStyle)
                        val fromFraction = charStart.toFloat() / totalChars.toFloat()
                        val toFraction = charEnd.toFloat() / totalChars.toFloat()
                        val chunkDuration = (word.endMs - word.startMs).toFloat()
                        segments += KaraokeSegment(
                            text = chunkText,
                            startMs = word.startMs + (chunkDuration * fromFraction).toInt(),
                            endMs = word.startMs + (chunkDuration * toFraction).toInt(),
                            layout = chunkLayout,
                        )
                        charStart = charEnd
                    }
                }
            }

            val widths = segments.map { it.layout.size.width.toFloat() }
            val breaks = karaokeLineBreaks(widths, maxWidthPx)
            val visualLines = breaks.map { indices -> indices.map { segments[it] } }
            val lineHeightPx = segments.maxOfOrNull { it.layout.size.height } ?: 1
            visualLines to lineHeightPx
        }
        val visualLines = packed.first
        val lineHeightPx = packed.second
        val topPadPx = with(density) { 4.dp.toPx() }
        val bottomPadPx = with(density) { 3.dp.toPx() }
        val totalHeightPx = topPadPx + lineHeightPx * visualLines.size.coerceAtLeast(1) + bottomPadPx

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(density) { totalHeightPx.toDp() })
                .drawWithCache {
                    val position = positionState.value + offsetMs
                    onDrawBehind {
                        visualLines.forEachIndexed { lineIndex, segments ->
                            var x = 0f
                            val baseY = topPadPx + lineIndex * lineHeightPx
                            segments.forEach { segment ->
                                val duration = (segment.endMs - segment.startMs).coerceAtLeast(1)
                                val progress = if (reduceMotion) {
                                    if (position >= segment.endMs) 1f else 0f
                                } else {
                                    ((position - segment.startMs).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                                }
                                val active = position in segment.startMs..segment.endMs
                                val lift = if (syllableLevel && isActiveLine && !reduceMotion && active) {
                                    -(sin(PI * progress.toDouble()) * 1.5.dp.toPx()).toFloat()
                                } else {
                                    0f
                                }
                                val y = baseY + lift
                                // Smooth colour interpolation instead of a hard
                                // clip edge: each word/syllable fades from the
                                // dim base colour into gold over its own
                                // timestamp window.
                                val baseColor = if (!isActiveLine) {
                                    Cream.copy(alpha = 0.72f)
                                } else {
                                    val eased = progress * progress * (3f - 2f * progress)
                                    lerp(
                                        Cream.copy(alpha = 0.56f),
                                        Gold,
                                        eased,
                                    )
                                }
                                drawText(segment.layout, topLeft = Offset(x, y), color = baseColor)
                                x += segment.layout.size.width.toFloat()
                            }
                        }
                    }
                },
        )
    }
}

@Composable
private fun LineSweepText(
    line: com.tamamusic.domain.model.LyricsLine,
    positionState: State<Long>,
    offsetMs: Long,
    isActive: Boolean,
    reduceMotion: Boolean,
) {
    val measurer = rememberTextMeasurer()
    val textStyle = lyricTextStyle()
    val density = androidx.compose.ui.platform.LocalDensity.current

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val maxWidthPx = with(density) { maxWidth.toPx() }.toInt().coerceAtLeast(1)
        val layout = remember(line.text, textStyle, maxWidthPx) {
            measurer.measure(
                line.text,
                textStyle,
                constraints = Constraints(maxWidth = maxWidthPx),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(density) { layout.size.height.toDp() })
                .drawWithCache {
                    val position = positionState.value + offsetMs
                    onDrawBehind {
                        val start = line.startMs ?: 0
                        val end = line.endMs ?: start
                        val past = position >= end
                        val progress = if (reduceMotion) {
                            if (position >= end) 1f else 0f
                        } else if (end > start) {
                            ((position - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f)
                        } else if (position >= end) {
                            1f
                        } else {
                            0f
                        }
                        val baseColor = if (past && !isActive) {
                            Cream.copy(alpha = 0.78f)
                        } else {
                            Cream.copy(alpha = 0.62f)
                        }
                        drawText(layout, color = baseColor)
                        val totalChars = line.text.length.coerceAtLeast(1)
                        for (lineIndex in 0 until layout.lineCount) {
                            val lineStartChar = layout.getLineStart(lineIndex).toFloat()
                            val lineEndChar = layout.getLineEnd(lineIndex).toFloat()
                            val lineChars = (lineEndChar - lineStartChar).coerceAtLeast(1f)
                            val lineProgress = ((progress * totalChars - lineStartChar) / lineChars)
                                .coerceIn(0f, 1f)
                            if (lineProgress > 0f) {
                                val left = layout.getLineLeft(lineIndex)
                                val lineWidth = layout.getLineRight(lineIndex) - left
                                val right = left + lineWidth * lineProgress
                                clipRect(
                                    left = left,
                                    right = right,
                                    top = layout.getLineTop(lineIndex),
                                    bottom = layout.getLineBottom(lineIndex),
                                ) {
                                    drawText(layout, color = Gold)
                                }
                            }
                        }
                    }
                },
        )
    }
}

@Composable
private fun BreakDots(
    startMs: Int,
    endMs: Int,
    positionState: State<Long>,
    offsetMs: Long,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .padding(horizontal = 4.dp)
            .drawWithCache {
                onDrawBehind {
                    val position = positionState.value + offsetMs
                    val total = (endMs - startMs).coerceAtLeast(1)
                    val overall = ((position - startMs).toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    val centerY = size.height / 2f
                    for (index in 0..2) {
                        val segmentProgress = (overall * 3f - index).coerceIn(0f, 1f)
                        val alpha = 0.18f + 0.62f * segmentProgress
                        drawCircle(
                            color = if (segmentProgress > 0f) {
                                Gold.copy(alpha = alpha)
                            } else {
                                Muted.copy(alpha = 0.28f)
                            },
                            radius = 2.5.dp.toPx(),
                            center = Offset(6.dp.toPx() + index * 14.dp.toPx(), centerY),
                        )
                    }
                }
            },
    )
}

@Composable
private fun LyricsMiniPlayer(
    track: Track,
    positionState: State<Long>,
    isPlaying: Boolean,
    hasNext: Boolean,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
) {
    val durationMs = track.durationMs ?: 0L
    val positionMs = positionState.value
    val fraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = InkElevated,
        border = BorderStroke(1.dp, Hairline),
    ) {
        Column(modifier = Modifier.clip(RoundedCornerShape(16.dp))) {
            Row(
                modifier = Modifier.padding(start = 8.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackArtwork(
                    url = track.artworkUrl,
                    modifier = Modifier.size(44.dp),
                    cornerRadius = 9.dp,
                    placeholderIconSize = 18.dp,
                )
                Spacer(modifier = Modifier.width(11.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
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
                IconButton(
                    onClick = onNext,
                    enabled = hasNext,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_skip_next),
                        contentDescription = stringResource(R.string.player_next),
                        tint = if (hasNext) Cream else Muted.copy(alpha = 0.4f),
                        modifier = Modifier.size(22.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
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
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.08f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(3.dp)
                        .background(Gold),
                )
            }
        }
    }
}

@Composable
private fun levelLabel(level: LyricsSyncLevel): String = stringResource(
    when (level) {
        LyricsSyncLevel.SYLLABLE -> R.string.lyrics_level_syllable
        LyricsSyncLevel.WORD -> R.string.lyrics_level_word
        LyricsSyncLevel.LINE -> R.string.lyrics_level_line
        LyricsSyncLevel.PLAIN -> R.string.lyrics_level_plain
    },
)

@Composable
private fun expectedLevelLabel(providerId: String): String = stringResource(
    when (providerId) {
        PROVIDER_BETTER_LYRICS,
        PROVIDER_LRC_RED -> R.string.lyrics_level_syllable

        PROVIDER_INNERTUBEX,
        PROVIDER_LRCLIB -> R.string.lyrics_level_line
        PROVIDER_LYRICS_OVH -> R.string.lyrics_level_plain
        else -> R.string.lyrics_level_word
    },
)

@Composable
private fun ProviderPickerContent(
    preferences: LyricsPreferences,
    trackId: String,
    onBack: () -> Unit,
    onUseAuto: () -> Unit,
    onChoose: (String, Boolean, Boolean) -> Unit,
    onMove: (String, Boolean) -> Unit,
    onSetEnabled: (String, Boolean) -> Unit,
    onSetAllowFallback: (Boolean) -> Unit,
) {
    var manualForTrack by remember(trackId) {
        mutableStateOf(preferences.perTrackOverrides.containsKey(trackId))
    }
    var pickerManual by remember(trackId) {
        mutableStateOf(
            preferences.mode == LyricsMode.MANUAL || preferences.perTrackOverrides.containsKey(trackId),
        )
    }
    var allowFallback by remember(preferences.allowFallbackWhenManual) {
        mutableStateOf(preferences.allowFallbackWhenManual)
    }

    val effectiveOrder = remember(preferences.providerOrder, preferences.disabledProviders) {
        val availableIds = LYRICS_PROVIDER_DESCRIPTORS.filter { it.available }.map { it.id }
        val ordered = mutableListOf<String>()
        preferences.providerOrder.forEach { id ->
            if (id in availableIds && id !in ordered) ordered += id
        }
        DEFAULT_LYRICS_ORDER.forEach { id ->
            if (id in availableIds && id !in ordered) ordered += id
        }
        ordered
    }
    val descriptorById = remember { LYRICS_PROVIDER_DESCRIPTORS.associateBy { it.id } }
    val selectedManualId = if (manualForTrack) {
        preferences.perTrackOverrides[trackId] ?: preferences.defaultProviderId
    } else {
        preferences.defaultProviderId
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.detail_back),
                    tint = Cream,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = stringResource(R.string.lyrics_source_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = Cream,
            )
        }
        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeChip(
                label = stringResource(R.string.lyrics_mode_auto),
                selected = !pickerManual,
                onClick = {
                    pickerManual = false
                    onUseAuto()
                },
                modifier = Modifier.weight(1f),
            )
            ModeChip(
                label = stringResource(R.string.lyrics_mode_manual),
                selected = pickerManual,
                onClick = { pickerManual = true },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(16.dp))

        if (!pickerManual) {
            Text(
                text = stringResource(R.string.lyrics_order_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Cream,
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(modifier = Modifier.weight(1f)) {
                itemsIndexed(
                    items = effectiveOrder,
                    key = { _, providerId -> providerId },
                ) { index, providerId ->
                    val descriptor = descriptorById[providerId] ?: return@itemsIndexed
                    val enabled = providerId !in preferences.disabledProviders
                    ProviderOrderRow(
                        name = descriptor.displayName,
                        level = expectedLevelLabel(providerId),
                        enabled = enabled,
                        canMoveUp = index > 0,
                        canMoveDown = index < effectiveOrder.lastIndex,
                        onMoveUp = { onMove(providerId, true) },
                        onMoveDown = { onMove(providerId, false) },
                        onEnabledChange = { onSetEnabled(providerId, it) },
                    )
                    Spacer(Modifier.height(6.dp))
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeChip(
                    label = stringResource(R.string.lyrics_scope_track),
                    selected = manualForTrack,
                    onClick = { manualForTrack = true },
                    modifier = Modifier.weight(1f),
                )
                ModeChip(
                    label = stringResource(R.string.lyrics_scope_global),
                    selected = !manualForTrack,
                    onClick = { manualForTrack = false },
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.lyrics_allow_fallback),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Cream,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = allowFallback,
                    onCheckedChange = { value ->
                        allowFallback = value
                        onSetAllowFallback(value)
                    },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = Gold,
                        checkedThumbColor = Ink,
                        uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                        uncheckedThumbColor = Muted,
                    ),
                )
            }
            Spacer(Modifier.height(10.dp))
            LazyColumn(modifier = Modifier.weight(1f)) {
                itemsIndexed(
                    items = LYRICS_PROVIDER_DESCRIPTORS,
                    key = { _, descriptor -> descriptor.id },
                ) { _, descriptor ->
                    val isSelected = selectedManualId == descriptor.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(if (descriptor.available) 1f else 0.45f)
                            .clickable(enabled = descriptor.available) {
                                onChoose(descriptor.id, manualForTrack, allowFallback)
                            }
                            .padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = if (descriptor.available) {
                                { onChoose(descriptor.id, manualForTrack, allowFallback) }
                            } else {
                                null
                            },
                            enabled = descriptor.available,
                            colors = androidx.compose.material3.RadioButtonDefaults.colors(
                                selectedColor = Gold,
                                unselectedColor = Muted,
                            ),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = descriptor.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = Cream,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (descriptor.available) {
                                    expectedLevelLabel(descriptor.id)
                                } else {
                                    listOfNotNull(
                                        stringResource(R.string.lyrics_provider_unavailable),
                                        descriptor.unavailableReason,
                                    ).joinToString(" · ")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted,
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        color = if (selected) Gold else InkElevated,
        border = BorderStroke(1.dp, if (selected) Gold else Hairline),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) Ink else Cream,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun ProviderOrderRow(
    name: String,
    level: String,
    enabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                color = Cream,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = level,
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            )
        }
        IconButton(
            onClick = onMoveUp,
            enabled = canMoveUp,
            modifier = Modifier.size(38.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_chevron_down),
                contentDescription = stringResource(R.string.lyrics_move_up),
                tint = if (canMoveUp) Cream else Muted.copy(alpha = 0.4f),
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = 180f },
            )
        }
        IconButton(
            onClick = onMoveDown,
            enabled = canMoveDown,
            modifier = Modifier.size(38.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_chevron_down),
                contentDescription = stringResource(R.string.lyrics_move_down),
                tint = if (canMoveDown) Cream else Muted.copy(alpha = 0.4f),
                modifier = Modifier.size(20.dp),
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = onEnabledChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Gold,
                checkedThumbColor = Ink,
                uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                uncheckedThumbColor = Muted,
            ),
        )
    }
}
