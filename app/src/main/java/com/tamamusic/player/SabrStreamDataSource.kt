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
 * Bridges InnerTubeX's SABR chunk flow into ExoPlayer's blocking [DataSource] API.
 * A background producer keeps a bounded buffer, and ExoPlayer re-opens the source
 * with a byte position when the user seeks (translated to a playback timestamp).
 *
 * The same bridge serves audio-only and video-only streams; [video] selects the
 * matching SABR stream for the bootstrap that was resolved for that track.
 *
 * Chunk handling follows Metrolist's file semantics: an initialization chunk
 * belongs at file offset 0 only. On a seek re-open (same period, extractor
 * already parsed the init segment during its probe) the init chunk is skipped
 * and the producer starts a little before the mapped target time, so the
 * bytes served are the media segments ExoPlayer expects at that offset.
 *
 * The SABR `playbackPositionMs` supplier is the player's real position from
 * [playbackPosition] (polled by the service, as Metrolist does from its
 * progress loop). InnerTubeX waits for that position to advance before
 * fetching more segments and throttles readahead relative to it, so any
 * estimated position (byte proportion, downloaded edge) stalls fetching or
 * makes the server skip segments. The service always provides the holder;
 * without one the supplier stays pinned at the producer start time.
 */
@OptIn(ExperimentalSabrApi::class)
@UnstableApi
internal class SabrStreamDataSource(
    private val httpClient: HttpClient,
    private val stream: ResolvedStream.Sabr,
    private val uri: Uri,
    private val video: Boolean = false,
    private val skipInitialization: Boolean = false,
    private val playbackPosition: SabrPlaybackPosition? = null,
    private val onProducerFailure: (() -> Unit)? = null,
) : DataSource {

    private var channel: Channel<ByteArray>? = null
    private var producer: Job? = null
    private val failureNotified = java.util.concurrent.atomic.AtomicBoolean(false)
    private var producerScope: CoroutineScope? = null
    private var currentChunk: ByteArray? = null
    private var currentOffset = 0
    private var bytesRemaining = C.LENGTH_UNSET.toLong()
    private var loggedFirstChunk = false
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
        currentChunk = null
        currentOffset = 0
        opened = true

        val chunkChannel = Channel<ByteArray>(capacity = BUFFER_CHUNKS)
        channel = chunkChannel
        val producerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        this.producerScope = producerScope

        producer = producerScope.launch {
            try {
                // A re-open at offset 0 always serves the init chunk (fresh
                // extractor state); a seek re-open skips it and prerolls.
                val effectiveSkipInit = skipInitialization && startBytePosition > 0L
                // startTimeMs is already in the MV stream's own timeline
                // (derived from its byte position), so the song->MV position
                // map must NOT be applied to it again. The map only converts
                // the live player position (song timeline) for the supplier.
                val producerStartMs = producerStartTimeMs(startTimeMs, effectiveSkipInit)
                loggedFirstChunk = false
                Log.d(
                    VIDEO_LOG_TAG,
                    "sabr producer start video=$video bytePos=$startBytePosition " +
                        "startMs=$startTimeMs producerStartMs=$producerStartMs skipInit=$effectiveSkipInit",
                )
                val positionMap = stream.positionMap
                val positionSupplier: () -> Long = playbackPosition?.let { holder ->
                    if (positionMap != null) {
                        ({ positionMap.mapPosition(holder.positionMs) })
                    } else {
                        holder.supplier()
                    }
                } ?: { producerStartMs }
                val chunkFlow = if (video) {
                    SabrVideoStream(
                        httpClient = httpClient,
                        bootstrap = stream.bootstrap,
                        initialPlayerTimeMs = producerStartMs,
                        playbackPositionMs = positionSupplier,
                    ).chunks()
                } else {
                    SabrAudioStream(
                        httpClient = httpClient,
                        bootstrap = stream.bootstrap,
                        initialPlayerTimeMs = producerStartMs,
                        playbackPositionMs = positionSupplier,
                    ).chunks()
                }
                chunkFlow.collect { chunk ->
                    if (chunk.isInitialization && effectiveSkipInit) {
                        if (!loggedFirstChunk) {
                            loggedFirstChunk = true
                            Log.d(VIDEO_LOG_TAG, "sabr init chunk skipped video=$video")
                        }
                    } else {
                        if (!loggedFirstChunk) {
                            loggedFirstChunk = true
                            Log.d(
                                VIDEO_LOG_TAG,
                                "sabr first chunk video=$video init=${chunk.isInitialization} " +
                                    "startRange=${chunk.startRange} startMs=${chunk.startMs}",
                            )
                        }
                        if (chunk.data.isNotEmpty()) {
                            chunkChannel.send(chunk.data)
                        }
                    }
                }
                chunkChannel.close()
            } catch (cancelled: CancellationException) {
                chunkChannel.close(cancelled)
                throw cancelled
            } catch (error: Throwable) {
                // Class name only, and no preserved cause: SABR failure
                // messages can embed request data (signed endpoint URLs).
                Log.w(VIDEO_LOG_TAG, "sabr producer failed video=$video error=${error::class.simpleName}")
                VideoDiagnostics.recordProducerFailure(error::class.simpleName ?: "Throwable")
                // Evict the cached bootstrap once: it may be rejected
                // server-side well before its URL expiry, and every retry
                // would otherwise rebuild from the same dead bootstrap.
                if (failureNotified.compareAndSet(false, true)) {
                    runCatching { onProducerFailure?.invoke() }
                }
                chunkChannel.close(IOException("Aliran SABR gagal."))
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
            // No preserved cause: producer failure messages can embed
            // request data, and ExoPlayer logs the full throwable chain.
            throw IOException("Aliran SABR gagal.")
        }
        return null
    }

    private companion object {
        const val BUFFER_CHUNKS = 24
        const val READ_TIMEOUT_MS = 30_000L
        const val VIDEO_LOG_TAG = "TamaVideo"
    }
}

/** How far before a seek-reopen target the SABR producer starts fetching. */
internal const val SABR_SEEK_PREROLL_MS = 10_000L

/**
 * Producer start time for one DataSource open. Fresh opens start exactly at
 * the mapped time; seek re-opens start a little earlier so the first served
 * segment begins before the target (samples before it are discarded by
 * timestamp) even when the byte→time estimate is off.
 */
internal fun producerStartTimeMs(mappedTimeMs: Long, skipInitialization: Boolean): Long =
    if (skipInitialization) {
        (mappedTimeMs - SABR_SEEK_PREROLL_MS).coerceAtLeast(0L)
    } else {
        mappedTimeMs.coerceAtLeast(0L)
    }
