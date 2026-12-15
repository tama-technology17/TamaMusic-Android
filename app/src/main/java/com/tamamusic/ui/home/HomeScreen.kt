package com.tamamusic.ui.home

import android.text.format.DateUtils
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import com.tamamusic.domain.model.HomeSection
import com.tamamusic.domain.model.HomeSectionKind
import com.tamamusic.domain.model.Track
import com.tamamusic.domain.model.versionLabel
import com.tamamusic.ui.components.AmbientWash
import com.tamamusic.ui.components.BrandMark
import com.tamamusic.ui.components.CenteredMessage
import com.tamamusic.ui.components.GhostPillButton
import com.tamamusic.ui.components.GlassPanel
import com.tamamusic.ui.components.GoldPillButton
import com.tamamusic.ui.components.HomeSkeleton
import com.tamamusic.ui.components.MetricDivider
import com.tamamusic.ui.components.RetryButton
import com.tamamusic.ui.components.SectionEyebrow
import com.tamamusic.ui.components.SectionHeader
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.components.TrackCard
import com.tamamusic.ui.components.clickableWithoutRipple
import com.tamamusic.ui.components.rememberArtworkColor
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.TamaMotion
import com.tamamusic.ui.theme.TamaRadius
import com.tamamusic.util.formatDuration
import java.time.LocalTime

@Composable
fun HomeScreen(
    container: AppContainer,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onSeeAllSection: (HomeSection) -> Unit,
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
    val continueItems by viewModel.continueItems.collectAsStateWithLifecycle()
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
        continueItems = continueItems,
        onPlay = onPlay,
        onAlbumClick = onAlbumClick,
        onArtistClick = onArtistClick,
        onSeeAllSection = onSeeAllSection,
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
    continueItems: List<ContinueItem>,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onSeeAllSection: (HomeSection) -> Unit,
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

    val chipTitles = remember(sections) { sections.map { it.title }.distinct() }
    val visibleSections = remember(sections, selectedSectionTitle) {
        if (selectedSectionTitle == null) sections
        else sections.filter { it.title == selectedSectionTitle }
    }
    val quickPickSection = remember(sections, selectedSectionTitle) {
        if (selectedSectionTitle == null) {
            sections.firstOrNull { it.kind != HomeSectionKind.CHART && it.tracks.size >= 3 }
        } else {
            null
        }
    }
    val quickPicks = quickPickSection?.tracks?.take(4).orEmpty()
    val heroCharts = remember(sections, selectedSectionTitle) {
        if (selectedSectionTitle == null) {
            sections.filter {
                it.kind == HomeSectionKind.CHART && it.tracks.isNotEmpty()
            }
        } else {
            emptyList()
        }
    }
    // The bento quick-pick board already previews one section, so its rail is
    // skipped to avoid showing the same songs twice.
    val railSections = remember(visibleSections, quickPicks, quickPickSection) {
        if (quickPicks.isEmpty() || quickPickSection == null) {
            visibleSections
        } else {
            visibleSections.filterNot {
                it.title == quickPickSection.title && it.kind == quickPickSection.kind
            }
        }
    }
    val isRefreshing = (state as? HomeUiState.Ready)?.isRefreshing == true

    Box(modifier = modifier.fillMaxSize().statusBarsPadding()) {
        val washSource = heroCharts.firstOrNull()?.artworkUrl
            ?: sections.firstOrNull()?.artworkUrl
        val washColor = rememberArtworkColor(washSource)
        AmbientWash(
            color = washColor,
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp),
            intensity = 0.9f,
        )

        Column(Modifier.fillMaxSize()) {
            HomeTopBar(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                chipTitles = chipTitles,
                selectedSectionTitle = selectedSectionTitle,
                onSelectSection = { selectedSectionTitle = it },
            )

            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 36.dp),
                ) {
                    item(key = "masthead") {
                        HomeMasthead(
                            greeting = greeting,
                            onSearchClick = onSearchClick,
                        )
                    }

                    when (state) {
                        HomeUiState.Loading -> item(key = "loading") {
                            HomeSkeleton(modifier = Modifier.padding(top = 26.dp))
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
                            if (heroCharts.isNotEmpty()) {
                                item(key = "chart-hero") {
                                    ChartHeroPager(
                                        charts = heroCharts,
                                        currentTrackId = currentTrackId,
                                        isPlaying = isPlaying,
                                        onPlay = onPlay,
                                    )
                                }
                            }

                            if (continueItems.isNotEmpty()) {
                                item(key = "continue-listening") {
                                    ContinueListeningRail(
                                        items = continueItems,
                                        currentTrackId = currentTrackId,
                                        onPlay = onPlay,
                                    )
                                }
                            }

                            if (quickPicks.isNotEmpty() && quickPickSection != null) {
                                item(key = "quick-picks") {
                                    QuickPicksBoard(
                                        section = quickPickSection,
                                        isPlaying = isPlaying,
                                        currentTrackId = currentTrackId,
                                        onPlay = onPlay,
                                    )
                                }
                            }

                            railSections.forEachIndexed { index, section ->
                                item(
                                    key = "section-${section.kind}-${section.title}-" +
                                        "${section.tracks.firstOrNull()?.id ?: index}",
                                ) {
                                    if (section.kind == HomeSectionKind.CHART) {
                                        ChartSectionBlock(
                                            section = section,
                                            isPlaying = isPlaying,
                                            currentTrackId = currentTrackId,
                                            onPlay = onPlay,
                                            onSeeAll = { onSeeAllSection(section) },
                                        )
                                    } else {
                                        RecommendationRail(
                                            section = section,
                                            large = index == 0,
                                            isPlaying = isPlaying,
                                            currentTrackId = currentTrackId,
                                            onPlay = onPlay,
                                            onAlbumClick = onAlbumClick,
                                            onArtistClick = onArtistClick,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "footer") {
                        HomeFooter()
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeTopBar(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    chipTitles: List<String>,
    selectedSectionTitle: String?,
    onSelectSection: (String?) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark(size = 34)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp,
                    ),
                    color = Cream,
                )
                Text(
                    text = "MUSIC",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 3.sp),
                    color = Gold.copy(alpha = 0.85f),
                )
            }
            IconButton(
                onClick = onRefresh,
                enabled = !isRefreshing,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_refresh),
                    contentDescription = stringResource(R.string.home_refresh),
                    tint = if (isRefreshing) Gold else Cream,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "chip-all") {
                HomeFilterChip(
                    label = stringResource(R.string.home_chip_all),
                    selected = selectedSectionTitle == null,
                    onClick = { onSelectSection(null) },
                )
            }
            items(chipTitles, key = { it }) { title ->
                HomeFilterChip(
                    label = title,
                    selected = selectedSectionTitle == title,
                    onClick = { onSelectSection(title) },
                )
            }
        }
    }
}

@Composable
private fun HomeMasthead(
    greeting: String,
    onSearchClick: () -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = 20.dp).padding(top = 22.dp)) {
        Text(
            text = greeting.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = Gold,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.home_headline_editorial),
            style = MaterialTheme.typography.displayMedium.copy(
                fontSize = 44.sp,
                lineHeight = 45.sp,
            ),
            color = Cream,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.home_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
        )
        Spacer(Modifier.height(20.dp))
        GlassPanel(
            modifier = Modifier
                .fillMaxWidth()
                .clickableWithoutRipple(onSearchClick),
            shape = CircleShape,
            borderColor = Hairline,
        ) {
            Row(
                modifier = Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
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
                    text = stringResource(R.string.home_search_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = CircleShape,
                    color = Gold,
                    contentColor = Ink,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_forward),
                        contentDescription = null,
                        tint = Ink,
                        modifier = Modifier.padding(9.dp).size(17.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChartHeroPager(
    charts: List<HomeSection>,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlay: (List<Track>, Int, String?) -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { charts.size })
    LaunchedEffect(charts.size) {
        if (pagerState.currentPage >= charts.size && charts.isNotEmpty()) {
            pagerState.scrollToPage(0)
        }
    }
    Column(Modifier.padding(top = 28.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionEyebrow(text = stringResource(R.string.home_chart_source))
            Spacer(Modifier.width(8.dp))
            MetricDivider()
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.home_hero_editorial_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(12.dp))
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 20.dp),
            pageSpacing = 12.dp,
        ) { page ->
            val section = charts[page]
            val track = section.tracks.firstOrNull()
            if (track != null) {
                ChartHeroCard(
                    track = track,
                    regionLabel = section.title,
                    isCurrent = track.id == currentTrackId,
                    isPlaying = isPlaying,
                    onClick = {
                        onPlay(
                            section.tracks,
                            0,
                            section.chartRegion?.name?.lowercase() ?: "chart",
                        )
                    },
                )
            }
        }
        if (charts.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                charts.indices.forEach { index ->
                    val active = pagerState.currentPage == index
                    val width by animateDpAsState(
                        targetValue = if (active) 22.dp else 6.dp,
                        animationSpec = androidx.compose.animation.core.tween(TamaMotion.standard),
                        label = "hero-dot-width",
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .width(width)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(if (active) Gold else Color.White.copy(alpha = 0.2f)),
                    )
                }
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
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(286.dp)
            .clip(RoundedCornerShape(TamaRadius.xl))
            .clickableWithoutRipple(onClick),
    ) {
        TrackArtwork(
            url = track.artworkUrl,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = 0.dp,
            placeholderIconSize = 64.dp,
            requestSizePx = 1024,
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Ink.copy(alpha = 0.08f),
                        0.45f to Ink.copy(alpha = 0.32f),
                        1f to Ink.copy(alpha = 0.94f),
                    ),
                ),
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = Gold,
                contentColor = Ink,
            ) {
                Text(
                    text = stringResource(R.string.home_chart_hero_badge).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Ink,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = CircleShape,
                color = Ink.copy(alpha = 0.55f),
                contentColor = Cream,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
            ) {
                Text(
                    text = regionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = Cream,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                )
            }
        }
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = "01",
                style = MaterialTheme.typography.displayMedium.copy(
                    fontSize = 52.sp,
                    lineHeight = 48.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = Color.White.copy(alpha = 0.22f),
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(18.dp),
        ) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.headlineLarge,
                color = Cream,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = buildString {
                    append(track.artist)
                    track.versionLabel()?.let { append(" · ").append(it) }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = Cream.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = Gold,
                    contentColor = Ink,
                ) {
                    Icon(
                        painter = painterResource(
                            if (isCurrent && isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                        ),
                        contentDescription = stringResource(R.string.home_chart_play),
                        tint = Ink,
                        modifier = Modifier.padding(11.dp).size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.home_chart_play_all),
                    style = MaterialTheme.typography.labelMedium,
                    color = Cream.copy(alpha = 0.65f),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ContinueListeningRail(
    items: List<ContinueItem>,
    currentTrackId: String?,
    onPlay: (List<Track>, Int, String?) -> Unit,
) {
    Column(Modifier.padding(top = 30.dp)) {
        SectionHeader(
            title = stringResource(R.string.home_continue_title),
            eyebrow = stringResource(R.string.home_continue_subtitle),
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(12.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(items, key = { _, item -> "continue-${item.track.id}" }) { index, item ->
                ContinueCard(
                    item = item,
                    isCurrent = item.track.id == currentTrackId,
                    onClick = {
                        onPlay(items.map { it.track }, index, "continue")
                    },
                )
            }
        }
    }
}

@Composable
private fun ContinueCard(
    item: ContinueItem,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    val progress by animateFloatAsState(
        targetValue = item.progress,
        animationSpec = androidx.compose.animation.core.tween(TamaMotion.emphasized),
        label = "continue-progress",
    )
    val relative = remember(item.lastPlayedMs) {
        DateUtils.getRelativeTimeSpanString(
            item.lastPlayedMs,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
        ).toString()
    }
    GlassPanel(
        modifier = Modifier
            .width(282.dp)
            .clickableWithoutRipple(onClick),
        shape = RoundedCornerShape(TamaRadius.lg),
        borderColor = if (isCurrent) Gold.copy(alpha = 0.5f) else Hairline,
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArtwork(
                url = item.track.artworkUrl,
                modifier = Modifier.size(64.dp),
                cornerRadius = TamaRadius.sm,
                placeholderIconSize = 22.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.track.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (isCurrent) Gold else Cream,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = item.track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(3.dp)
                            .background(Gold),
                    )
                }
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (item.completed) {
                            stringResource(R.string.home_continue_completed)
                        } else {
                            stringResource(
                                R.string.home_continue_progress,
                                (progress * 100).toInt().coerceIn(0, 100),
                            )
                        },
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
                        color = Gold.copy(alpha = 0.85f),
                    )
                    Spacer(Modifier.width(6.dp))
                    MetricDivider()
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = relative,
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.2.sp),
                        color = Muted.copy(alpha = 0.75f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickPicksBoard(
    section: HomeSection,
    isPlaying: Boolean,
    currentTrackId: String?,
    onPlay: (List<Track>, Int, String?) -> Unit,
) {
    val tracks = section.tracks.take(4)
    if (tracks.isEmpty()) return
    Column(Modifier.padding(top = 32.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                SectionEyebrow(text = stringResource(R.string.home_section_eyebrow_for_you))
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.home_quick_picks),
                    style = MaterialTheme.typography.headlineSmall,
                    color = Cream,
                )
            }
            GhostPillButton(
                text = stringResource(R.string.home_shuffle_short),
                onClick = { onPlay(section.tracks.shuffled(), 0, "home") },
                iconRes = R.drawable.ic_shuffle,
                compact = true,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            QuickPickLarge(
                track = tracks[0],
                isCurrent = tracks[0].id == currentTrackId,
                onClick = { onPlay(section.tracks, 0, "home") },
                modifier = Modifier.weight(1.15f),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tracks.drop(1).forEach { track ->
                    QuickPickMini(
                        track = track,
                        isCurrent = track.id == currentTrackId,
                        onClick = {
                            onPlay(section.tracks, section.tracks.indexOf(track), "home")
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickPickLarge(
    track: Track,
    isCurrent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(202.dp)
            .clip(RoundedCornerShape(TamaRadius.lg))
            .clickableWithoutRipple(onClick),
    ) {
        TrackArtwork(
            url = track.artworkUrl,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = 0.dp,
            placeholderIconSize = 40.dp,
            requestSizePx = 640,
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Ink.copy(alpha = 0.05f),
                        0.55f to Ink.copy(alpha = 0.4f),
                        1f to Ink.copy(alpha = 0.92f),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(14.dp),
        ) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleLarge,
                color = if (isCurrent) Gold else Cream,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = Cream.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Surface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp),
            shape = CircleShape,
            color = Ink.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_play),
                contentDescription = null,
                tint = Cream,
                modifier = Modifier.padding(8.dp).size(16.dp),
            )
        }
    }
}

@Composable
private fun QuickPickMini(
    track: Track,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .clickableWithoutRipple(onClick),
        shape = RoundedCornerShape(TamaRadius.md),
        borderColor = if (isCurrent) Gold.copy(alpha = 0.45f) else Hairline,
    ) {
        Row(
            modifier = Modifier.padding(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArtwork(
                url = track.artworkUrl,
                modifier = Modifier.size(44.dp),
                cornerRadius = TamaRadius.xs,
                placeholderIconSize = 16.dp,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.labelLarge,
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
        }
    }
}

@Composable
private fun RecommendationRail(
    section: HomeSection,
    large: Boolean,
    isPlaying: Boolean,
    currentTrackId: String?,
    onPlay: (List<Track>, Int, String?) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
) {
    val eyebrow = when (section.kind) {
        HomeSectionKind.ALBUM -> stringResource(R.string.home_album_eyebrow)
        HomeSectionKind.ARTIST -> stringResource(R.string.home_artist_eyebrow)
        HomeSectionKind.PERSONALIZED -> stringResource(R.string.home_section_eyebrow_for_you)
        HomeSectionKind.CHART -> section.eyebrow ?: stringResource(R.string.home_chart_source)
        HomeSectionKind.RECOMMENDATIONS -> stringResource(R.string.home_section_eyebrow)
    }
    val sourceTag = when (section.kind) {
        HomeSectionKind.ALBUM -> "album"
        HomeSectionKind.ARTIST -> "artist"
        HomeSectionKind.PERSONALIZED -> "personalized"
        HomeSectionKind.CHART -> "chart"
        HomeSectionKind.RECOMMENDATIONS -> "home"
    }
    val headerClick: (() -> Unit)? = when {
        section.kind == HomeSectionKind.ALBUM && section.albumId != null -> {
            { onAlbumClick(section.albumId) }
        }
        (section.kind == HomeSectionKind.ARTIST || section.kind == HomeSectionKind.PERSONALIZED) &&
            section.artistId != null -> {
            { onArtistClick(section.artistId) }
        }
        else -> null
    }
    Column(Modifier.padding(top = 32.dp)) {
        SectionHeader(
            title = section.title,
            eyebrow = eyebrow,
            subtitle = section.subtitle,
            onClick = headerClick,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(13.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(
                items = section.tracks,
                key = { _, track -> track.id },
            ) { index, track ->
                TrackCard(
                    track = track,
                    width = if (large) 168.dp else 152.dp,
                    isCurrent = track.id == currentTrackId,
                    isPlaying = isPlaying,
                    onClick = { onPlay(section.tracks, index, sourceTag) },
                )
            }
        }
    }
}

@Composable
private fun ChartSectionBlock(
    section: HomeSection,
    isPlaying: Boolean,
    currentTrackId: String?,
    onPlay: (List<Track>, Int, String?) -> Unit,
    onSeeAll: () -> Unit,
) {
    val preview = section.tracks.take(6)
    val region = section.chartRegion?.name?.lowercase() ?: "chart"
    Column(Modifier.padding(top = 34.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                SectionEyebrow(text = section.eyebrow ?: stringResource(R.string.home_chart_source))
                Spacer(Modifier.height(4.dp))
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.headlineSmall,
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
            IconButton(onClick = { onPlay(section.tracks.shuffled(), 0, region) }) {
                Icon(
                    painter = painterResource(R.drawable.ic_shuffle),
                    contentDescription = stringResource(R.string.home_section_shuffle),
                    tint = Cream,
                    modifier = Modifier.size(19.dp),
                )
            }
            GoldPillButton(
                text = stringResource(R.string.home_play_short),
                onClick = { onPlay(section.tracks, 0, region) },
                iconRes = R.drawable.ic_play,
                compact = true,
            )
        }
        Spacer(Modifier.height(14.dp))
        preview.forEachIndexed { index, track ->
            ChartRow(
                rank = index + 1,
                track = track,
                isCurrent = track.id == currentTrackId,
                isPlaying = isPlaying,
                onClick = { onPlay(section.tracks, index, region) },
            )
        }
        if (section.tracks.size > preview.size) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.home_songs_count, section.tracks.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = Muted,
                    modifier = Modifier.weight(1f),
                )
                GhostPillButton(
                    text = stringResource(R.string.home_see_all),
                    onClick = onSeeAll,
                    compact = true,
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickableWithoutRipple(onClick)
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = rank.toString().padStart(2, '0'),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = if (rank <= 3) Gold else Muted.copy(alpha = 0.75f),
            modifier = Modifier.width(30.dp),
        )
        TrackArtwork(
            url = track.artworkUrl,
            modifier = Modifier.size(48.dp),
            cornerRadius = TamaRadius.sm,
            placeholderIconSize = 18.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                ),
                color = if (isCurrent) Gold else Cream,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = buildString {
                    append(track.artist)
                    track.versionLabel()?.let { append(" · ").append(it) }
                },
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = formatDuration(track.durationSeconds),
            style = MaterialTheme.typography.labelMedium,
            color = Muted.copy(alpha = 0.8f),
        )
        Spacer(Modifier.width(10.dp))
        Icon(
            painter = painterResource(
                if (isCurrent && isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
            ),
            contentDescription = null,
            tint = if (isCurrent) Gold else Cream.copy(alpha = 0.6f),
            modifier = Modifier.size(17.dp),
        )
    }
}

@Composable
private fun HomeFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) Gold else Color.White.copy(alpha = 0.05f),
        contentColor = if (selected) Ink else Cream,
        border = BorderStroke(1.dp, if (selected) Gold else Hairline),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            ),
            color = if (selected) Ink else Cream,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun HomeFooter() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 42.dp, start = 20.dp, end = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BrandMark(size = 26)
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.home_footer),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
            color = Muted.copy(alpha = 0.55f),
            textAlign = TextAlign.Center,
        )
    }
}
