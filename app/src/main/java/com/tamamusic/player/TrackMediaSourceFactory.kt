package com.tamamusic.player

import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

internal const val VIDEO_SCHEME = "tamamusic-video"
internal const val VIDEO_QUERY_PARAM = "video"
internal const val VIDEO_QUERY_VALUE = "1"

/**
 * Builds the audio source as before. In video mode the same ExoPlayer also gets
 * a video-only source for the *same* track id, merged on one timeline so audio
 * and video stay in sync.
 */
@UnstableApi
class TrackMediaSourceFactory(
    private val audioFactory: MediaSource.Factory,
    private val videoFactory: MediaSource.Factory,
) : MediaSource.Factory {

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory = apply {
        audioFactory.setDrmSessionManagerProvider(provider)
        videoFactory.setDrmSessionManagerProvider(provider)
    }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory = apply {
        audioFactory.setLoadErrorHandlingPolicy(policy)
        videoFactory.setLoadErrorHandlingPolicy(policy)
    }

    override fun getSupportedTypes(): IntArray = audioFactory.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val audio = audioFactory.createMediaSource(mediaItem)
        if (!mediaItem.requestsVideo()) return audio

        val videoItem = mediaItem.buildUpon()
            .setUri("$VIDEO_SCHEME://stream/${mediaItem.mediaId}")
            .build()
        return MergingMediaSource(true, true, audio, videoFactory.createMediaSource(videoItem))
    }
}

/** Only items built by [trackStreamUri] with video mode on carry this flag. */
internal fun MediaItem.requestsVideo(): Boolean =
    localConfiguration?.uri?.getQueryParameter(VIDEO_QUERY_PARAM) == VIDEO_QUERY_VALUE
