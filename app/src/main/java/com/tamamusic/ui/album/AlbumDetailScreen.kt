package com.tamamusic.ui.album

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        DetailTopBar(
            title = stringResource(R.string.home_album_eyebrow),
            onBack = onBack,
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(bottom = 24.dp),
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
                    item(key = "album-header") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            TrackArtwork(
                                url = detail.album.artworkUrl,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 224.dp)
                                    .aspectRatio(1f),
                                cornerRadius = 20.dp,
                                placeholderIconSize = 64.dp,
                            )
                            val eyebrow = listOfNotNull(
                                detail.type?.takeIf { it.isNotBlank() },
                                detail.album.year?.toString(),
                            ).joinToString(" · ")
                            if (eyebrow.isNotBlank()) {
                                Spacer(Modifier.height(20.dp))
                                Text(
                                    text = eyebrow,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Gold,
                                    maxLines = 1,
                                )
                            }
                            Spacer(Modifier.height(if (eyebrow.isBlank()) 20.dp else 8.dp))
                            Text(
                                text = detail.album.title,
                                style = MaterialTheme.typography.displayMedium,
                                color = Cream,
                                textAlign = TextAlign.Center,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(7.dp))
                            val artistId = detail.artistId
                            Text(
                                text = detail.album.artist,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Muted,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (artistId != null) {
                                            Modifier.clickable { onArtistClick(artistId) }
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(vertical = 4.dp),
                            )
                            Text(
                                text = pluralStringResource(
                                    R.plurals.search_results_count,
                                    detail.tracks.size,
                                    detail.tracks.size,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = Muted.copy(alpha = 0.8f),
                            )
                            if (detail.tracks.isNotEmpty()) {
                                Spacer(Modifier.height(18.dp))
                                Surface(
                                    onClick = { onPlay(detail.tracks, 0, "album") },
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
                                            text = stringResource(R.string.album_play_all),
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

                    if (detail.tracks.isNotEmpty()) {
                        item(key = "album-tracks") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 14.dp, start = 16.dp, end = 16.dp),
                            ) {
                                detail.tracks.forEachIndexed { index, track ->
                                    TrackRow(
                                        track = track,
                                        artworkSize = 56.dp,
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
                            Column(modifier = Modifier.padding(top = 32.dp)) {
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
