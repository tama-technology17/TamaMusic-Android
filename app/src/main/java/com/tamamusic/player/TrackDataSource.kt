package com.tamamusic.player

import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.FileDataSource
import com.tamamusic.data.download.OfflineStore
import com.tamamusic.data.download.localAudioFile
import com.tamamusic.data.remote.StreamProvider
import com.tamamusic.domain.model.ErrorText
import com.tamamusic.domain.model.PlaybackIOException
import com.tamamusic.domain.model.ResolvedStream
import com.tamamusic.domain.model.StreamPlaybackException
import com.tamamusic.domain.model.toUserMessage
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException

@UnstableApi
class TrackDataSourceFactory(
    private val streamProvider: StreamProvider,
    private val httpClient: HttpClient,
    private val audioCacheHolder: AudioCacheHolder? = null,
    private val playbackPosition: SabrPlaybackPosition? = null,
    private val offlineStore: OfflineStore? = null,
) : DataSource.Factory {
    override fun createDataSource(): DataSource =
        TrackDataSource(streamProvider, httpClient, audioCacheHolder, playbackPosition, offlineStore)
}

/**
 * Resolves `tamamusic://stream/<videoId>` (audio) or
 * `tamamusic-video://stream/<videoId>` (video-only) right before playback, so
 * signed URLs never need to be stored in the media queue and can always be
 * refreshed.
 */
@UnstableApi
internal class TrackDataSource(
    private val streamProvider: StreamProvider,
    private val httpClient: HttpClient,
    private val audioCacheHolder: AudioCacheHolder? = null,
    private val playbackPosition: SabrPlaybackPosition? = null,
    private val offlineStore: OfflineStore? = null,
) : BaseDataSource(/* isNetwork = */ true) {

    private var upstream: DataSource? = null
    private var openedUri: Uri? = null
    private var bytesRemaining = C.LENGTH_UNSET.toLong()

    // One TrackDataSource serves one period (one track): after the first SABR
    // open its extractor has parsed the initialization segment, so seek
    // re-opens on this same instance must not serve it again mid-stream.
    private var sabrInitializationServed = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val video = dataSpec.uri.scheme == VIDEO_SCHEME
        // Video mode marks its audio item with `?video=1`: that audio must come
        // from the same network resolution as the video (the MV may be a
        // different edit), so it never uses a downloaded audio-only file.
        val videoMode = video ||
            dataSpec.uri.getQueryParameter(VIDEO_QUERY_PARAM) == VIDEO_QUERY_VALUE
        val videoId = dataSpec.uri.lastPathSegment?.takeIf { it.isNotBlank() }
            ?: throw PlaybackIOException(ErrorText.GENERIC)

        // Downloaded audio is served before any network work, unless the
        // player is in video mode.
        localAudioFile(videoMode, offlineStore?.audioFileFor(videoId))?.let { file ->
            val source = FileDataSource()
            val offlineSpec = dataSpec.buildUpon().setUri(Uri.fromFile(file)).build()
            try {
                bytesRemaining = source.open(offlineSpec)
            } catch (error: Throwable) {
                source.close()
                throw PlaybackIOException(error.toUserMessage())
            }
            upstream = source
            openedUri = dataSpec.uri
            transferStarted(dataSpec)
            // Id and byte count only: never a path users could not act on.
            Log.d(DOWNLOAD_LOG_TAG, "open offline track=$videoId bytes=$bytesRemaining")
            return bytesRemaining
        }

        val resolved = try {
            runBlocking {
                withTimeout(RESOLVE_TIMEOUT_MS) {
                    streamProvider.resolve(videoId, wantVideo = video)
                }
            }
        } catch (cancelled: CancellationException) {
            // Wrapped without causes on purpose: PlaybackIOException reaches
            // ExoPlayer's own error logging with its full cause chain, and
            // lower-level messages can embed signed URLs. The user-facing
            // text is already derived above/below at this boundary.
            if (cancelled is TimeoutCancellationException) {
                throw PlaybackIOException("Waktu habis saat menyiapkan lagu.")
            }
            throw PlaybackIOException("Penyiapan lagu dibatalkan.")
        } catch (error: StreamPlaybackException) {
            throw PlaybackIOException(error.message ?: ErrorText.UNAVAILABLE)
        } catch (error: Throwable) {
            throw PlaybackIOException(error.toUserMessage())
        }

        // Summary only — never the signed URL or its headers.
        Log.d(
            VIDEO_LOG_TAG,
            "open video=$video kind=${if (resolved is ResolvedStream.Sabr) "sabr" else "direct"} " +
                "mime=${resolved.mimeType} length=${resolved.contentLengthBytes}",
        )

        if (video) {
            val isSabr = resolved is ResolvedStream.Sabr
            VideoDiagnostics.recordOpen(
                videoId = videoId,
                kind = when {
                    resolved.counterpartVideoId != null && isSabr -> "mv-sabr"
                    resolved.counterpartVideoId != null -> "mv-direct"
                    isSabr -> "sabr"
                    else -> "direct"
                },
                poTokenPresent = if (resolved is ResolvedStream.Sabr) {
                    resolved.bootstrap.poToken != null
                } else {
                    null
                },
            )
        }

        val source: DataSource = when (resolved) {
            is ResolvedStream.Direct -> {
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setDefaultRequestProperties(resolved.headers)
                    .setConnectTimeoutMs(20_000)
                    .setReadTimeoutMs(25_000)
                    .setAllowCrossProtocolRedirects(true)

                // Byte-cache progressive audio streams under the video id so
                // replays and seeks are served from disk. Video is never cached:
                // it is large and only useful while the player screen is open.
                val sourceFactory = if (video) {
                    httpFactory
                } else {
                    audioCacheHolder?.wrapDataSource(videoId, httpFactory) ?: httpFactory
                }
                val cachingSource = sourceFactory.createDataSource()

                val directSpec = dataSpec.buildUpon()
                    .setUri(resolved.url.toUri())
                    .apply {
                        val knownLength = resolved.contentLengthBytes
                        if (knownLength != null && knownLength > 0L &&
                            dataSpec.length == C.LENGTH_UNSET.toLong()
                        ) {
                            // Remaining bytes from this open's position, not
                            // the full file length (seek re-opens included).
                            val remaining = knownLength - dataSpec.position
                            if (remaining > 0L) setLength(remaining)
                        }
                    }
                    .build()

                try {
                    bytesRemaining = cachingSource.open(directSpec)
                } catch (error: Throwable) {
                    cachingSource.close()
                    streamProvider.invalidate(videoId, video)
                    throw PlaybackIOException(error.toUserMessage())
                }
                cachingSource
            }

            is ResolvedStream.Sabr -> {
                val sabrDataSource = SabrStreamDataSource(
                    httpClient = httpClient,
                    stream = resolved,
                    uri = dataSpec.uri,
                    video = video,
                    skipInitialization = sabrInitializationServed,
                    playbackPosition = playbackPosition,
                    onProducerFailure = { streamProvider.invalidate(videoId, video) },
                )
                try {
                    bytesRemaining = sabrDataSource.open(dataSpec)
                    sabrInitializationServed = true
                } catch (error: Throwable) {
                    sabrDataSource.close()
                    throw PlaybackIOException(error.toUserMessage())
                }
                sabrDataSource
            }
        }

        upstream = source
        openedUri = dataSpec.uri
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val source = upstream ?: throw IOException("Sumber audio belum dibuka.")
        val read = source.read(buffer, offset, length)
        if (read == C.RESULT_END_OF_INPUT) {
            bytesRemaining = 0L
            return C.RESULT_END_OF_INPUT
        }
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= read.toLong()
        }
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = openedUri

    override fun close() {
        upstream?.close()
        upstream = null
        if (openedUri != null) {
            openedUri = null
            bytesRemaining = 0L
            transferEnded()
        }
    }

    private companion object {
        const val RESOLVE_TIMEOUT_MS = 45_000L
        const val VIDEO_LOG_TAG = "TamaVideo"
        const val DOWNLOAD_LOG_TAG = "TamaDownload"
    }
}
