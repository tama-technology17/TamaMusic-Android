package com.tamamusic.domain.model

import com.metrolist.innertubex.sabr.SabrBootstrap

/**
 * Result of resolving a track through InnerTubeX.
 *
 * Either a plain progressive URL (with the headers YouTube expects) or a SABR
 * bootstrap that is streamed through [com.tamamusic.player.SabrStreamDataSource].
 */
sealed interface ResolvedStream {
    val contentLengthBytes: Long?
    val durationMs: Long?
    val mimeType: String?

    data class Direct(
        val url: String,
        val headers: Map<String, String>,
        override val contentLengthBytes: Long?,
        override val durationMs: Long?,
        override val mimeType: String?,
    ) : ResolvedStream

    data class Sabr(
        val bootstrap: SabrBootstrap,
        override val contentLengthBytes: Long?,
        override val durationMs: Long?,
        override val mimeType: String?,
    ) : ResolvedStream {
        /**
         * SABR is addressed by playback time, while ExoPlayer re-opens a progressive
         * source with a byte position when the user seeks. Convert approximately.
         */
        fun timeMsForBytePosition(bytePosition: Long): Long {
            val totalBytes = contentLengthBytes ?: return 0L
            val totalMs = durationMs ?: return 0L
            if (bytePosition <= 0L || totalBytes <= 0L || totalMs <= 0L) return 0L
            return (bytePosition.toDouble() / totalBytes.toDouble() * totalMs.toDouble())
                .toLong()
                .coerceIn(0L, (totalMs - 1_000L).coerceAtLeast(0L))
        }
    }
}
