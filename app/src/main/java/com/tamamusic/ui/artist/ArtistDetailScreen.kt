package com.tamamusic.ui.artist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamamusic.R
import com.tamamusic.di.AppContainer
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.components.AlbumCard
import com.tamamusic.ui.components.ArtistCard
import com.tamamusic.ui.components.CenteredMessage
import com.tamamusic.ui.components.EntitySectionTitle
import com.tamamusic.ui.components.GlassIconButton
import com.tamamusic.ui.components.GoldPillButton
import com.tamamusic.ui.components.RetryButton
import com.tamamusic.ui.components.SectionEyebrow
import com.tamamusic.ui.components.SkeletonBox
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.components.TrackRow
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.Muted

@Composable
fun ArtistDetailScreen(
    container: AppContainer,
    artistId: String,
    onBack: () -> Unit,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    currentTrackId: String?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val viewModel: ArtistDetailViewModel = viewModel(
        key = "artist-$artistId",
        factory = ArtistDetailViewModel.factory(container.musicRepository, artistId),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        when (val currentState = state) {
            ArtistDetailUiState.Loading -> item(key = "artist-loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 44.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    SkeletonBox(modifier = Modifier.size(168.dp), cornerRadius = 84.dp)
                }
            }

            is ArtistDetailUiState.Error -> item(key = "artist-error") {
                CenteredMessage(
                    title = stringResource(R.string.artist_load_error_title),
                    body = currentState.message,
                    iconRes = R.drawable.ic_refresh,
                    action = { RetryButton(onClick = viewModel::load) },
                )
            }

            is ArtistDetailUiState.Ready -> {
                val detail = currentState.detail
                val subscriberText = detail.subscriberCountText?.takeIf { it.isNotBlank() }
                val subtitle = detail.artist.subtitle
                val meta = listOfNotNull(subscriberText, subtitle).joinToString(" · ")
                val description = detail.description?.takeIf { it.isNotBlank() }

                item(key = "artist-hero") {
                    ArtistHero(
                        name = detail.artist.title,
                        artworkUrl = detail.artist.artworkUrl,
                        meta = meta,
                        description = description,
                        onBack = onBack,
                        onPlayTop = { onPlay(detail.topTracks, 0, "artist") },
                        hasTopTracks = detail.topTracks.isNotEmpty(),
                    )
                }

                detail.sections.forEachIndexed { sectionIndex, section ->
                    item(key = "artist-section-$sectionIndex-${section.title.orEmpty()}") {
                        Column(modifier = Modifier.padding(top = 28.dp)) {
                            EntitySectionTitle(title = localizedSectionTitle(section.title))
                            Spacer(Modifier.height(14.dp))

                            if (section.tracks.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                ) {
                                    section.tracks.forEachIndexed { index, track ->
                                        TrackRow(
                                            track = track,
                                            index = index + 1,
                                            artworkSize = 52.dp,
                                            artworkCorner = 10.dp,
                                            isCurrent = track.id == currentTrackId,
                                            isPlaying = isPlaying,
                                            onClick = {
                                                onPlay(section.tracks, index, "artist")
                                            },
                                        )
                                    }
                                }
                            }

                            if (section.albums.isNotEmpty()) {
                                if (section.tracks.isNotEmpty()) {
                                    Spacer(Modifier.height(18.dp))
                                }
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(section.albums, key = { it.id }) { album ->
                                        AlbumCard(
                                            album = album,
                                            onClick = { onAlbumClick(album.id) },
                                        )
                                    }
                                }
                            }

                            if (section.artists.isNotEmpty()) {
                                if (section.tracks.isNotEmpty() || section.albums.isNotEmpty()) {
                                    Spacer(Modifier.height(18.dp))
                                }
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(section.artists, key = { it.id }) { artist ->
                                        ArtistCard(
                                            artist = artist,
                                            onClick = { onArtistClick(artist.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistHero(
    name: String,
    artworkUrl: String?,
    meta: String,
    description: String?,
    onBack: () -> Unit,
    onPlayTop: () -> Unit,
    hasTopTracks: Boolean,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(462.dp),
    ) {
        TrackArtwork(
            url = artworkUrl,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = 0.dp,
            placeholderIconSize = 80.dp,
            requestSizePx = 1024,
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Ink.copy(alpha = 0.55f),
                        0.3f to Ink.copy(alpha = 0.30f),
                        0.62f to Ink.copy(alpha = 0.70f),
                        1f to Ink,
                    ),
                ),
        )
        GlassIconButton(
            iconRes = R.drawable.ic_arrow_back,
            contentDescription = stringResource(R.string.detail_back),
            onClick = onBack,
            size = 40.dp,
            iconSize = 19.dp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp),
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(126.dp)
                    .clip(CircleShape)
                    .background(Ink)
                    .border(2.dp, Gold.copy(alpha = 0.55f), CircleShape)
                    .padding(4.dp),
            ) {
                TrackArtwork(
                    url = artworkUrl,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 63.dp,
                    placeholderIconSize = 44.dp,
                )
            }
            Spacer(Modifier.height(18.dp))
            SectionEyebrow(text = stringResource(R.string.artist_hero_eyebrow))
            Spacer(Modifier.height(7.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.displaySmall,
                color = Cream,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (hasTopTracks) {
                Spacer(Modifier.height(15.dp))
                GoldPillButton(
                    text = stringResource(R.string.artist_play_top),
                    onClick = onPlayTop,
                    iconRes = R.drawable.ic_play,
                    compact = true,
                )
            }
            if (!description.isNullOrBlank()) {
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                        .background(Ink.copy(alpha = 0.45f))
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                ) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = Cream.copy(alpha = 0.78f),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun localizedSectionTitle(title: String?): String {
    if (title.isNullOrBlank()) return stringResource(R.string.home_artist_eyebrow)
    return when (title.lowercase()) {
        "top songs" -> stringResource(R.string.artist_section_top_songs)
        "albums" -> stringResource(R.string.artist_section_albums)
        "singles & eps" -> stringResource(R.string.artist_section_singles)
        "videos" -> stringResource(R.string.artist_section_videos)
        "live performances" -> stringResource(R.string.artist_section_live)
        "fans might also like" -> stringResource(R.string.artist_section_fans_also_like)
        else -> title
    }
}
