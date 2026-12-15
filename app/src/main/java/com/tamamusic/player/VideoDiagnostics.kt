package com.tamamusic.player

/**
 * Process-wide one-line diagnostics for the video path, shown only inside
 * the About sheet (never on the player face) so problems can be reported
 * from a screenshot when logcat is unavailable.
 *
 * Only safe facts are recorded: stream kind, whether a PoToken was present
 * (never the token), counterpart lookup outcome, captured type strings,
 * segment-map kind, duration delta, and error class names / Media3 error
 * codes (never signed URLs, headers, or exception messages).
 */
object VideoDiagnostics {

    @Volatile
    private var videoId: String? = null

    @Volatile
    private var streamKind: String? = null

    @Volatile
    private var poTokenPresent: Boolean? = null

    @Volatile
    private var counterpartState: String? = null

    @Volatile
    private var targetType: String? = null

    @Volatile
    private var mapKind: String? = null

    @Volatile
    private var durationDiffMs: Long? = null

    @Volatile
    private var playerErrorCode: Int? = null

    @Volatile
    private var loadErrorClass: String? = null

    @Volatile
    private var producerFailureClass: String? = null

    @Volatile
    private var musicVideoFailureClass: String? = null

    @Volatile
    private var wrapperCount: Int? = null

    @Volatile
    private var heuristicInfo: String? = null

    fun recordOpen(videoId: String, kind: String, poTokenPresent: Boolean?) {
        this.videoId = videoId
        streamKind = kind
        this.poTokenPresent = poTokenPresent
    }

    fun recordCounterpart(state: String) {
        counterpartState = state
    }

    fun recordCounterpartDetail(type: String?, mapKind: String, durationDiffMs: Long?) {
        targetType = type
        this.mapKind = mapKind
        this.durationDiffMs = durationDiffMs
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

    fun recordMusicVideoFailure(className: String) {
        musicVideoFailureClass = className
    }

    fun recordWrappers(count: Int) {
        wrapperCount = count
    }

    fun recordHeuristic(info: String) {
        heuristicInfo = info
    }

    /** Clears per-track facts so a new track never inherits the old summary. */
    fun reset() {
        videoId = null
        streamKind = null
        poTokenPresent = null
        counterpartState = null
        targetType = null
        mapKind = null
        durationDiffMs = null
        playerErrorCode = null
        loadErrorClass = null
        producerFailureClass = null
        musicVideoFailureClass = null
        wrapperCount = null
        heuristicInfo = null
    }

    /** Summary only when the recorded facts belong to [trackId]. */
    fun summaryFor(trackId: String): String =
        if (videoId != null && videoId != trackId) "" else summary()

    fun summary(): String {
        if (streamKind == null && counterpartState == null && loadErrorClass == null &&
            producerFailureClass == null && playerErrorCode == null && musicVideoFailureClass == null &&
            wrapperCount == null && heuristicInfo == null
        ) {
            return ""
        }
        return buildVideoDiagnosticsSummary(
            kind = streamKind,
            poTokenPresent = poTokenPresent,
            counterpartState = counterpartState,
            targetType = targetType,
            mapKind = mapKind,
            durationDiffMs = durationDiffMs,
            playerErrorCode = playerErrorCode,
            loadErrorClass = loadErrorClass,
            producerFailureClass = producerFailureClass,
            musicVideoFailureClass = musicVideoFailureClass,
            wrapperCount = wrapperCount,
            heuristicInfo = heuristicInfo,
        )
    }
}

internal fun buildVideoDiagnosticsSummary(
    kind: String?,
    poTokenPresent: Boolean?,
    counterpartState: String?,
    targetType: String?,
    mapKind: String?,
    durationDiffMs: Long?,
    playerErrorCode: Int?,
    loadErrorClass: String?,
    producerFailureClass: String?,
    musicVideoFailureClass: String?,
    wrapperCount: Int? = null,
    heuristicInfo: String? = null,
): String {
    val token = when (poTokenPresent) {
        true -> "ada"
        false -> "tidak"
        null -> "-"
    }
    val diff = durationDiffMs?.let { "${it / 1000}s" } ?: "-"
    return "sumber=${kind ?: "-"} token=$token mv=${counterpartState ?: "-"} " +
        "type=${targetType ?: "-"} map=${mapKind ?: "-"} durDiff=$diff " +
        "playerErr=${playerErrorCode?.toString() ?: "-"} " +
        "loadErr=${loadErrorClass ?: "-"} prodErr=${producerFailureClass ?: "-"} " +
        "mvFail=${musicVideoFailureClass ?: "-"} wr=${wrapperCount?.toString() ?: "-"} " +
        "heur=${heuristicInfo ?: "-"}"
}
