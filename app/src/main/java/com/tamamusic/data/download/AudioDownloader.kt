package com.tamamusic.data.download

import com.metrolist.innertubex.sabr.ExperimentalSabrApi
import com.metrolist.innertubex.sabr.SabrAudioStream
import com.tamamusic.domain.model.ResolvedStream
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.abs

/** The server stopped before the complete audio track was written. */
class IncompleteDownloadException(message: String) : IOException(message)

/**
 * Rejects any chunk sequence that could produce a file which is not exactly
 * the stream the player would have received: a gap, an overlap, a chunk whose
 * payload does not match its announced range, or a track that ends early.
 *
 * Byte ranges alone are not enough: SABR may also stop at a chunk boundary.
 * The duration check catches that, and the expected length check catches a
 * short direct download.
 */
internal class ChunkRangeValidator(
    private val expectedBytes: Long?,
    private val expectedDurationMs: Long?,
) {
    var writtenBytes: Long = 0L
        private set

    private var endMs: Long = 0L

    fun accept(
        startRange: Long,
        endRangeExclusive: Long,
        dataSize: Int,
        startMs: Long?,
        durationMs: Long?,
    ) {
        if (startRange != writtenBytes) {
            throw IncompleteDownloadException("Rentang byte unduhan tidak bersambung.")
        }
        if (endRangeExclusive <= startRange || endRangeExclusive - startRange != dataSize.toLong()) {
            throw IncompleteDownloadException("Ukuran potongan unduhan tidak cocok dengan rentangnya.")
        }
        if (expectedBytes != null && endRangeExclusive > expectedBytes) {
            throw IncompleteDownloadException("Unduhan melebihi panjang audio yang diumumkan.")
        }
        writtenBytes = endRangeExclusive
        if (startMs != null && durationMs != null && startMs >= 0L && durationMs >= 0L &&
            startMs <= Long.MAX_VALUE - durationMs
        ) {
            endMs = maxOf(endMs, startMs + durationMs)
        }
    }

    fun finish() {
        if (writtenBytes < MIN_VALID_BYTES) {
            throw IncompleteDownloadException("Unduhan terlalu kecil untuk diputar.")
        }
        if (expectedBytes != null && writtenBytes != expectedBytes) {
            throw IncompleteDownloadException("Unduhan berhenti sebelum lagu selesai.")
        }
        if (expectedDurationMs != null && expectedDurationMs > 0L) {
            val tolerance = maxOf(2_000L, expectedDurationMs / 100L)
            if (endMs <= 0L || abs(endMs - expectedDurationMs) > tolerance) {
                throw IncompleteDownloadException("Durasi unduhan tidak cocok dengan lagu.")
            }
        }
    }

    private companion object {
        const val MIN_VALID_BYTES = 1_024L
    }
}

/**
 * Writes one resolved audio stream to [destination] byte for byte.
 *
 * SABR is collected through [SabrAudioStream] with
 * `playbackPositionMs = null`, i.e. the whole track from byte zero, exactly
 * like playback but without a player. Direct streams are streamed over HTTP.
 * Nothing is written to the index or renamed until [ChunkRangeValidator]
 * accepts the result, so a failed download never leaves a playable fragment.
 */
class AudioDownloader(private val httpClient: HttpClient) {

    suspend fun download(
        stream: ResolvedStream,
        destination: File,
        onProgress: (Long, Long?) -> Unit = { _, _ -> },
    ): Long {
        val parent = destination.parentFile
        if (parent != null) {
            if (!parent.exists() && !parent.mkdirs()) {
                throw IOException("Tidak bisa membuat folder unduhan.")
            }
            if (parent.usableSpace < MIN_FREE_BYTES) {
                throw IOException("Ruang penyimpanan tidak cukup untuk mengunduh lagu ini.")
            }
        }
        var completed = false
        try {
            val written = when (stream) {
                is ResolvedStream.Direct -> downloadDirect(stream, destination, onProgress)
                is ResolvedStream.Sabr -> downloadSabr(stream, destination, onProgress)
            }
            completed = true
            return written
        } finally {
            // Any failure leaves zero pieces behind; the caller only ever sees
            // a complete file that passed validation.
            if (!completed) destination.delete()
        }
    }

    private suspend fun downloadDirect(
        stream: ResolvedStream.Direct,
        destination: File,
        onProgress: (Long, Long?) -> Unit,
    ): Long = httpClient.prepareGet(stream.url) {
        stream.headers.forEach { (name, value) -> header(name, value) }
        // The shared client's request timeout caps metadata calls, but it
        // would also abort a healthy full-track transfer once the body takes
        // longer than 30 s. Media transfers stay bounded by the per-packet
        // socket timeout instead.
        timeout {
            requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
        }
    }.execute { response ->
        if (!response.status.isSuccess()) {
            throw IncompleteDownloadException("Server menolak unduhan audio.")
        }
        // Trust the body's own Content-Length first: the resolver's length can
        // be stale, and a truncated body must never pass as complete.
        val headerLength = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        val expected = (headerLength ?: stream.contentLengthBytes)?.takeIf { it > 0L }
        var written = 0L
        var lastReported = 0L
        BufferedOutputStream(FileOutputStream(destination), BUFFER_BYTES).use { out ->
            val channel = response.bodyAsChannel()
            val buffer = ByteArray(CHUNK_BYTES)
            while (true) {
                val read = channel.readAvailable(buffer, 0, buffer.size)
                if (read < 0) break
                if (read == 0) continue
                out.write(buffer, 0, read)
                written += read
                if (written - lastReported >= PROGRESS_STEP_BYTES) {
                    lastReported = written
                    onProgress(written, expected)
                }
            }
        }
        validateDirectResult(written, expected)
        onProgress(written, expected)
        written
    }

    @OptIn(ExperimentalSabrApi::class)
    private suspend fun downloadSabr(
        stream: ResolvedStream.Sabr,
        destination: File,
        onProgress: (Long, Long?) -> Unit,
    ): Long {
        val expected = stream.contentLengthBytes ?: stream.bootstrap.contentLengthBytes
        val expectedDuration = stream.durationMs?.takeIf { it > 0L }
        // Without a length or a duration there is no way to tell a complete
        // track from a stream that stopped early: refuse instead of guessing.
        if (expected == null && expectedDuration == null) {
            throw IncompleteDownloadException("Tidak bisa memastikan unduhan lengkap.")
        }
        val validator = ChunkRangeValidator(
            expectedBytes = expected,
            expectedDurationMs = expectedDuration,
        )
        var lastReported = 0L
        BufferedOutputStream(FileOutputStream(destination), BUFFER_BYTES).use { out ->
            SabrAudioStream(
                httpClient = httpClient,
                bootstrap = stream.bootstrap,
                maxRequestsWithoutProgress = 2,
                playbackPositionMs = null,
                initialPlayerTimeMs = 0L,
            ).chunks().collect { chunk ->
                validator.accept(
                    startRange = chunk.startRange,
                    endRangeExclusive = chunk.endRangeExclusive,
                    dataSize = chunk.data.size,
                    startMs = chunk.startMs,
                    durationMs = chunk.durationMs,
                )
                out.write(chunk.data)
                if (validator.writtenBytes - lastReported >= PROGRESS_STEP_BYTES) {
                    lastReported = validator.writtenBytes
                    onProgress(validator.writtenBytes, expected)
                }
            }
        }
        validator.finish()
        onProgress(validator.writtenBytes, expected)
        return validator.writtenBytes
    }

    private companion object {
        const val CHUNK_BYTES = 64 * 1024
        const val BUFFER_BYTES = 128 * 1024
        const val PROGRESS_STEP_BYTES = 256L * 1024L
        const val MIN_FREE_BYTES = 16L * 1024L * 1024L
    }
}

/**
 * A direct download is only accepted when its size can be checked: the body
 * length or the resolved length must be known, and the bytes written must
 * match it exactly.
 */
internal fun validateDirectResult(written: Long, expected: Long?) {
    if (expected == null) {
        throw IncompleteDownloadException("Tidak bisa memastikan unduhan lengkap.")
    }
    if (written < MIN_VALID_DIRECT_BYTES) {
        throw IncompleteDownloadException("Unduhan terlalu kecil untuk diputar.")
    }
    if (written != expected) {
        throw IncompleteDownloadException("Unduhan berhenti sebelum lagu selesai.")
    }
}

private const val MIN_VALID_DIRECT_BYTES = 1_024L
