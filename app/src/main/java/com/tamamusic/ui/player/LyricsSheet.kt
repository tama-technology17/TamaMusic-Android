package com.tamamusic.ui.player

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.State
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.tamamusic.data.lyrics.PROVIDER_NETEASE
import com.tamamusic.di.AppContainer
import com.tamamusic.domain.model.LyricsDocument
import com.tamamusic.domain.model.LyricsRequest
import com.tamamusic.domain.model.LyricsSyncLevel
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.player.lyrics.AmllLyricsList
import com.tamamusic.ui.player.lyrics.effectiveLevel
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
                .data(ArtworkUrl.sized(url, targetPx))
                .size(ArtworkUrl.bucketFor(targetPx))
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
                        text = stringResource(R.string.lyrics_pane_now_playing).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Gold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Cream,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = Cream.copy(alpha = 0.68f),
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
                        AmllLyricsList(
                            document = currentState.document,
                            positionState = positionState,
                            offsetMs = offsetMs,
                            reduceMotion = reduceMotion,
                            autoScrollPreference = preferences.autoScrollEnabled,
                            romanizationMode = preferences.romanizationMode,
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
        PROVIDER_BETTER_LYRICS -> R.string.lyrics_level_word

        PROVIDER_NETEASE,
        PROVIDER_LRC_RED,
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
