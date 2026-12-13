package com.tamamusic.domain.model

import kotlinx.coroutines.CancellationException

sealed interface AppResult<out T> {
    data class Success<T>(val value: T) : AppResult<T>
    data class Failure(val message: String, val cause: Throwable? = null) : AppResult<Nothing>
}

suspend inline fun <T> runCatchingApp(crossinline block: suspend () -> T): AppResult<T> =
    try {
        AppResult.Success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        AppResult.Failure(error.toUserMessage(), error)
    }

fun Throwable.findFirstMessage(): String? {
    var current: Throwable? = this
    var guard = 0
    while (current != null && guard < 8) {
        current.message?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        current = current.cause
        guard++
    }
    return null
}
