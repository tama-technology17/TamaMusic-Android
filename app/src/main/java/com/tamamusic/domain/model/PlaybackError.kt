package com.tamamusic.domain.model

import com.metrolist.innertubex.extraction.StreamResolveException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Thrown when a stream cannot be resolved into something ExoPlayer can read. */
class StreamPlaybackException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * An [IOException] that already carries a user-facing message. Media3 wraps load
 * failures as-is, so [toUserMessage] can return the text unchanged.
 */
class PlaybackIOException(message: String, cause: Throwable? = null) : IOException(message, cause)

fun Throwable.toUserMessage(): String {
    var current: Throwable? = this
    var guard = 0
    while (current != null && guard < 8) {
        when (current) {
            is PlaybackIOException -> current.message?.let { return it }

            is StreamPlaybackException -> current.message?.let { return it }

            is StreamResolveException -> {
                val raw = current.message.orEmpty()
                val needsVerification =
                    raw.contains("login", ignoreCase = true) ||
                        raw.contains("bot", ignoreCase = true) ||
                        raw.contains("sign in", ignoreCase = true)
                return when {
                    needsVerification -> ErrorText.VERIFICATION
                    current.reason == StreamResolveException.Reason.NETWORK -> ErrorText.NETWORK
                    else -> ErrorText.UNAVAILABLE
                }
            }

            is UnknownHostException, is ConnectException, is SocketTimeoutException -> return ErrorText.NETWORK
            is IOException -> {
                val raw = current.message.orEmpty()
                if (
                    raw.contains("login", ignoreCase = true) ||
                    raw.contains("bot", ignoreCase = true)
                ) {
                    return ErrorText.VERIFICATION
                }
                if (
                    raw.contains("timeout", ignoreCase = true) ||
                    raw.contains("unable to resolve host", ignoreCase = true) ||
                    raw.contains("failed to connect", ignoreCase = true) ||
                    raw.contains("network", ignoreCase = true)
                ) {
                    return ErrorText.NETWORK
                }
            }
        }
        current = current.cause
        guard++
    }
    return ErrorText.GENERIC
}

object ErrorText {
    const val NETWORK = "Tidak dapat terhubung ke internet. Periksa koneksimu."
    const val UNAVAILABLE = "Lagu ini tidak tersedia untuk diputar saat ini."
    const val VERIFICATION = "YouTube meminta verifikasi untuk lagu ini. Coba lagu lain."
    const val GENERIC = "Terjadi kesalahan. Coba lagi."
    const val VIDEO_UNAVAILABLE = "Video tidak tersedia untuk lagu ini."
}
