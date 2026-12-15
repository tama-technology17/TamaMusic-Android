package com.tamamusic.ui.home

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.tamamusic.R
import com.tamamusic.domain.model.HomeSection
import com.tamamusic.domain.model.HomeSectionKind
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.components.AmbientWash
import com.tamamusic.ui.components.CenteredMessage
import com.tamamusic.ui.components.GhostPillButton
import com.tamamusic.ui.components.GlassIconButton
import com.tamamusic.ui.components.GoldPillButton
import com.tamamusic.ui.components.RetryButton
import com.tamamusic.ui.components.SectionEyebrow
import com.tamamusic.ui.components.TrackRow
import com.tamamusic.ui.components.rememberArtworkColor
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Muted

/**
 * Full, ranked list for a home section (currently the chart sections). Opening
 * this screen never starts playback; audio only begins when the user taps a
 * row or one of the explicit play buttons.
 */
@Composable
fun SectionTrackListScreen(
    section: HomeSection?,
    isLoading: Boolean,
    onBack: () -> Unit,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    currentTrackId: String?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val washColor = rememberArtworkColor(
        section?.artworkUrl ?: section?.tracks?.firstOrNull()?.artworkUrl,
    )
    val sourceTag = when (section?.kind) {
        HomeSectionKind.CHART -> "chart"
        HomeSectionKind.ALBUM -> "album"
        HomeSectionKind.ARTIST -> "artist"
        HomeSectionKind.PERSONALIZED -> "personalized"
        else -> "home"
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        AmbientWash(
            color = washColor,
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp),
            intensity = 0.85f,
        )

        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 20.dp, top = 6.dp, bottom = 2.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                GlassIconButton(
                    iconRes = R.drawable.ic_arrow_back,
                    contentDescription = stringResource(R.string.detail_back),
                    onClick = onBack,
                    size = 40.dp,
                    iconSize = 19.dp,
                )
            }

            when {
                section != null -> SectionTrackListContent(
                    section = section,
                    sourceTag = sourceTag,
                    onPlay = onPlay,
                    currentTrackId = currentTrackId,
                    isPlaying = isPlaying,
                )

                isLoading -> Box(Modifier.fillMaxSize())

                else -> CenteredMessage(
                    title = stringResource(R.string.section_list_empty_title),
                    body = stringResource(R.string.section_list_empty_body),
                    iconRes = R.drawable.ic_refresh,
                    action = { RetryButton(onClick = onBack, label = stringResource(R.string.detail_back)) },
                )
            }
        }
    }
}

@Composable
private fun SectionTrackListContent(
    section: HomeSection,
    sourceTag: String,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    currentTrackId: String?,
    isPlaying: Boolean,
) {
    val eyebrow = when (section.kind) {
        HomeSectionKind.CHART -> section.eyebrow ?: stringResource(R.string.home_chart_source)
        HomeSectionKind.ALBUM -> stringResource(R.string.home_album_eyebrow)
        HomeSectionKind.ARTIST -> stringResource(R.string.home_artist_eyebrow)
        HomeSectionKind.PERSONALIZED -> stringResource(R.string.home_section_eyebrow_for_you)
        HomeSectionKind.RECOMMENDATIONS -> stringResource(R.string.home_section_eyebrow)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 36.dp),
    ) {
        item(key = "header") {
            Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 6.dp)) {
                SectionEyebrow(text = eyebrow)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.displaySmall,
                    color = Cream,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.home_songs_count, section.tracks.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    GoldPillButton(
                        text = stringResource(R.string.album_play_all),
                        onClick = { onPlay(section.tracks, 0, sourceTag) },
                        iconRes = R.drawable.ic_play,
                        compact = true,
                    )
                    GhostPillButton(
                        text = stringResource(R.string.collection_shuffle),
                        onClick = { onPlay(section.tracks.shuffled(), 0, sourceTag) },
                        iconRes = R.drawable.ic_shuffle,
                        compact = true,
                    )
                }
                Spacer(Modifier.height(14.dp))
            }
        }

        itemsIndexed(
            items = section.tracks,
            key = { index, track -> "${track.id}-$index" },
        ) { index, track ->
            TrackRow(
                track = track,
                onClick = { onPlay(section.tracks, index, sourceTag) },
                modifier = Modifier.padding(horizontal = 2.dp),
                index = index + 1,
                isCurrent = track.id == currentTrackId,
                isPlaying = isPlaying,
                showVersionBadge = true,
            )
        }

        item(key = "footer-space") {
            Spacer(Modifier.height(28.dp))
        }
    }
}
