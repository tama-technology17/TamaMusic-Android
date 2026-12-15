package com.tamamusic.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tamamusic.R
import com.tamamusic.di.AppContainer
import com.tamamusic.domain.model.AppResult
import com.tamamusic.domain.model.Track
import com.tamamusic.domain.model.versionLabel
import com.tamamusic.player.VideoDiagnostics
import com.tamamusic.ui.components.GlassPanel
import com.tamamusic.ui.components.SectionEyebrow
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.components.clickableWithoutRipple
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.GoldBright
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.TamaRadius
import com.tamamusic.util.formatDuration

private data class AboutDetails(
    val albumYear: Int? = null,
    val albumType: String? = null,
    val albumDescription: String? = null,
    val artistDescription: String? = null,
    val artistFollowers: String? = null,
)

/** "Tentang lagu": instant facts from the track snapshot plus album/artist
 *  detail fetched in the background (repository caches make this cheap). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutTrackSheet(
    container: AppContainer,
    track: Track,
    onDismiss: () -> Unit,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
) {
    var details by remember(track.id) { mutableStateOf(AboutDetails()) }
    var loading by remember(track.id) { mutableStateOf(true) }

    LaunchedEffect(track.id, track.albumId, track.artistId) {
        val repo = container.musicRepository
        var year: Int? = null
        var type: String? = null
        var albumDesc: String? = null
        track.albumId?.takeIf { it.isNotBlank() }?.let { albumId ->
            val result = repo.albumDetail(albumId)
            if (result is AppResult.Success) {
                year = result.value.album.year
                type = result.value.type
                albumDesc = result.value.description?.takeIf { it.isNotBlank() }
            }
        }
        var artistDesc: String? = null
        var followers: String? = null
        track.artistId?.takeIf { it.isNotBlank() }?.let { artistId ->
            val result = repo.artistDetail(artistId)
            if (result is AppResult.Success) {
                artistDesc = result.value.description?.takeIf { it.isNotBlank() }
                followers = result.value.subscriberCountText?.takeIf { it.isNotBlank() }
            }
        }
        details = AboutDetails(year, type, albumDesc, artistDesc, followers)
        loading = false
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = InkElevated,
        contentColor = Cream,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(Cream.copy(alpha = 0.25f)),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SectionEyebrow(text = stringResource(R.string.about_title))

            Row(verticalAlignment = Alignment.CenterVertically) {
                TrackArtwork(
                    url = track.artworkUrl,
                    modifier = Modifier.size(72.dp),
                    cornerRadius = TamaRadius.md,
                    placeholderIconSize = 30.dp,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Cream,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = Gold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    track.album?.takeIf { it.isNotBlank() }?.let { album ->
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = album,
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            GlassPanel(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(TamaRadius.lg),
                borderColor = Hairline,
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    track.artistId?.takeIf { it.isNotBlank() }?.let { artistId ->
                        AboutRow(
                            label = stringResource(R.string.about_artist),
                            value = track.artist,
                            onClick = { onArtistClick(artistId) },
                        )
                        AboutDivider()
                    }
                    track.albumId?.takeIf { it.isNotBlank() }?.let { albumId ->
                        AboutRow(
                            label = stringResource(R.string.about_album),
                            value = track.album.orEmpty(),
                            onClick = { onAlbumClick(albumId) },
                        )
                        AboutDivider()
                    }
                    formatDuration(track.durationSeconds).takeIf { it.isNotEmpty() }?.let { duration ->
                        AboutRow(label = stringResource(R.string.about_duration), value = duration)
                        AboutDivider()
                    }
                    track.versionLabel()?.let { label ->
                        AboutRow(label = stringResource(R.string.about_version), value = label)
                        AboutDivider()
                    }
                    if (track.explicit) {
                        AboutRow(label = stringResource(R.string.about_explicit), value = "E")
                        AboutDivider()
                    }
                    if (loading) {
                        AboutRow(
                            label = stringResource(R.string.about_loading),
                            value = "…",
                        )
                    } else {
                        details.albumYear?.let { year ->
                            AboutRow(label = stringResource(R.string.about_released), value = year.toString())
                            AboutDivider()
                        }
                        details.albumType?.takeIf { it.isNotBlank() }?.let { type ->
                            AboutRow(label = stringResource(R.string.about_album_type), value = type)
                            AboutDivider()
                        }
                        details.artistFollowers?.let { followers ->
                            AboutRow(label = stringResource(R.string.about_followers), value = followers)
                            AboutDivider()
                        }
                    }
                }
            }

            if (!loading) {
                details.albumDescription?.let { text ->
                    AboutDescription(
                        heading = stringResource(R.string.about_album),
                        body = text,
                    )
                }
                details.artistDescription?.let { text ->
                    AboutDescription(
                        heading = stringResource(R.string.about_artist),
                        body = text,
                    )
                }
            }
            // Video diagnostics live here (not on the player face) so a
            // screenshot can prove which counterpart path was taken.
            val videoDiag = VideoDiagnostics.summaryFor(track.id)
            if (videoDiag.isNotBlank()) {
                Text(
                    text = "Debug video: $videoDiag",
                    style = MaterialTheme.typography.labelSmall,
                    color = Muted.copy(alpha = 0.65f),
                )
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun AboutRow(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickableWithoutRipple(onClick) else Modifier,
            )
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Muted,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = Cream,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.4f, fill = false),
        )
        if (onClick != null) {
            Spacer(Modifier.width(6.dp))
            Icon(
                painter = painterResource(R.drawable.ic_arrow_forward),
                contentDescription = null,
                tint = GoldBright,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun AboutDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Hairline.copy(alpha = 0.5f)),
    )
}

@Composable
private fun AboutDescription(
    heading: String,
    body: String,
) {
    Column {
        SectionEyebrow(text = heading)
        Spacer(Modifier.height(6.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = Cream.copy(alpha = 0.88f),
        )
    }
}
