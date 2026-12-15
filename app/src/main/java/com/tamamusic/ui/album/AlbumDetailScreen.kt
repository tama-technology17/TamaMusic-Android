package com.tamamusic.ui.album

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamamusic.R
import com.tamamusic.di.AppContainer
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.components.AlbumCard
import com.tamamusic.ui.components.CenteredMessage
import com.tamamusic.ui.components.EntitySectionTitle
import com.tamamusic.ui.components.GhostPillButton
import com.tamamusic.ui.components.GlassIconButton
import com.tamamusic.ui.components.GoldPillButton
import com.tamamusic.ui.components.RetryButton
import com.tamamusic.ui.components.SectionEyebrow
import com.tamamusic.ui.components.SkeletonBox
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.components.TrackRow
import com.tamamusic.ui.components.clickableWithoutRipple
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.TamaRadius

@Composable
fun AlbumDetailScreen(
    container: AppContainer,
    albumId: String,
    onBack: () -> Unit,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    currentTrackId: String?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val viewModel: AlbumDetailViewModel = viewModel(
        key = "album-$albumId",
        factory = AlbumDetailViewModel.factory(container.musicRepository, albumId),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        when (val currentState = state) {
            AlbumDetailUiState.Loading -> item(key = "album-loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 44.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    SkeletonBox(modifier = Modifier.size(224.dp), cornerRadius = 20.dp)
                }
            }

            is AlbumDetailUiState.Error -> item(key = "album-error") {
                CenteredMessage(
                    title = stringResource(R.string.album_load_error_title),
                    body = currentState.message,
                    iconRes = R.drawable.ic_refresh,
                    action = { RetryButton(onClick = viewModel::load) },
                )
            }

            is AlbumDetailUiState.Ready -> {
                val detail = currentState.detail
                val eyebrow = listOfNotNull(
                    detail.type?.takeIf { it.isNotBlank() },
                    detail.album.year?.toString(),
                ).joinToString(" · ")

                item(key = "album-hero") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(388.dp),
                    ) {
                        TrackArtwork(
                            url = detail.album.artworkUrl,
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
                                        0f to Ink.copy(alpha = 0.44f),
                                        0.35f to Ink.copy(alpha = 0.12f),
                                        0.68f to Ink.copy(alpha = 0.62f),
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
                        Text(
                            text = stringResource(R.string.album_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = Cream.copy(alpha = 0.7f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(20.dp),
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 18.dp),
                        ) {
                            if (eyebrow.isNotBlank()) {
                                SectionEyebrow(text = eyebrow)
                                Spacer(Modifier.height(7.dp))
                            }
                            Text(
                                text = detail.album.title,
                                style = MaterialTheme.typography.displaySmall,
                                color = Cream,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(5.dp))
                            val artistId = detail.artistId
                            Text(
                                text = detail.album.artist,
                                style = MaterialTheme.typography.titleMedium,
                                color = Gold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(TamaRadius.xs))
                                    .then(
                                        if (artistId != null) {
                                            Modifier.clickable { onArtistClick(artistId) }
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(vertical = 3.dp),
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = pluralStringResource(
                                    R.plurals.search_results_count,
                                    detail.tracks.size,
                                    detail.tracks.size,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = Cream.copy(alpha = 0.66f),
                            )
                            if (detail.tracks.isNotEmpty()) {
                                Spacer(Modifier.height(15.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    GoldPillButton(
                                        text = stringResource(R.string.album_play_all),
                                        onClick = { onPlay(detail.tracks, 0, "album") },
                                        iconRes = R.drawable.ic_play,
                                        compact = true,
                                    )
                                    GhostPillButton(
                                        text = stringResource(R.string.collection_shuffle),
                                        onClick = {
                                            onPlay(detail.tracks.shuffled(), 0, "album")
                                        },
                                        iconRes = R.drawable.ic_shuffle,
                                        compact = true,
                                    )
                                }
                            }
                        }
                    }
                }

                val description = detail.description?.takeIf { it.isNotBlank() }
                if (description != null) {
                    item(key = "album-description") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(52.dp)
                                    .clip(CircleShape)
                                    .background(Gold.copy(alpha = 0.55f)),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Muted,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                if (detail.tracks.isNotEmpty()) {
                    item(key = "album-track-header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SectionEyebrow(text = stringResource(R.string.album_tracks_eyebrow))
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = pluralStringResource(
                                    R.plurals.search_results_count,
                                    detail.tracks.size,
                                    detail.tracks.size,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = Muted.copy(alpha = 0.8f),
                            )
                        }
                    }
                    item(key = "album-tracks") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                        ) {
                            detail.tracks.forEachIndexed { index, track ->
                                TrackRow(
                                    track = track,
                                    index = index + 1,
                                    artworkSize = 52.dp,
                                    artworkCorner = 10.dp,
                                    isCurrent = track.id == currentTrackId,
                                    isPlaying = isPlaying,
                                    onClick = { onPlay(detail.tracks, index, "album") },
                                )
                            }
                        }
                    }
                }

                if (detail.relatedAlbums.isNotEmpty()) {
                    item(key = "album-related") {
                        Column(modifier = Modifier.padding(top = 30.dp)) {
                            EntitySectionTitle(title = stringResource(R.string.album_related))
                            Spacer(Modifier.height(14.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(detail.relatedAlbums, key = { it.id }) { album ->
                                    AlbumCard(
                                        album = album,
                                        onClick = { onAlbumClick(album.id) },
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
