package com.tamamusic.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.tamamusic.R
import com.tamamusic.util.ArtworkUrl
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.InkRaised
import com.tamamusic.ui.theme.Muted

/** Decode bucket used when a call site does not request a specific size. */
private const val DEFAULT_ARTWORK_PX = 384

@Composable
fun TrackArtwork(
    url: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    placeholderIconSize: Dp = 28.dp,
    requestSizePx: Int? = null,
) {
    val context = LocalContext.current
    val model = remember(url, requestSizePx, context) {
        if (url == null) {
            null
        } else {
            // Always decode at a bucketed size: a 48dp row must never decode
            // the full-resolution original.
            val targetPx = ArtworkUrl.bucketFor(requestSizePx ?: DEFAULT_ARTWORK_PX)
            ImageRequest.Builder(context)
                .data(ArtworkUrl.upgraded(url, targetPx))
                .size(targetPx)
                .crossfade(true)
                .build()
        }
    }
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        InkRaised,
                        Color(0xFF24202B),
                    ),
                ),
            ),
    ) {
        if (url != null) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_music_note),
                contentDescription = null,
                tint = Muted,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxSize(0.38f),
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(1.dp, Hairline, shape),
        )
    }
}
