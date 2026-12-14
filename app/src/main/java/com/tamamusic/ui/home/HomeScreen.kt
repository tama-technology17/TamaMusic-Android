package com.tamamusic.ui.home

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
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
import com.tamamusic.domain.model.ChartRegion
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
import com.tamamusic.util.formatDuration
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
    val continueTracks by viewModel.continueTracks.collectAsStateWithLifecycle()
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
        continueTracks = continueTracks,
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
    continueTracks: List<Track>,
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
            sections.firstOrNull { it.kind != HomeSectionKind.CHART }?.tracks?.take(4).orEmpty()
        } else {
            emptyList()
        }
    }
    val heroChart = remember(sections, selectedSectionTitle) {
        if (selectedSectionTitle == null) {
            sections.firstOrNull {
                it.kind == HomeSectionKind.CHART && it.chartRegion == ChartRegion.GLOBAL
            } ?: sections.firstOrNull { it.kind == HomeSectionKind.CHART }
        } else {
            null
        }
    }
    val heroTrack = heroChart?.tracks?.firstOrNull()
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
                        if (heroTrack != null && heroChart != null) {
                            item(key = "chart-hero") {
                                ChartHeroCard(
                                    track = heroTrack,
                                    regionLabel = heroChart.title,
                                    isCurrent = heroTrack.id == currentTrackId,
                                    isPlaying = isPlaying,
                                    onPlay = {
                                        onPlay(
                                            heroChart.tracks,
                                            0,
                                            heroChart.chartRegion?.name?.lowercase() ?: "chart",
                                        )
                                    },
                                )
                            }
                        }

                        if (continueTracks.isNotEmpty()) {
                            item(key = "continue-listening") {
                                Column(modifier = Modifier.padding(top = 28.dp)) {
                                    SectionHeader(
                                        title = stringResource(R.string.home_continue_title),
                                        eyebrow = stringResource(R.string.home_continue_subtitle),
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 20.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        items(continueTracks, key = { "continue-${it.id}" }) { track ->
                                            QuickPickTile(
                                                track = track,
                                                isCurrent = track.id == currentTrackId,
                                                onClick = {
                                                    onPlay(
                                                        continueTracks,
                                                        continueTracks.indexOf(track),
                                                        "continue",
                                                    )
                                                },
                                                modifier = Modifier.width(248.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (quickPicks.isNotEmpty()) {
                            item(key = "quick-picks") {
                                val quickPickQueue = sections
                                    .firstOrNull { it.kind != HomeSectionKind.CHART }
                                    ?.tracks
                                    .orEmpty()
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
                                val sectionEyebrow = when (section.kind) {
                                    HomeSectionKind.ALBUM -> stringResource(R.string.home_album_eyebrow)
                                    HomeSectionKind.ARTIST -> stringResource(R.string.home_artist_eyebrow)
                                    HomeSectionKind.PERSONALIZED -> stringResource(R.string.home_section_eyebrow_for_you)
                                    HomeSectionKind.CHART -> section.eyebrow ?: stringResource(R.string.home_chart_source)
                                    HomeSectionKind.RECOMMENDATIONS -> {
                                        if (sections.firstOrNull() == section) {
                                            stringResource(R.string.home_section_eyebrow_for_you)
                                        } else {
                                            stringResource(R.string.home_section_eyebrow)
                                        }
                                    }
                                }
                                val sourceTag = when (section.kind) {
                                    HomeSectionKind.ALBUM -> "album"
                                    HomeSectionKind.ARTIST -> "artist"
                                    HomeSectionKind.PERSONALIZED -> "personalized"
                                    HomeSectionKind.CHART -> "chart"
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

                                if (section.kind == HomeSectionKind.CHART) {
                                    ChartSectionBlock(
                                        section = section,
                                        isPlaying = isPlaying,
                                        currentTrackId = currentTrackId,
                                        onPlay = onPlay,
                                        onShuffle = {
                                            onPlay(section.tracks.shuffled(), 0, sourceTag)
                                        },
                                    )
                                } else {
                                    Column(modifier = Modifier.padding(top = 32.dp)) {
                                        SectionHeader(
                                            title = section.title,
                                            eyebrow = sectionEyebrow,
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

@Composable
private fun ChartHeroCard(
    track: Track,
    regionLabel: String,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onPlay: () -> Unit,
) {
    Surface(
        onClick = onPlay,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 24.dp),
        shape = RoundedCornerShape(20.dp),
        color = InkElevated,
        contentColor = Cream,
        border = BorderStroke(1.dp, Gold.copy(alpha = 0.32f)),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                TrackArtwork(
                    url = track.artworkUrl,
                    modifier = Modifier.size(76.dp),
                    cornerRadius = 14.dp,
                )
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = Gold,
                    contentColor = Ink,
                    modifier = Modifier.align(Alignment.TopStart).padding(5.dp),
                ) {
                    Text(
                        text = "1",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Ink,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.home_chart_hero_badge).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Gold,
                    letterSpacing = 1.sp,
                    maxLines = 1,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (isCurrent) Gold else Cream,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${track.artist} · $regionLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Surface(
                onClick = onPlay,
                shape = CircleShape,
                color = Gold,
                contentColor = Ink,
            ) {
                Icon(
                    painter = painterResource(
                        if (isPlaying && isCurrent) R.drawable.ic_pause else R.drawable.ic_play,
                    ),
                    contentDescription = stringResource(R.string.home_chart_play),
                    tint = Ink,
                    modifier = Modifier.padding(12.dp).size(24.dp),
                )
            }
        }
    }
}

@Composable
private fun ChartSectionBlock(
    section: com.tamamusic.domain.model.HomeSection,
    isPlaying: Boolean,
    currentTrackId: String?,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    onShuffle: () -> Unit,
) {
    val preview = section.tracks.take(8)
    Column(modifier = Modifier.padding(top = 32.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = (section.eyebrow ?: stringResource(R.string.home_chart_source)).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Gold,
                    letterSpacing = 1.sp,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 22.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = Cream,
                    maxLines = 1,
                )
                if (section.subtitle != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = section.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                        maxLines = 1,
                    )
                }
            }
            IconButton(
                onClick = onShuffle,
                modifier = Modifier.size(42.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_shuffle),
                    contentDescription = stringResource(R.string.home_section_shuffle),
                    tint = Cream,
                    modifier = Modifier.size(20.dp),
                )
            }
            Surface(
                onClick = { onPlay(section.tracks, 0, section.chartRegion?.name?.lowercase() ?: "chart") },
                shape = CircleShape,
                color = Gold,
                contentColor = Ink,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_play),
                    contentDescription = stringResource(R.string.home_section_play_all),
                    tint = Ink,
                    modifier = Modifier.padding(10.dp).size(20.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        preview.forEachIndexed { index, track ->
            ChartRow(
                rank = index + 1,
                track = track,
                isCurrent = track.id == currentTrackId,
                isPlaying = isPlaying,
                onClick = { onPlay(section.tracks, index, section.chartRegion?.name?.lowercase() ?: "chart") },
            )
        }
        if (section.tracks.size > preview.size) {
            Surface(
                onClick = { onPlay(section.tracks, 0, section.chartRegion?.name?.lowercase() ?: "chart") },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                shape = CircleShape,
                color = InkRaised,
                border = BorderStroke(1.dp, Hairline),
            ) {
                Text(
                    text = stringResource(R.string.home_songs_count, section.tracks.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = Gold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ChartRow(
    rank: Int,
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        contentColor = Cream,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = rank.toString().padStart(2, '0'),
                style = MaterialTheme.typography.labelLarge,
                color = if (isCurrent) Gold else Muted,
                modifier = Modifier.width(30.dp),
            )
            TrackArtwork(
                url = track.artworkUrl,
                modifier = Modifier.size(46.dp),
                cornerRadius = 10.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isCurrent) Gold else Cream,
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
            Spacer(Modifier.width(10.dp))
            Text(
                text = formatDuration(track.durationSeconds),
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                painter = painterResource(
                    if (isCurrent && isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                ),
                contentDescription = null,
                tint = if (isCurrent) Gold else Cream.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
