package com.tamamusic.ui.components

import android.content.Context
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.tamamusic.domain.model.Track
import com.tamamusic.util.ArtworkUrl

/**
 * Warms Coil's memory/disk caches ahead of need (next track artwork, player
 * hero) so navigation and playback transitions never wait on image downloads.
 * Requests use the same bucketed sizes as the UI, so they land in exactly the
 * cache entries the screens will read.
 */
class ArtworkPrefetcher(context: Context) {

    private val appContext = context.applicationContext

    fun prefetch(url: String?, sizePx: Int) {
        val sizedUrl = ArtworkUrl.sized(url, sizePx) ?: return
        val bucket = ArtworkUrl.bucketFor(sizePx)
        runCatching {
            appContext.imageLoader.enqueue(
                ImageRequest.Builder(appContext)
                    .data(sizedUrl)
                    .size(bucket)
                    .crossfade(false)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .networkCachePolicy(CachePolicy.ENABLED)
                    .build(),
            )
        }
    }

    /** Card (512px) and hero (1024px) variants used by player/queue surfaces. */
    fun prefetchTrack(track: Track) {
        prefetch(track.artworkUrl, 512)
        prefetch(track.artworkUrl, 1024)
    }
}
