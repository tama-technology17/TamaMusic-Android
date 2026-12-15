package com.tamamusic.ui.stats

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamamusic.R
import com.tamamusic.di.AppContainer
import com.tamamusic.domain.model.ListeningStatsSnapshot
import com.tamamusic.domain.model.StatsPeriod
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.components.AmbientWash
import com.tamamusic.ui.components.CenteredMessage
import com.tamamusic.ui.components.GlassIconButton
import com.tamamusic.ui.components.GlassPanel
import com.tamamusic.ui.components.GoldPillButton
import com.tamamusic.ui.components.SectionEyebrow
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.components.clickableWithoutRipple
import com.tamamusic.ui.components.rememberArtworkColor
import com.tamamusic.ui.player.rememberReducedMotion
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.GoldBright
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.TamaMotion
import com.tamamusic.ui.theme.TamaRadius
import com.tamamusic.util.formatListeningDuration
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val IndonesianLocale: Locale = Locale("id", "ID")

@Composable
fun ListeningStatsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    currentTrackId: String?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val viewModel: ListeningStatsViewModel = viewModel(
        factory = ListeningStatsViewModel.factory(container.listeningStatsStore),
    )
    val period by viewModel.period.collectAsStateWithLifecycle()
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val reduceMotion = rememberReducedMotion()

    val washColor = rememberArtworkColor(snapshot.topTracks.firstOrNull()?.track?.artworkUrl)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Ink)
            .statusBarsPadding(),
    ) {
        AmbientWash(
            color = washColor,
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp),
            intensity = 0.75f,
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "stats-masthead") {
                StatsMasthead(
                    periodLabel = periodLabel(snapshot),
                    onBack = onBack,
                )
            }

            item(key = "stats-periods") {
                PeriodSelector(
                    selected = period,
                    onSelect = viewModel::selectPeriod,
                    reduceMotion = reduceMotion,
                )
            }

            item(key = "stats-content") {
                AnimatedContent(
                    targetState = period,
                    transitionSpec = {
                        (fadeIn(tween(if (reduceMotion) 0 else TamaMotion.standard, easing = TamaMotion.enter)) +
                            slideInVertically(
                                tween(if (reduceMotion) 0 else TamaMotion.emphasized, easing = TamaMotion.enter),
                            ) { it / 18 }) togetherWith
                            (fadeOut(tween(if (reduceMotion) 0 else TamaMotion.quick)) +
                                slideOutVertically(
                                    tween(if (reduceMotion) 0 else TamaMotion.standard),
                                ) { -it / 18 })
                    },
                    label = "stats-period-content",
                ) {
                    StatsContent(
                        snapshot = snapshot,
                        reduceMotion = reduceMotion,
                        currentTrackId = currentTrackId,
                        isPlaying = isPlaying,
                        onPlay = onPlay,
                        onArtistClick = onArtistClick,
                        onAlbumClick = onAlbumClick,
                    )
                }
            }

            item(key = "stats-footer") {
                Text(
                    text = stringResource(R.string.stats_footer_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted.copy(alpha = 0.75f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun StatsMasthead(
    periodLabel: String,
    onBack: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassIconButton(
                iconRes = R.drawable.ic_arrow_back,
                contentDescription = stringResource(R.string.stats_back),
                onClick = onBack,
                size = 42.dp,
                iconSize = 19.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column {
                SectionEyebrow(text = stringResource(R.string.stats_eyebrow))
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.stats_title),
                    style = MaterialTheme.typography.displayMedium,
                    color = Cream,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = periodLabel,
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
        )
    }
}

@Composable
private fun PeriodSelector(
    selected: StatsPeriod,
    onSelect: (StatsPeriod) -> Unit,
    reduceMotion: Boolean,
) {
    val options = listOf(
        StatsPeriod.THIS_WEEK to stringResource(R.string.stats_period_week_short),
        StatsPeriod.THIS_MONTH to stringResource(R.string.stats_period_month_short),
        StatsPeriod.THIS_YEAR to stringResource(R.string.stats_period_year_short),
        StatsPeriod.ALL to stringResource(R.string.stats_period_all_short),
    )
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = CircleShape,
        borderColor = Hairline,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                val background by animateColorAsState(
                    targetValue = if (isSelected) Gold else Color.Transparent,
                    animationSpec = tween(if (reduceMotion) 0 else TamaMotion.standard, easing = TamaMotion.smooth),
                    label = "period-bg",
                )
                val foreground by animateColorAsState(
                    targetValue = if (isSelected) Ink else Muted,
                    animationSpec = tween(if (reduceMotion) 0 else TamaMotion.standard, easing = TamaMotion.smooth),
                    label = "period-fg",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(background)
                        .clickableWithoutRipple { onSelect(value) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 12.5.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        ),
                        color = foreground,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatsContent(
    snapshot: ListeningStatsSnapshot,
    reduceMotion: Boolean,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
) {
    if (snapshot.totalPlays == 0) {
        val periodName = when (snapshot.period) {
            StatsPeriod.THIS_WEEK -> stringResource(R.string.stats_period_week)
            StatsPeriod.THIS_MONTH -> stringResource(R.string.stats_period_month)
            StatsPeriod.THIS_YEAR -> stringResource(R.string.stats_period_year)
            StatsPeriod.ALL -> null
        }
        GlassPanel(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(TamaRadius.lg),
            borderColor = Hairline,
        ) {
            CenteredMessage(
                title = if (periodName == null) {
                    stringResource(R.string.stats_empty_title_all)
                } else {
                    stringResource(
                        R.string.stats_empty_title,
                        periodName.replaceFirstChar { it.lowercase(IndonesianLocale) },
                    )
                },
                body = stringResource(R.string.stats_empty_body),
                iconRes = R.drawable.ic_stat_music,
            )
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        HeroTotalCard(snapshot = snapshot, reduceMotion = reduceMotion)
        DailyChartCard(snapshot = snapshot, reduceMotion = reduceMotion)
        TopTracksSection(
            snapshot = snapshot,
            reduceMotion = reduceMotion,
            currentTrackId = currentTrackId,
            isPlaying = isPlaying,
            onPlay = onPlay,
        )
        if (snapshot.topArtists.isNotEmpty()) {
            TopArtistsSection(
                snapshot = snapshot,
                reduceMotion = reduceMotion,
                onArtistClick = onArtistClick,
            )
        }
        if (snapshot.topAlbums.isNotEmpty()) {
            TopAlbumsSection(
                snapshot = snapshot,
                reduceMotion = reduceMotion,
                onAlbumClick = onAlbumClick,
            )
        }
        if (snapshot.topGenres.isNotEmpty()) {
            TopGenresSection(snapshot = snapshot, reduceMotion = reduceMotion)
        }
    }
}

@Composable
private fun HeroTotalCard(
    snapshot: ListeningStatsSnapshot,
    reduceMotion: Boolean,
) {
    val countUp = remember { Animatable(0f) }
    LaunchedEffect(snapshot.totalPlayedMs) {
        countUp.animateTo(
            targetValue = snapshot.totalPlayedMs.toFloat(),
            animationSpec = tween(
                durationMillis = if (reduceMotion) 0 else TamaMotion.long + 80,
                easing = TamaMotion.enter,
            ),
        )
    }

    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(TamaRadius.xl),
        borderColor = Gold.copy(alpha = 0.18f),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Gold.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_timer),
                        contentDescription = null,
                        tint = Gold,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                SectionEyebrow(text = stringResource(R.string.stats_total_listened))
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = formatListeningDuration(countUp.value.toLong()),
                style = MaterialTheme.typography.displayMedium,
                color = Cream,
                maxLines = 1,
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HeroMetric(
                    iconRes = R.drawable.ic_music_note,
                    value = snapshot.totalPlays.toString(),
                    label = stringResource(R.string.stats_total_plays),
                    modifier = Modifier.weight(1f),
                )
                HeroMetric(
                    iconRes = R.drawable.ic_disc,
                    value = snapshot.uniqueTracks.toString(),
                    label = stringResource(R.string.stats_unique_tracks),
                    modifier = Modifier.weight(1f),
                )
                HeroMetric(
                    iconRes = R.drawable.ic_radio,
                    value = snapshot.uniqueArtists.toString(),
                    label = stringResource(R.string.stats_unique_artists),
                    modifier = Modifier.weight(1f),
                )
                HeroMetric(
                    iconRes = R.drawable.ic_clock,
                    value = formatListeningDuration(snapshot.avgPlayedMsPerDay),
                    label = stringResource(R.string.stats_avg_per_day),
                    modifier = Modifier.weight(1f),
                )
            }

            if (snapshot.totalPlays > 0) {
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(R.drawable.ic_check_circle),
                        contentDescription = null,
                        tint = Gold.copy(alpha = 0.85f),
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = stringResource(R.string.stats_completion),
                        style = MaterialTheme.typography.labelMedium,
                        color = Muted,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "${(snapshot.completionRate * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Cream,
                    )
                }
                Spacer(Modifier.height(8.dp))
                ProportionBar(
                    fraction = snapshot.completionRate,
                    reduceMotion = reduceMotion,
                    animate = true,
                )
            }

            snapshot.mostActiveDay?.takeIf { it.playedMs > 0L }?.let { day ->
                Spacer(Modifier.height(14.dp))
                val dayLabel = remember(day.date) {
                    DateTimeFormatter.ofPattern("EEEE, d MMMM", IndonesianLocale).format(day.date)
                }
                Text(
                    text = stringResource(
                        R.string.stats_most_active_day,
                        dayLabel,
                        formatListeningDuration(day.playedMs),
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                    color = Gold.copy(alpha = 0.8f),
                )
            }
        }
    }
}

@Composable
private fun HeroMetric(
    iconRes: Int,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = Gold.copy(alpha = 0.8f),
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = Cream,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
            color = Muted,
            maxLines = 2,
        )
    }
}

@Composable
private fun DailyChartCard(
    snapshot: ListeningStatsSnapshot,
    reduceMotion: Boolean,
) {
    val points = snapshot.dailySeries
    if (points.isEmpty()) return
    val maxPlayedMs = points.maxOfOrNull { it.playedMs } ?: 0L
    val lastIndex = points.lastIndex

    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(TamaRadius.lg),
        borderColor = Hairline,
    ) {
        Column(Modifier.padding(18.dp)) {
            SectionEyebrow(text = stringResource(R.string.stats_chart_title))
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(
                    if (snapshot.period == StatsPeriod.THIS_YEAR) {
                        R.string.stats_chart_monthly_subtitle
                    } else {
                        R.string.stats_chart_daily_subtitle
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            )
            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(118.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                points.forEachIndexed { index, point ->
                    val fraction = if (maxPlayedMs > 0L) {
                        point.playedMs.toFloat() / maxPlayedMs.toFloat()
                    } else {
                        0f
                    }
                    val animated by animateFloatAsState(
                        targetValue = fraction,
                        animationSpec = tween(
                            durationMillis = if (reduceMotion) 0 else TamaMotion.long,
                            delayMillis = if (reduceMotion) 0 else (index * 24).coerceAtMost(380),
                            easing = TamaMotion.smooth,
                        ),
                        label = "chart-bar-$index",
                    )
                    val isLast = index == lastIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height((118f * animated).dp.coerceAtLeast(if (point.playedMs > 0L) 4.dp else 2.dp))
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        if (isLast) GoldBright else Gold.copy(alpha = 0.9f),
                                        Gold.copy(alpha = 0.35f),
                                    ),
                                ),
                            )
                            .background(Color.White.copy(alpha = if (point.playedMs > 0L) 0f else 0.05f)),
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Hairline),
            )
            Spacer(Modifier.height(9.dp))
            ChartLabels(points = points, period = snapshot.period)
        }
    }
}

@Composable
private fun ChartLabels(
    points: List<com.tamamusic.domain.model.StatsDailyPoint>,
    period: StatsPeriod,
) {
    val labelStyle = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.3.sp)
    when (period) {
        StatsPeriod.THIS_WEEK -> {
            val formatter = remember { DateTimeFormatter.ofPattern("E", IndonesianLocale) }
            Row(modifier = Modifier.fillMaxWidth()) {
                points.forEach { point ->
                    Text(
                        text = formatter.format(point.date).take(2),
                        style = labelStyle,
                        color = Muted.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        StatsPeriod.THIS_MONTH,
        StatsPeriod.ALL,
        -> {
            val formatter = remember { DateTimeFormatter.ofPattern("d MMM", IndonesianLocale) }
            val first = points.firstOrNull()
            val last = points.lastOrNull()
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = first?.let { formatter.format(it.date) }.orEmpty(),
                    style = labelStyle,
                    color = Muted.copy(alpha = 0.8f),
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = last?.let { formatter.format(it.date) }.orEmpty(),
                    style = labelStyle,
                    color = Muted.copy(alpha = 0.8f),
                )
            }
        }

        StatsPeriod.THIS_YEAR -> {
            val formatter = remember { DateTimeFormatter.ofPattern("MMM", IndonesianLocale) }
            Row(modifier = Modifier.fillMaxWidth()) {
                points.forEach { point ->
                    Text(
                        text = formatter.format(point.date).take(3).uppercase(IndonesianLocale),
                        style = labelStyle.copy(fontSize = 9.sp),
                        color = Muted.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(
    eyebrow: String,
    title: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(Modifier.weight(1f)) {
            SectionEyebrow(text = eyebrow)
            Spacer(Modifier.height(4.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = Cream,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        }
    }
}

@Composable
private fun ProportionBar(
    fraction: Float,
    reduceMotion: Boolean,
    animate: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val target = fraction.coerceIn(0f, 1f)
    val animated by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(
            durationMillis = if (reduceMotion || !animate) 0 else TamaMotion.long,
            easing = TamaMotion.smooth,
        ),
        label = "proportion-bar",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color.White.copy(alpha = 0.08f)),
    ) {
        if (animated > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animated)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Gold),
            )
        }
    }
}

@Composable
private fun TopTracksSection(
    snapshot: ListeningStatsSnapshot,
    reduceMotion: Boolean,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
) {
    val ranked = snapshot.topTracks
    if (ranked.isEmpty()) return
    val tracks = ranked.map { it.track }
    val topPlayedMs = ranked.maxOfOrNull { it.playedMs } ?: 0L

    Column {
        SectionHeading(
            eyebrow = stringResource(R.string.stats_ranked_tracks_eyebrow),
            title = stringResource(R.string.stats_top_tracks),
            trailing = {
                GoldPillButton(
                    text = stringResource(R.string.collection_play_all),
                    onClick = { onPlay(tracks, 0, "stats_top_tracks") },
                    iconRes = R.drawable.ic_play,
                    compact = true,
                )
            },
        )
        Spacer(Modifier.height(10.dp))
        GlassPanel(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(TamaRadius.lg),
            borderColor = Hairline,
        ) {
            Column {
                ranked.forEachIndexed { index, entry ->
                    val isCurrent = entry.track.id == currentTrackId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickableWithoutRipple { onPlay(tracks, index, "stats_top_tracks") }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = (index + 1).toString().padStart(2, '0'),
                            style = MaterialTheme.typography.displaySmall.copy(fontSize = 20.sp, lineHeight = 20.sp),
                            color = if (index == 0 || isCurrent) Gold else Muted.copy(alpha = 0.65f),
                            modifier = Modifier.width(30.dp),
                        )
                        TrackArtwork(
                            url = entry.track.artworkUrl,
                            modifier = Modifier.size(46.dp),
                            cornerRadius = TamaRadius.sm,
                            placeholderIconSize = 18.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = entry.track.title,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                ),
                                color = if (isCurrent) Gold else Cream,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = entry.track.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isCurrent && isPlaying) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "♪",
                                style = MaterialTheme.typography.titleMedium,
                                color = Gold,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(
                            horizontalAlignment = Alignment.End,
                            modifier = Modifier.width(92.dp),
                        ) {
                            Text(
                                text = pluralStringResource(R.plurals.stats_plays_count, entry.plays, entry.plays),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = Gold.copy(alpha = 0.9f),
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = formatListeningDuration(entry.playedMs),
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(7.dp))
                            ProportionBar(
                                fraction = if (topPlayedMs > 0L) {
                                    entry.playedMs.toFloat() / topPlayedMs.toFloat()
                                } else {
                                    0f
                                },
                                reduceMotion = reduceMotion,
                            )
                        }
                    }
                    if (index < ranked.lastIndex) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp)
                                .height(1.dp)
                                .background(Hairline.copy(alpha = 0.55f)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RankedRowShell(
    rank: Int,
    onClick: (() -> Unit)?,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickableWithoutRipple(onClick) else Modifier)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = (rank + 1).toString().padStart(2, '0'),
            style = MaterialTheme.typography.displaySmall.copy(fontSize = 20.sp, lineHeight = 20.sp),
            color = if (rank == 0) Gold else Muted.copy(alpha = 0.65f),
            modifier = Modifier.width(30.dp),
        )
        content()
    }
}

@Composable
private fun RankedStatsColumn(
    plays: Int,
    playedMs: Long,
    topPlayedMs: Long,
    reduceMotion: Boolean,
) {
    Column(
        horizontalAlignment = Alignment.End,
        modifier = Modifier.width(92.dp),
    ) {
        Text(
            text = pluralStringResource(R.plurals.stats_plays_count, plays, plays),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = Gold.copy(alpha = 0.9f),
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = formatListeningDuration(playedMs),
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
            maxLines = 1,
        )
        Spacer(Modifier.height(7.dp))
        ProportionBar(
            fraction = if (topPlayedMs > 0L) playedMs.toFloat() / topPlayedMs.toFloat() else 0f,
            reduceMotion = reduceMotion,
        )
    }
}

@Composable
private fun TopArtistsSection(
    snapshot: ListeningStatsSnapshot,
    reduceMotion: Boolean,
    onArtistClick: (String) -> Unit,
) {
    val ranked = snapshot.topArtists
    val topPlayedMs = ranked.maxOfOrNull { it.playedMs } ?: 0L
    Column {
        SectionHeading(
            eyebrow = stringResource(R.string.stats_ranked_tracks_eyebrow),
            title = stringResource(R.string.stats_top_artists),
        )
        Spacer(Modifier.height(10.dp))
        GlassPanel(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(TamaRadius.lg),
            borderColor = Hairline,
        ) {
            Column {
                ranked.forEachIndexed { index, entry ->
                    RankedRowShell(
                        rank = index,
                        onClick = entry.artistId?.let { id -> { onArtistClick(id) } },
                    ) {
                        TrackArtwork(
                            url = entry.artworkUrl,
                            modifier = Modifier.size(46.dp),
                            cornerRadius = 23.dp,
                            placeholderIconSize = 18.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Cream,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = stringResource(R.string.artist_label),
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted,
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        RankedStatsColumn(entry.plays, entry.playedMs, topPlayedMs, reduceMotion)
                    }
                    if (index < ranked.lastIndex) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp)
                                .height(1.dp)
                                .background(Hairline.copy(alpha = 0.55f)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopAlbumsSection(
    snapshot: ListeningStatsSnapshot,
    reduceMotion: Boolean,
    onAlbumClick: (String) -> Unit,
) {
    val ranked = snapshot.topAlbums
    val topPlayedMs = ranked.maxOfOrNull { it.playedMs } ?: 0L
    Column {
        SectionHeading(
            eyebrow = stringResource(R.string.stats_ranked_tracks_eyebrow),
            title = stringResource(R.string.stats_top_albums),
        )
        Spacer(Modifier.height(10.dp))
        GlassPanel(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(TamaRadius.lg),
            borderColor = Hairline,
        ) {
            Column {
                ranked.forEachIndexed { index, entry ->
                    RankedRowShell(
                        rank = index,
                        onClick = entry.albumId?.let { id -> { onAlbumClick(id) } },
                    ) {
                        TrackArtwork(
                            url = entry.artworkUrl,
                            modifier = Modifier.size(46.dp),
                            cornerRadius = TamaRadius.sm,
                            placeholderIconSize = 18.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Cream,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = entry.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        RankedStatsColumn(entry.plays, entry.playedMs, topPlayedMs, reduceMotion)
                    }
                    if (index < ranked.lastIndex) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp)
                                .height(1.dp)
                                .background(Hairline.copy(alpha = 0.55f)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopGenresSection(
    snapshot: ListeningStatsSnapshot,
    reduceMotion: Boolean,
) {
    val ranked = snapshot.topGenres
    val topPlayedMs = ranked.maxOfOrNull { it.playedMs } ?: 0L
    Column {
        SectionHeading(
            eyebrow = stringResource(R.string.stats_ranked_tracks_eyebrow),
            title = stringResource(R.string.stats_top_genres),
        )
        Spacer(Modifier.height(10.dp))
        GlassPanel(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(TamaRadius.lg),
            borderColor = Hairline,
        ) {
            Column {
                ranked.forEachIndexed { index, entry ->
                    RankedRowShell(rank = index, onClick = null) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(Gold.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_audio_lines),
                                contentDescription = null,
                                tint = Gold,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = entry.genre,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Cream,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        RankedStatsColumn(entry.plays, entry.playedMs, topPlayedMs, reduceMotion)
                    }
                    if (index < ranked.lastIndex) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp)
                                .height(1.dp)
                                .background(Hairline.copy(alpha = 0.55f)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun periodLabel(snapshot: ListeningStatsSnapshot): String {
    val dayFmt = DateTimeFormatter.ofPattern("d MMM", IndonesianLocale)
    val dayYearFmt = DateTimeFormatter.ofPattern("d MMM yyyy", IndonesianLocale)
    val monthYearFmt = DateTimeFormatter.ofPattern("MMMM yyyy", IndonesianLocale)
    val monthShortFmt = DateTimeFormatter.ofPattern("MMM yyyy", IndonesianLocale)
    return when (snapshot.period) {
        StatsPeriod.THIS_WEEK ->
            "${dayFmt.format(snapshot.startDate)} – ${dayYearFmt.format(snapshot.endDate)}"

        StatsPeriod.THIS_MONTH -> monthYearFmt.format(snapshot.endDate).replaceFirstChar {
            it.titlecase(IndonesianLocale)
        }

        StatsPeriod.THIS_YEAR -> snapshot.endDate.year.toString()
        StatsPeriod.ALL -> stringResource(
            R.string.stats_period_all_since,
            monthShortFmt.format(snapshot.startDate),
        )
    }
}
