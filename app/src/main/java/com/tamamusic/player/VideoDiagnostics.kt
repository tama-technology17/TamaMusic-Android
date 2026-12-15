package com.tamamusic.player

/**
 * Process-wide one-line diagnostics for the video path, shown in the player
 * so problems can be reported from a screenshot when logcat is unavailable.
 *
 * Only safe facts are recorded: stream kind, whether a PoToken was present
 * (never the token), and error class names / Media3 error codes (never signed
 * URLs, headers, or exception messages, which can embed request data).
 */
object VideoDiagnostics {

    @Volatile
    private var streamKind: String? = null

    @Volatile
    private var poTokenPresent: Boolean? = null

    @Volatile
    private var playerErrorCode: Int? = null

    @Volatile
    private var loadErrorClass: String? = null

    @Volatile
    private var producerFailureClass: String? = null

    @Volatile
    private var counterpartState: String? = null

    @Volatile
    private var musicVideoFailureClass: String? = null

    fun recordOpen(kind: String, poTokenPresent: Boolean?) {
        streamKind = kind
        this.poTokenPresent = poTokenPresent
    }

    fun recordPlayerError(code: Int) {
        playerErrorCode = code
    }

    fun recordLoadError(className: String) {
        loadErrorClass = className
    }

    fun recordProducerFailure(className: String) {
        producerFailureClass = className
    }

    /** Counterpart lookup outcome for the current attempt (found/notfound/http:<code>/error:<class>/heuristic). */
    fun recordCounterpart(state: String) {
        counterpartState = state
    }

    fun recordMusicVideoFailure(className: String) {
        musicVideoFailureClass = className
    }

    /** Clears per-track facts so a new track never inherits the old summary. */
    fun reset() {
        streamKind = null
        poTokenPresent = null
        playerErrorCode = null
        loadErrorClass = null
        producerFailureClass = null
        counterpartState = null
        musicVideoFailureClass = null
    }

    fun summary(): String = buildVideoDiagnosticsSummary(
        kind = streamKind,
        poTokenPresent = poTokenPresent,
        counterpartState = counterpartState,
        playerErrorCode = playerErrorCode,
        loadErrorClass = loadErrorClass,
        producerFailureClass = producerFailureClass,
        musicVideoFailureClass = musicVideoFailureClass,
    )
}

internal fun buildVideoDiagnosticsSummary(
    kind: String?,
    poTokenPresent: Boolean?,
    counterpartState: String?,
    playerErrorCode: Int?,
    loadErrorClass: String?,
    producerFailureClass: String?,
    musicVideoFailureClass: String?,
): String {
    val token = when (poTokenPresent) {
        true -> "ada"
        false -> "tidak"
        null -> "-"
    }
    return "sumber=${kind ?: "-"} token=$token mv=${counterpartState ?: "-"} " +
        "playerErr=${playerErrorCode?.toString() ?: "-"} " +
        "loadErr=${loadErrorClass ?: "-"} prodErr=${producerFailureClass ?: "-"} " +
        "mvFail=${musicVideoFailureClass ?: "-"}"
}
