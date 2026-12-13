package com.tamamusic.ui.artist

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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.tamamusic.ui.components.RetryButton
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        DetailTopBar(
            title = stringResource(R.string.home_artist_eyebrow),
            onBack = onBack,
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(bottom = 24.dp),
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
                    item(key = "artist-header") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            TrackArtwork(
                                url = detail.artist.artworkUrl,
                                modifier = Modifier.size(168.dp),
                                cornerRadius = 84.dp,
                                placeholderIconSize = 52.dp,
                            )
                            Spacer(Modifier.height(20.dp))
                            Text(
                                text = detail.artist.title,
                                style = MaterialTheme.typography.displayMedium,
                                color = Cream,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val subscriberText = detail.subscriberCountText
                                ?.takeIf { it.isNotBlank() }
                            val subtitle = detail.artist.subtitle
                            if (subscriberText != null || subtitle != null) {
                                Spacer(Modifier.height(7.dp))
                                Text(
                                    text = listOfNotNull(subscriberText, subtitle)
                                        .joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Muted,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (detail.topTracks.isNotEmpty()) {
                                Spacer(Modifier.height(18.dp))
                                Surface(
                                    onClick = { onPlay(detail.topTracks, 0, "artist") },
                                    shape = CircleShape,
                                    color = Gold,
                                    contentColor = Ink,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_play),
                                            contentDescription = null,
                                            tint = Ink,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.size(8.dp))
                                        Text(
                                            text = stringResource(R.string.artist_play_top),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = Ink,
                                        )
                                    }
                                }
                            }
                            val description = detail.description?.takeIf { it.isNotBlank() }
                            if (description != null) {
                                Spacer(Modifier.height(18.dp))
                                Text(
                                    text = description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Muted,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    detail.sections.forEachIndexed { sectionIndex, section ->
                        item(key = "artist-section-$sectionIndex-${section.title.orEmpty()}") {
                            Column(modifier = Modifier.padding(top = 30.dp)) {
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
                                                artworkSize = 56.dp,
                                                artworkCorner = 10.dp,
                                                isCurrent = track.id == currentTrackId,
                                                isPlaying = isPlaying,
                                                onClick = { onPlay(section.tracks, index, "artist") },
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
}

@Composable
private fun DetailTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                painter = painterResource(R.drawable.ic_arrow_back),
                contentDescription = stringResource(R.string.detail_back),
                tint = Cream,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = Muted,
        )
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
