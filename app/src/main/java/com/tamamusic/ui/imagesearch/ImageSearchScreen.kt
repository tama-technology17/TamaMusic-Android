package com.tamamusic.ui.imagesearch

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.tamamusic.R
import com.tamamusic.di.AppContainer
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.components.AmbientWash
import com.tamamusic.ui.components.GhostPillButton
import com.tamamusic.ui.components.GlassIconButton
import com.tamamusic.ui.components.GlassPanel
import com.tamamusic.ui.components.GoldPillButton
import com.tamamusic.ui.components.SectionEyebrow
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.ErrorRed
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.TamaMotion
import com.tamamusic.ui.theme.TamaRadius

private const val IMAGE_SEARCH_SOURCE_TAG = "image-search"

@Composable
fun ImageSearchScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val factory = remember(container) {
        ImageSearchViewModel.factory(
            repository = container.musicRepository,
            recognizerFactory = container::createImageTextRecognizer,
        )
    }
    val viewModel: ImageSearchViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.onImageSelected(uri.toString())
    }
    val pickImage: () -> Unit = {
        picker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    ImageSearchContent(
        state = state,
        onBack = onBack,
        onPickImage = pickImage,
        onTitleChange = viewModel::onTitleChange,
        onArtistChange = viewModel::onArtistChange,
        onRemove = viewModel::onRemove,
        onRetryItem = viewModel::retryItem,
        onSearchAll = viewModel::searchAll,
        onPlayTrack = { track -> onPlay(listOf(track), 0, IMAGE_SEARCH_SOURCE_TAG) },
        modifier = modifier,
    )
}

@Composable
private fun ImageSearchContent(
    state: ImageSearchUiState,
    onBack: () -> Unit,
    onPickImage: () -> Unit,
    onTitleChange: (Long, String) -> Unit,
    onArtistChange: (Long, String) -> Unit,
    onRemove: (Long) -> Unit,
    onRetryItem: (Long) -> Unit,
    onSearchAll: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        AmbientWash(
            color = Gold,
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp),
            intensity = 0.55f,
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 10.dp,
                bottom = 120.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "top-bar") {
                ImageSearchTopBar(onBack = onBack)
            }
            item(key = "picker") {
                ImagePickerCard(
                    imageUri = state.imageUri,
                    isRecognizing = state.isRecognizing,
                    onPickImage = onPickImage,
                )
            }

            if (state.imageUri != null) {
                when {
                    state.isRecognizing -> item(key = "recognizing") {
                        RecognizingCard()
                    }

                    state.ocrError != null -> item(key = "ocr-error") {
                        OcrErrorCard(
                            message = state.ocrError,
                            onPickImage = onPickImage,
                        )
                    }

                    state.items.isEmpty() -> item(key = "empty-extraction") {
                        EmptyExtractionCard(onPickImage = onPickImage)
                    }

                    else -> {
                        item(key = "extraction-header") {
                            ExtractionHeader(count = state.items.size)
                        }
                        item(key = "search-action") {
                            SearchActionCard(
                                state = state,
                                onSearchAll = onSearchAll,
                            )
                        }
                        itemsIndexed(
                            items = state.items,
                            key = { _, item -> "song-${item.id}" },
                        ) { index, item ->
                            ExtractedSongCard(
                                index = index,
                                item = item,
                                onTitleChange = { value -> onTitleChange(item.id, value) },
                                onArtistChange = { value -> onArtistChange(item.id, value) },
                                onRemove = { onRemove(item.id) },
                                onRetry = { onRetryItem(item.id) },
                                onPlay = onPlayTrack,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImageSearchTopBar(onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(
                iconRes = R.drawable.ic_arrow_back,
                contentDescription = stringResource(R.string.image_search_back),
                onClick = onBack,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                SectionEyebrow(text = stringResource(R.string.image_search_eyebrow))
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.image_search_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = Cream,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.image_search_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun ImagePickerCard(
    imageUri: String?,
    isRecognizing: Boolean,
    onPickImage: () -> Unit,
) {
    if (imageUri == null) {
        GlassPanel(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(TamaRadius.xl),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Gold.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_image),
                        contentDescription = null,
                        tint = Gold,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.image_search_pick_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = Cream,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.image_search_pick_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                GoldPillButton(
                    text = stringResource(R.string.image_search_pick_button),
                    onClick = onPickImage,
                    iconRes = R.drawable.ic_image,
                )
            }
        }
        return
    }

    val context = LocalContext.current
    val imageModel = remember(imageUri, context) {
        ImageRequest.Builder(context)
            .data(Uri.parse(imageUri))
            .size(720)
            .crossfade(true)
            .build()
    }
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(TamaRadius.xl),
        contentPadding = PaddingValues(0.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp)
                .background(InkElevated),
        ) {
            AsyncImage(
                model = imageModel,
                contentDescription = stringResource(R.string.image_search_title),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0.55f to Color.Transparent,
                            1f to Ink.copy(alpha = 0.78f),
                        ),
                    ),
            )
            if (isRecognizing) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Ink.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = Gold,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = Ink.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, Hairline),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_sparkles),
                            contentDescription = null,
                            tint = Gold,
                            modifier = Modifier.size(12.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.image_search_processing_local),
                            style = MaterialTheme.typography.labelSmall,
                            color = Cream,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                GhostPillButton(
                    text = stringResource(R.string.image_search_change_image),
                    onClick = onPickImage,
                    iconRes = R.drawable.ic_image,
                    compact = true,
                )
            }
        }
    }
}

@Composable
private fun RecognizingCard() {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(TamaRadius.lg),
        contentPadding = PaddingValues(18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(
                color = Gold,
                strokeWidth = 2.dp,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.image_search_recognizing),
                    style = MaterialTheme.typography.titleSmall,
                    color = Cream,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.image_search_recognizing_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                )
            }
        }
    }
}

@Composable
private fun OcrErrorCard(
    message: String,
    onPickImage: () -> Unit,
) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(TamaRadius.lg),
        borderColor = ErrorRed.copy(alpha = 0.35f),
        contentPadding = PaddingValues(18.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_alert),
                    contentDescription = null,
                    tint = ErrorRed,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.image_search_ocr_error_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = Cream,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            )
            Spacer(Modifier.height(14.dp))
            GhostPillButton(
                text = stringResource(R.string.image_search_pick_button),
                onClick = onPickImage,
                iconRes = R.drawable.ic_image,
                compact = true,
            )
        }
    }
}

@Composable
private fun EmptyExtractionCard(onPickImage: () -> Unit) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(TamaRadius.lg),
        contentPadding = PaddingValues(18.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_image),
                contentDescription = null,
                tint = Gold.copy(alpha = 0.9f),
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.image_search_empty_title),
                style = MaterialTheme.typography.titleLarge,
                color = Cream,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.image_search_empty_body),
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            GhostPillButton(
                text = stringResource(R.string.image_search_pick_button),
                onClick = onPickImage,
                iconRes = R.drawable.ic_image,
                compact = true,
            )
        }
    }
}

@Composable
private fun ExtractionHeader(count: Int) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
    ) {
        SectionEyebrow(text = stringResource(R.string.image_search_detected_eyebrow))
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.image_search_detected_count, count),
            style = MaterialTheme.typography.headlineSmall,
            color = Cream,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.image_search_edit_hint),
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
        )
    }
}

@Composable
private fun SearchActionCard(
    state: ImageSearchUiState,
    onSearchAll: () -> Unit,
) {
    val hasAttempted = state.items.any { it.status !is SongSearchStatus.Idle }
    val progress = if (state.searchTotal > 0) {
        state.searchCompleted.toFloat() / state.searchTotal
    } else {
        0f
    }
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(TamaRadius.lg),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (state.isSearching) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = Gold,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(
                            R.string.image_search_searching_progress,
                            state.searchCompleted,
                            state.searchTotal,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Cream,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Gold),
                    )
                }
            } else {
                GoldPillButton(
                    text = stringResource(
                        if (hasAttempted) R.string.image_search_search_again
                        else R.string.image_search_search_all,
                    ),
                    onClick = onSearchAll,
                    modifier = Modifier.fillMaxWidth(),
                    iconRes = R.drawable.ic_search,
                )
                if (!hasAttempted) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.image_search_no_results_yet),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtractedSongCard(
    index: Int,
    item: ImageSearchItem,
    onTitleChange: (String) -> Unit,
    onArtistChange: (String) -> Unit,
    onRemove: () -> Unit,
    onRetry: () -> Unit,
    onPlay: (Track) -> Unit,
) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(TamaRadius.lg),
        contentPadding = PaddingValues(14.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = (index + 1).toString().padStart(2, '0'),
                    style = MaterialTheme.typography.labelSmall,
                    color = Gold,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.image_search_detected_eyebrow).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Muted.copy(alpha = 0.75f),
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    onClick = onRemove,
                    shape = CircleShape,
                    color = Color.Transparent,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_trash),
                            contentDescription = stringResource(R.string.image_search_delete),
                            tint = Muted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            CompactSongField(
                value = item.title,
                onValueChange = onTitleChange,
                placeholder = stringResource(R.string.image_search_title_hint),
                textStyle = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            Spacer(Modifier.height(8.dp))
            CompactSongField(
                value = item.artist,
                onValueChange = onArtistChange,
                placeholder = stringResource(R.string.image_search_artist_hint),
                textStyle = MaterialTheme.typography.bodySmall,
            )
            when (val status = item.status) {
                SongSearchStatus.Idle -> Unit
                SongSearchStatus.Searching -> {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = Gold,
                            strokeWidth = 1.5.dp,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.image_search_searching_item),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                        )
                    }
                }

                is SongSearchStatus.Found -> {
                    Spacer(Modifier.height(10.dp))
                    MatchedTrackRow(
                        track = status.track,
                        onPlay = { onPlay(status.track) },
                    )
                }

                SongSearchStatus.NoMatch -> {
                    Spacer(Modifier.height(10.dp))
                    SearchStatusNote(
                        message = stringResource(R.string.image_search_no_match),
                        color = Muted,
                        iconRes = R.drawable.ic_search,
                        onRetry = onRetry,
                    )
                }

                is SongSearchStatus.Failed -> {
                    Spacer(Modifier.height(10.dp))
                    SearchStatusNote(
                        message = stringResource(
                            R.string.image_search_failed_inline,
                            status.message,
                        ),
                        color = ErrorRed,
                        iconRes = R.drawable.ic_alert,
                        onRetry = onRetry,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactSongField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    textStyle: TextStyle,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        targetValue = if (focused) Gold.copy(alpha = 0.55f) else Hairline,
        animationSpec = tween(TamaMotion.standard),
        label = "image-search-field-border",
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = textStyle.copy(color = Cream),
        cursorBrush = SolidColor(Gold),
        interactionSource = interaction,
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(TamaRadius.sm))
                    .background(Color.White.copy(alpha = 0.04f))
                    .border(1.dp, borderColor, RoundedCornerShape(TamaRadius.sm))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = textStyle,
                        color = Muted.copy(alpha = 0.72f),
                        maxLines = 1,
                    )
                }
                innerTextField()
            }
        },
    )
}

@Composable
private fun MatchedTrackRow(
    track: Track,
    onPlay: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val subtitle = remember(track.artist, track.album) {
        listOfNotNull(
            track.artist.takeIf { it.isNotBlank() },
            track.album?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(TamaRadius.md))
            .background(Gold.copy(alpha = 0.07f))
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onPlay,
            )
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArtwork(
            url = track.artworkUrl,
            modifier = Modifier.size(54.dp),
            cornerRadius = 10.dp,
            placeholderIconSize = 20.dp,
            requestSizePx = 192,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                color = Cream,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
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
        Spacer(Modifier.width(8.dp))
        Surface(
            onClick = onPlay,
            shape = CircleShape,
            color = Gold,
            contentColor = Ink,
            modifier = Modifier.size(40.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_play),
                    contentDescription = stringResource(R.string.image_search_play, track.title),
                    tint = Ink,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun SearchStatusNote(
    message: String,
    color: Color,
    iconRes: Int,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(TamaRadius.sm))
            .background(color.copy(alpha = 0.07f))
            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = color,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onRetry,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(
                text = stringResource(R.string.image_search_retry_item),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                color = Gold,
            )
        }
    }
}
