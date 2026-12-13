package com.tamamusic.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamamusic.R
import com.tamamusic.di.AppContainer
import com.tamamusic.domain.model.HomeSectionKind
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.components.BrandMark
import com.tamamusic.ui.components.CenteredMessage
import com.tamamusic.ui.components.HomeSkeleton
import com.tamamusic.ui.components.RetryButton
import com.tamamusic.ui.components.SectionHeader
import com.tamamusic.ui.components.TrackCard
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.InkRaised
import com.tamamusic.ui.theme.Manrope
import com.tamamusic.ui.theme.Muted
import java.time.LocalTime

@Composable
fun HomeScreen(
    container: AppContainer,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onSearchClick: () -> Unit,
    currentTrackId: String?,
    isPlaying: Boolean,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(container.musicRepository, container.listeningHistoryStore),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshIfDirty()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    HomeContent(
        state = state,
        onPlay = onPlay,
        onAlbumClick = onAlbumClick,
        onArtistClick = onArtistClick,
        onSearchClick = onSearchClick,
        onRetry = { viewModel.load() },
        onRefresh = { viewModel.load(refresh = true) },
        currentTrackId = currentTrackId,
        isPlaying = isPlaying,
        onTogglePlayPause = onTogglePlayPause,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeContent(
    state: HomeUiState,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onSearchClick: () -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    currentTrackId: String?,
    isPlaying: Boolean,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val greetingRes = remember {
        when (LocalTime.now().hour) {
            in 4..10 -> R.string.home_greeting_morning
            in 11..14 -> R.string.home_greeting_noon
            in 15..18 -> R.string.home_greeting_evening
            else -> R.string.home_greeting_night
        }
    }
    val greeting = stringResource(greetingRes)
    val sections = (state as? HomeUiState.Ready)?.sections.orEmpty()
    var selectedSectionTitle by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(sections, selectedSectionTitle) {
        val selected = selectedSectionTitle
        if (selected != null && sections.none { it.title == selected }) {
            selectedSectionTitle = null
        }
    }

    val chipTitles = remember(sections) {
        sections.map { it.title }.distinct()
    }
    val visibleSections = remember(sections, selectedSectionTitle) {
        if (selectedSectionTitle == null) {
            sections
        } else {
            sections.filter { it.title == selectedSectionTitle }
        }
    }
    val quickPicks = remember(sections, selectedSectionTitle) {
        if (selectedSectionTitle == null) {
            sections.firstOrNull()?.tracks?.take(4).orEmpty()
        } else {
            emptyList()
        }
    }
    val isRefreshing = (state as? HomeUiState.Ready)?.isRefreshing == true

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark(size = 34)
            Spacer(Modifier.width(12.dp))
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "chip-all") {
                    HomeFilterChip(
                        label = stringResource(R.string.home_chip_all),
                        selected = selectedSectionTitle == null,
                        onClick = { selectedSectionTitle = null },
                    )
                }
                items(chipTitles, key = { it }) { title ->
                    HomeFilterChip(
                        label = title,
                        selected = selectedSectionTitle == title,
                        onClick = { selectedSectionTitle = title },
                    )
                }
            }
            IconButton(
                onClick = onRefresh,
                enabled = !isRefreshing,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_refresh),
                    contentDescription = stringResource(R.string.home_refresh),
                    tint = if (isRefreshing) Gold else Cream,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                item(key = "greeting") {
                    Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                        Spacer(Modifier.height(18.dp))
                        Text(
                            text = greeting,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Muted,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.home_headline_start_listening),
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontFamily = Manrope,
                                fontWeight = FontWeight.Bold,
                                fontSize = 28.sp,
                                lineHeight = 32.sp,
                                letterSpacing = (-0.4).sp,
                            ),
                            color = Cream,
                            maxLines = 2,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.home_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                item(key = "search-shortcut") {
                    Surface(
                        onClick = onSearchClick,
                        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = InkRaised,
                        contentColor = Cream,
                        border = BorderStroke(1.dp, Hairline),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(R.drawable.ic_search), contentDescription = null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.home_search_hint), style = MaterialTheme.typography.bodyMedium, color = Muted)
                        }
                    }
                }

                when (state) {
                    HomeUiState.Loading -> item(key = "loading") {
                        HomeSkeleton(modifier = Modifier.padding(top = 30.dp))
                    }

                    is HomeUiState.Error -> item(key = "error") {
                        CenteredMessage(
                            title = stringResource(R.string.home_error_title),
                            body = state.message,
                            iconRes = R.drawable.ic_refresh,
                            action = { RetryButton(onClick = onRetry) },
                        )
                    }

                    is HomeUiState.Ready -> {
                        if (quickPicks.isNotEmpty()) {
                            item(key = "quick-picks") {
                                val quickPickQueue = sections.firstOrNull()?.tracks.orEmpty()
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(top = 28.dp, start = 20.dp, end = 20.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(stringResource(R.string.home_section_eyebrow_for_you).uppercase(), style = MaterialTheme.typography.labelSmall, color = Gold)
                                            Spacer(Modifier.height(4.dp))
                                            Text(stringResource(R.string.home_quick_picks), style = MaterialTheme.typography.headlineSmall, color = Cream)
                                        }
                                        Surface(
                                            onClick = { onPlay(quickPickQueue.shuffled(), 0, "home") },
                                            shape = CircleShape,
                                            color = Gold,
                                            contentColor = Ink,
                                        ) {
                                            Icon(
                                                painterResource(R.drawable.ic_shuffle),
                                                contentDescription = stringResource(R.string.home_shuffle_recommendations),
                                                modifier = Modifier.padding(12.dp).size(24.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(16.dp))
                                    quickPicks.chunked(2).forEachIndexed { rowIndex, row ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                                            row.forEachIndexed { columnIndex, track ->
                                                QuickPickTile(
                                                    track = track,
                                                    isCurrent = track.id == currentTrackId,
                                                    modifier = Modifier.weight(1f),
                                                    onClick = { onPlay(quickPickQueue, rowIndex * 2 + columnIndex, "home") },
                                                )
                                            }
                                            if (row.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }

                        visibleSections.forEachIndexed { sectionIndex, section ->
                            item(key = "section-${section.kind}-${section.title}-${section.tracks.firstOrNull()?.id ?: sectionIndex}") {
                                val sectionEyebrowRes = when (section.kind) {
                                    HomeSectionKind.ALBUM -> R.string.home_album_eyebrow
                                    HomeSectionKind.ARTIST -> R.string.home_artist_eyebrow
                                    HomeSectionKind.PERSONALIZED -> R.string.home_section_eyebrow_for_you
                                    HomeSectionKind.RECOMMENDATIONS -> {
                                        if (sections.firstOrNull() == section) {
                                            R.string.home_section_eyebrow_for_you
                                        } else {
                                            R.string.home_section_eyebrow
                                        }
                                    }
                                }
                                val sourceTag = when (section.kind) {
                                    HomeSectionKind.ALBUM -> "album"
                                    HomeSectionKind.ARTIST -> "artist"
                                    HomeSectionKind.PERSONALIZED -> "personalized"
                                    HomeSectionKind.RECOMMENDATIONS -> "home"
                                }
                                val albumId = section.albumId
                                val artistId = section.artistId
                                val sectionOnClick: (() -> Unit)? = when {
                                    section.kind == HomeSectionKind.ALBUM && albumId != null -> {
                                        { onAlbumClick(albumId) }
                                    }
                                    (section.kind == HomeSectionKind.ARTIST ||
                                        section.kind == HomeSectionKind.PERSONALIZED) && artistId != null -> {
                                        { onArtistClick(artistId) }
                                    }
                                    else -> null
                                }

                                Column(modifier = Modifier.padding(top = 32.dp)) {
                                    SectionHeader(
                                        title = section.title,
                                        eyebrow = stringResource(sectionEyebrowRes),
                                        subtitle = section.subtitle,
                                        artworkUrl = section.artworkUrl
                                            ?: section.tracks.firstOrNull()?.artworkUrl,
                                        onClick = sectionOnClick,
                                    )
                                    Spacer(Modifier.height(14.dp))
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 20.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        itemsIndexed(
                                            items = section.tracks,
                                            key = { _, track -> track.id },
                                        ) { trackIndex, track ->
                                            TrackCard(
                                                track = track,
                                                width = if (sectionIndex == 0) 168.dp else 150.dp,
                                                isCurrent = track.id == currentTrackId,
                                                isPlaying = isPlaying,
                                                onTogglePlayPause = onTogglePlayPause,
                                                onClick = { onPlay(section.tracks, trackIndex, sourceTag) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "footer") {
                    Text(
                        text = stringResource(R.string.home_footer),
                        style = MaterialTheme.typography.labelSmall,
                        color = Muted.copy(alpha = 0.55f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 38.dp, start = 20.dp, end = 20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeFilterChip(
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
        contentColor = if (selected) Ink else Cream,
        border = BorderStroke(1.dp, if (selected) Gold else Hairline),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) Ink else Cream,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun QuickPickTile(
    track: Track,
    isCurrent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = InkRaised,
        contentColor = Cream,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(64.dp)) {
            TrackArtwork(url = track.artworkUrl, modifier = Modifier.size(64.dp), cornerRadius = 0.dp)
            Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isCurrent) Gold else Cream,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
