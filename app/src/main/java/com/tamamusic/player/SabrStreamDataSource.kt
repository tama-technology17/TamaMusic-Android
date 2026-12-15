package com.tamamusic.player

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.metrolist.innertubex.sabr.ExperimentalSabrApi
import com.metrolist.innertubex.sabr.SabrAudioStream
import com.metrolist.innertubex.sabr.SabrVideoStream
import com.tamamusic.domain.model.ResolvedStream
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * Bridges InnerTubeX's SABR byte flow into ExoPlayer's blocking [DataSource] API.
 * A background producer keeps a bounded buffer, and ExoPlayer re-opens the source
 * with a byte position when the user seeks (translated to a playback timestamp).
 *
 * The same bridge serves audio-only and video-only streams; [video] selects the
 * matching SABR stream for the bootstrap that was resolved for that track.
 */
@OptIn(ExperimentalSabrApi::class)
@UnstableApi
internal class SabrStreamDataSource(
    private val httpClient: HttpClient,
    private val stream: ResolvedStream.Sabr,
    private val uri: Uri,
    private val video: Boolean = false,
) : DataSource {

    private var channel: Channel<ByteArray>? = null
    private var producer: Job? = null
    private var producerScope: CoroutineScope? = null
    private var currentChunk: ByteArray? = null
    private var currentOffset = 0
    private var bytesRemaining = C.LENGTH_UNSET.toLong()
    @Volatile private var bytesRead = 0L
    private var startBytePosition = 0L
    private var startTimeMs = 0L
    private var opened = false

    override fun addTransferListener(transferListener: TransferListener) {
        // Transfer events are reported by the wrapping TrackDataSource.
    }

    override fun open(dataSpec: DataSpec): Long {
        startBytePosition = dataSpec.position
        startTimeMs = stream.timeMsForBytePosition(dataSpec.position)
        val totalLength = stream.contentLengthBytes ?: C.LENGTH_UNSET.toLong()
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else {
            totalLength
        }
        bytesRead = 0L
        currentChunk = null
        currentOffset = 0
        opened = true

        val chunkChannel = Channel<ByteArray>(capacity = BUFFER_CHUNKS)
        channel = chunkChannel
        val producerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        this.producerScope = producerScope

        producer = producerScope.launch {
            try {
                val byteFlow = if (video) {
                    SabrVideoStream(
                        httpClient = httpClient,
                        bootstrap = stream.bootstrap,
                        initialPlayerTimeMs = startTimeMs,
                        playbackPositionMs = { stream.timeMsForBytePosition(startBytePosition + bytesRead) },
                    ).bytes()
                } else {
                    SabrAudioStream(
                        httpClient = httpClient,
                        bootstrap = stream.bootstrap,
                        initialPlayerTimeMs = startTimeMs,
                        playbackPositionMs = { stream.timeMsForBytePosition(startBytePosition + bytesRead) },
                    ).bytes()
                }
                byteFlow.collect { chunk ->
                    if (chunk.isNotEmpty()) {
                        chunkChannel.send(chunk)
                    }
                }
                chunkChannel.close()
            } catch (cancelled: CancellationException) {
                chunkChannel.close(cancelled)
                throw cancelled
            } catch (error: Throwable) {
                // Class name only: SABR failure messages can embed request data.
                Log.w(VIDEO_LOG_TAG, "sabr producer failed video=$video error=${error::class.simpleName}")
                chunkChannel.close(IOException(error.message ?: "Aliran SABR gagal.", error))
            }
        }

        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!opened) throw IOException("Sumber SABR belum dibuka.")
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        var chunk = currentChunk
        while (chunk == null || currentOffset >= chunk.size) {
            val received = receiveChunk() ?: return C.RESULT_END_OF_INPUT
            chunk = received
            currentChunk = received
            currentOffset = 0
        }

        val available = chunk.size - currentOffset
        val limitedByLength = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            Int.MAX_VALUE
        } else {
            bytesRemaining.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }
        val toCopy = minOf(available, length, limitedByLength)
        System.arraycopy(chunk, currentOffset, buffer, offset, toCopy)
        currentOffset += toCopy
        bytesRead += toCopy.toLong()
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= toCopy.toLong()
        }
        return toCopy
    }

    override fun getUri(): Uri = uri

    override fun close() {
        opened = false
        producer?.cancel()
        producer = null
        producerScope?.cancel()
        producerScope = null
        channel?.close()
        channel = null
        currentChunk = null
        currentOffset = 0
        bytesRemaining = 0L
        bytesRead = 0L
    }

    /**
     * Blocks the player thread until a chunk arrives. Returns null at end of stream.
     */
    private fun receiveChunk(): ByteArray? {
        val source: ReceiveChannel<ByteArray> = channel ?: return null
        val result = runBlocking {
            withTimeoutOrNull(READ_TIMEOUT_MS) { source.receiveCatching() }
        } ?: throw IOException("Waktu tunggu audio SABR habis.")

        val chunk = result.getOrNull()
        if (chunk != null) return chunk

        val error = result.exceptionOrNull()
        if (error != null) {
            throw IOException(error.message ?: "Aliran SABR gagal.", error)
        }
        return null
    }

    private companion object {
        const val BUFFER_CHUNKS = 24
        const val READ_TIMEOUT_MS = 30_000L
        const val VIDEO_LOG_TAG = "TamaVideo"
    }
}
