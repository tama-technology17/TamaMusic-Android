package com.tamamusic.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tamamusic.ui.theme.Hairline

/**
 * Collage cover for playlists and collections. One image fills the frame;
 * two to four images split it into an editorial mosaic. This makes user
 * playlists recognisable without adding a generated cover image.
 */
@Composable
fun ArtworkMosaic(
    urls: List<String?>,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
    placeholderIconSize: Dp = 24.dp,
) {
    val images = urls.filterNotNull().distinct().take(4)
    Box(
        modifier = modifier
            .clip(shape)
            .border(1.dp, Hairline, shape),
    ) {
        when (images.size) {
            0 -> TrackArtwork(
                url = null,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 0.dp,
                placeholderIconSize = placeholderIconSize,
            )

            1 -> TrackArtwork(
                url = images[0],
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 0.dp,
                placeholderIconSize = placeholderIconSize,
            )

            2 -> Row(Modifier.fillMaxSize()) {
                images.forEach { url ->
                    TrackArtwork(
                        url = url,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        cornerRadius = 0.dp,
                        placeholderIconSize = placeholderIconSize,
                    )
                }
            }

            3 -> Row(Modifier.fillMaxSize()) {
                TrackArtwork(
                    url = images[0],
                    modifier = Modifier
                        .weight(1.15f)
                        .fillMaxHeight(),
                    cornerRadius = 0.dp,
                    placeholderIconSize = placeholderIconSize,
                )
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    images.drop(1).forEach { url ->
                        TrackArtwork(
                            url = url,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            cornerRadius = 0.dp,
                            placeholderIconSize = placeholderIconSize,
                        )
                    }
                }
            }

            else -> Column(Modifier.fillMaxSize()) {
                images.chunked(2).forEach { row ->
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        row.forEach { url ->
                            TrackArtwork(
                                url = url,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                cornerRadius = 0.dp,
                                placeholderIconSize = placeholderIconSize,
                            )
                        }
                    }
                }
            }
        }
    }
}
