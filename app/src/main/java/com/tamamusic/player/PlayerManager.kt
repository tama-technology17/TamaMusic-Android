package com.tamamusic.player

import android.content.ComponentName
import android.content.Context
import android.util.Log
import android.view.TextureView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import android.os.Bundle
import com.tamamusic.data.local.ListeningHistoryStore
import com.tamamusic.data.local.ListeningStatsStore
import com.tamamusic.data.local.PreferencesStore
import com.tamamusic.data.local.TrackCacheStore
import com.tamamusic.data.local.TrackSnapshotCodec
import com.tamamusic.domain.model.ErrorText
import com.tamamusic.domain.model.ListeningEvent
import com.tamamusic.domain.model.SIGNAL_PLAY
import com.tamamusic.domain.model.StreamPlaybackException
import com.tamamusic.domain.model.Track
import com.tamamusic.domain.model.toUserMessage
import kotlinx.coroutines.CoroutineScope
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Minimal (from, to) moves that turn [currentIds] into [targetIds], by
 * simulating placement left to right. Empty when ids differ or already equal.
 */
internal fun permutationMoves(currentIds: List<String>, targetIds: List<String>): List<Pair<Int, Int>> {
    if (currentIds.size != targetIds.size || currentIds.toSet() != targetIds.toSet()) return emptyList()
    val working = currentIds.toMutableList()
    val moves = mutableListOf<Pair<Int, Int>>()
    targetIds.forEachIndexed { target, id ->
        val from = working.indexOf(id)
        if (from != target) {
            moves += from to target
            working.add(target, working.removeAt(from))
        }
    }
    return moves
}

data class PlayerUiState(
    val connected: Boolean = false,
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val errorMessage: String? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = 0,
    val bufferedPositionMs: Long = 0L,
    val playbackSpeed: Float = 1f,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val sleepTimerMinutes: Int = 0,
    val videoModeEnabled: Boolean = false,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val videoFirstFrameRendered: Boolean = false,
    val videoFallbackTrackId: String? = null,
    val videoNotice: String? = null,
    val videoDebugInfo: String = "",
)

/**
 * Single source of truth for the UI. Owns a MediaController connection to
 * [MusicService], which in turn owns the ExoPlayer instance.
 */
@UnstableApi
class PlayerManager(
    context: Context,
    private val historyStore: ListeningHistoryStore? = null,
    private val statsStore: ListeningStatsStore? = null,
    private val trackCacheStore: TrackCacheStore? = null,
    private val streamPrefetch: ((String) -> Unit)? = null,
    private val artworkPrefetch: ((Track) -> Unit)? = null,
    private val lyricsPrefetch: ((Track) -> Unit)? = null,
    private val lyricsPrefetchEnabled: () -> Boolean = { true },
    private val videoPrefetch: ((String) -> Unit)? = null,
    private val preferencesStore: PreferencesStore? = null,
) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var connecting = false
    private var tickerJob: Job? = null
    private var queue: List<Track> = emptyList()
    private var pendingPlay: PendingPlay? = null
    private var trackedTrack: Track? = null
    private var trackedMaxPositionMs: Long = 0L
    private var trackedListenedMs: Long = 0L
    private var trackedLastPositionMs: Long = 0L
    private var trackedDurationMs: Long = 0L
    private var trackedSourceTag: String? = null
    private var currentSourceTag: String? = null
    private var sleepJob: Job? = null
    private var queueSyncJob: Job? = null
    private var videoTextureView: TextureView? = null
    private var videoWatchdogJob: Job? = null
    private var lastVideoTrackId: String? = null

    private data class PendingPlay(val tracks: List<Track>, val index: Int, val sourceTag: String? = null)

    init {
        // Video mode is remembered across launches; load it before the first
        // play() so a resumed session starts in the same mode.
        scope.launch {
            val enabled = withContext(Dispatchers.IO) {
                runCatching { preferencesStore?.videoModeEnabled() }.getOrNull()
            } ?: false
            if (enabled) setVideoMode(true)
        }
    }

    private val controllerListener = object : MediaController.Listener {
        override fun onDisconnected(controller: MediaController) {
            if (this@PlayerManager.controller === controller) {
                finalizeTrackedSession(completed = false)
                this@PlayerManager.controller = null
                connecting = false
                _state.update {
                    it.copy(
                        connected = false,
                        currentTrack = null,
                        isPlaying = false,
                        isBuffering = false,
                    )
                }
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            refresh(player)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            Log.d(
                VIDEO_LOG_TAG,
                "video size ${videoSize.width}x${videoSize.height} enabled=${videoModeOn()} attached=${videoTextureView != null}",
            )
            if (!videoModeOn() || videoTextureView == null) return
            if (_state.value.videoNotice != null) return
            if (videoSize.width <= 0 || videoSize.height <= 0) return
            _state.update {
                if (it.videoWidth == videoSize.width && it.videoHeight == videoSize.height) it
                else it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height)
            }
        }

        override fun onRenderedFirstFrame() {
            // The only trustworthy "video is visible" signal. The watchdog is
            // cancelled here; if this never arrives, the watchdog falls back.
            if (!videoModeOn() || videoTextureView == null) return
            if (_state.value.videoNotice != null) return
            if (!_state.value.videoFirstFrameRendered) {
                Log.d(VIDEO_LOG_TAG, "first frame rendered track=${_state.value.currentTrack?.id}")
            }
            videoWatchdogJob?.cancel()
            videoWatchdogJob = null
            _state.update {
                if (it.videoFirstFrameRendered) it else it.copy(videoFirstFrameRendered = true)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(VIDEO_LOG_TAG, "player error code=${error.errorCode} track=${controller?.currentMediaItem?.mediaId}")
            // A missing video stream must never stop the song: fall back to
            // audio-only at the same position, once per track.
            val failedItem = controller?.currentMediaItem
            val failedTrackId = failedItem?.mediaId
            if (failedItem?.requestsVideo() == true && failedTrackId != null &&
                _state.value.videoFallbackTrackId != failedTrackId
            ) {
                fallBackToAudio(failedTrackId)
                return
            }
            _state.update {
                it.copy(
                    errorMessage = error.toPlaybackMessage(),
                    isBuffering = false,
                    isPlaying = false,
                )
            }
        }
    }

    fun connect() {
        if (controller != null || connecting) return
        connecting = true

        val token = SessionToken(appContext, ComponentName(appContext, MusicService::class.java))
        val future = MediaController.Builder(appContext, token)
            .setListener(controllerListener)
            .buildAsync()
        future.addListener(
            {
                connecting = false
                try {
                    val connectedController = future.get()
                    controller = connectedController
                    connectedController.addListener(playerListener)
                    videoTextureView?.let(connectedController::setVideoTextureView)
                    setVideoTrackEnabled(videoTextureView != null)
                    _state.update { it.copy(connected = true) }
                    refresh(connectedController)
                    pendingPlay?.let { pending ->
                        pendingPlay = null
                        play(pending.tracks, pending.index, pending.sourceTag)
                    }
                    startTicker()
                } catch (error: Throwable) {
                    _state.update { it.copy(errorMessage = error.toUserMessage()) }
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun play(tracks: List<Track>, startIndex: Int = 0, sourceTag: String? = null) {
        if (tracks.isEmpty()) return
        queueSyncJob?.cancel()
        connect()

        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val startId = tracks[safeIndex].id
        val newQueue = tracks.distinctBy { it.id }
        val newIndex = newQueue.indexOfFirst { it.id == startId }.coerceAtLeast(0)

        queue = newQueue
        currentSourceTag = sourceTag
        // A fresh play is a fresh video attempt even for the same track id:
        // clear any sticky fallback so the surface can come back.
        lastVideoTrackId = null
        cacheTracks(newQueue)
        prefetchAround(newQueue, newIndex)

        val activeController = controller
        if (activeController == null) {
            pendingPlay = PendingPlay(newQueue, newIndex, sourceTag)
            _state.update {
                it.copy(
                    currentTrack = newQueue[newIndex],
                    positionMs = 0,
                    errorMessage = null,
                    queue = newQueue,
                    currentIndex = newIndex,
                    videoFirstFrameRendered = false,
                    videoNotice = null,
                    videoFallbackTrackId = null,
                )
            }
            return
        }

        activeController.setMediaItems(
            newQueue.map { it.toMediaItem(video = videoModeOn()) },
            newIndex,
            0L,
        )
        activeController.prepare()
        activeController.play()
        _state.update {
            it.copy(
                currentTrack = newQueue[newIndex],
                isPlaying = true,
                isBuffering = true,
                positionMs = 0L,
                durationMs = newQueue[newIndex].durationMs ?: 0L,
                errorMessage = null,
                queue = newQueue,
                currentIndex = newIndex,
                videoWidth = 0,
                videoHeight = 0,
                videoFirstFrameRendered = false,
                videoNotice = null,
                videoFallbackTrackId = null,
            )
        }
    }

    /**
     * Reorders the live queue/timeline to a playlist's new order without
     * touching playback: no seek, no restart, play/pause preserved, so
     * Next follows the new order while the current song keeps playing.
     * Calls during one drag coalesce into a single permutation.
     * shortcut: only when the queue is exactly that playlist (same id set);
     * filtered or hand-edited queues keep their order until replayed.
     */
    fun syncQueueOrder(orderedIds: List<String>) {
        if (orderedIds.isEmpty()) return
        val baseIds = pendingPlay?.tracks?.map { it.id } ?: queue.map { it.id }
        if (baseIds.size != orderedIds.size || baseIds.toSet() != orderedIds.toSet()) return
        if (baseIds == orderedIds) return
        queueSyncJob?.cancel()
        queueSyncJob = scope.launch {
            delay(250L)
            pendingPlay?.let { pending ->
                val pendingIds = pending.tracks.map { it.id }
                if (pendingIds.size == orderedIds.size && pendingIds.toSet() == orderedIds.toSet()) {
                    val byId = pending.tracks.associateBy { it.id }
                    val reordered = orderedIds.mapNotNull { byId[it] }
                    if (reordered.size == pending.tracks.size) {
                        val startId = pending.tracks[pending.index].id
                        val newIndex = reordered.indexOfFirst { it.id == startId }.coerceAtLeast(0)
                        pendingPlay = pending.copy(tracks = reordered, index = newIndex)
                        queue = reordered
                        _state.update {
                            it.copy(
                                currentTrack = reordered[newIndex],
                                queue = reordered,
                                currentIndex = newIndex,
                            )
                        }
                        return@launch
                    }
                }
            }
            val activeController = controller ?: return@launch
            val currentIds = queue.map { it.id }
            val moves = permutationMoves(currentIds, orderedIds)
            if (moves.isEmpty()) return@launch
            val currentId = activeController.currentMediaItem?.mediaId ?: _state.value.currentTrack?.id
            moves.forEach { (from, to) -> runCatching { activeController.moveMediaItem(from, to) } }
            val byId = queue.associateBy { it.id }
            queue = orderedIds.mapNotNull { byId[it] }
            _state.update { state ->
                state.copy(
                    queue = queue,
                    currentIndex = queue.indexOfFirst { it.id == currentId }
                        .takeIf { it >= 0 } ?: state.currentIndex,
                )
            }
        }
    }

    fun seekToIndex(index: Int) {
        val activeController = controller ?: return
        if (index in queue.indices && index < activeController.mediaItemCount) {
            activeController.seekTo(index, 0L)
            activeController.play()
        }
    }

    fun addToQueue(track: Track) {
        if (queue.any { it.id == track.id }) {
            _state.update { it.copy(queue = queue) }
            return
        }
        queue = queue + track
        val activeController = controller
        if (activeController == null || activeController.mediaItemCount == 0) {
            play(queue, queue.lastIndex, "queue")
            return
        }
        activeController.addMediaItem(track.toMediaItem(video = videoModeOn()))
        _state.update { it.copy(queue = queue) }
    }

    fun playNext(track: Track) {
        val existingIndex = queue.indexOfFirst { it.id == track.id }
        if (existingIndex >= 0 && controller != null) {
            // "Play next" for the track already playing must be a no-op, not
            // a restart of the current song.
            if (existingIndex != controller?.currentMediaItemIndex) seekToIndex(existingIndex)
            return
        }
        val withoutTrack = queue.filterNot { it.id == track.id }
        val currentIndex = _state.value.currentIndex.coerceIn(0, maxOf(withoutTrack.lastIndex, 0))
        val newQueue = if (withoutTrack.isEmpty()) {
            listOf(track)
        } else {
            withoutTrack.toMutableList().apply { add(currentIndex + 1, track) }
        }
        queue = newQueue

        val activeController = controller
        if (activeController == null || activeController.mediaItemCount == 0) {
            play(newQueue, if (newQueue.size == 1) 0 else currentIndex + 1, "queue")
            return
        }
        val insertIndex = (activeController.currentMediaItemIndex + 1).coerceIn(0, activeController.mediaItemCount)
        activeController.addMediaItem(insertIndex, track.toMediaItem(video = videoModeOn()))
        _state.update { it.copy(queue = queue) }
    }

    fun clearQueue() {
        finalizeTrackedSession(completed = false)
        // A not-yet-connected play must not resurrect a cleared queue when
        // the connection completes.
        pendingPlay = null
        queueSyncJob?.cancel()
        queueSyncJob = null
        lastVideoTrackId = null
        val activeController = controller
        queue = emptyList()
        if (activeController != null) {
            activeController.stop()
            activeController.clearMediaItems()
        }
        _state.update {
            it.copy(
                currentTrack = null,
                isPlaying = false,
                isBuffering = false,
                positionMs = 0L,
                durationMs = 0L,
                queue = emptyList(),
                currentIndex = 0,
            )
        }
    }

    fun setShuffleEnabled(enabled: Boolean) {
        controller?.setShuffleModeEnabled(enabled)
        _state.update { it.copy(shuffleEnabled = enabled) }
    }

    fun cycleRepeatMode() {
        val activeController = controller ?: return
        val nextMode = when (activeController.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        activeController.repeatMode = nextMode
        _state.update { it.copy(repeatMode = nextMode) }
    }

    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        sleepJob = null
        _state.update { it.copy(sleepTimerMinutes = minutes.coerceAtLeast(0)) }
        if (minutes <= 0) return
        sleepJob = scope.launch {
            delay(minutes * 60_000L)
            controller?.pause()
            _state.update { it.copy(sleepTimerMinutes = 0) }
        }
    }

    /**
     * Turns the video surface on/off for the track that is playing right now.
     * The current position is kept, so switching never restarts the song.
     */
    fun setVideoMode(enabled: Boolean) {
        if (_state.value.videoModeEnabled == enabled) return
        _state.update {
            it.copy(
                videoModeEnabled = enabled,
                videoWidth = 0,
                videoHeight = 0,
                videoFirstFrameRendered = false,
                videoNotice = null,
                videoFallbackTrackId = null,
            )
        }
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { preferencesStore?.setVideoModeEnabled(enabled) }
            }
        }
        if (!enabled) {
            videoWatchdogJob?.cancel()
            videoWatchdogJob = null
            videoTextureView?.let { view -> controller?.clearVideoTextureView(view) }
            setVideoTrackEnabled(false)
        }
        rebuildTimelineForVideoMode()
        if (enabled) {
            _state.value.currentTrack?.let { current ->
                videoPrefetch?.invoke(current.id)
                val next = queue.getOrNull(_state.value.currentIndex + 1)
                next?.let { videoPrefetch?.invoke(it.id) }
                if (videoTextureView != null) startVideoWatchdog(current.id)
            }
        }
    }

    /**
     * Attaches the player screen's [TextureView]. MediaController bridges the
     * view's SurfaceTexture to ExoPlayer and releases it when the screen
     * closes, so audio keeps playing without fetching a video nobody can see.
     */
    fun attachVideoTexture(view: TextureView?) {
        if (videoTextureView === view) return
        videoTextureView?.let { previous ->
            controller?.clearVideoTextureView(previous)
        }
        videoTextureView = view
        val activeController = controller
        if (view == null) {
            // Nothing renders the clip any more; stop loading video samples and
            // forget the size so the next open starts from artwork again.
            videoWatchdogJob?.cancel()
            videoWatchdogJob = null
            setVideoTrackEnabled(false)
            _state.update {
                it.copy(videoWidth = 0, videoHeight = 0, videoFirstFrameRendered = false)
            }
            Log.d(VIDEO_LOG_TAG, "surface detached")
            return
        }
        Log.d(VIDEO_LOG_TAG, "surface attached enabled=${videoModeOn()}")
        setVideoTrackEnabled(true)
        activeController?.setVideoTextureView(view)
        if (videoModeOn()) {
            _state.value.currentTrack?.id?.let(::startVideoWatchdog)
        }
    }

    private fun setVideoTrackEnabled(enabled: Boolean) {
        val activeController = controller ?: return
        // Always apply the desired state: trackSelectionParameters read back
        // from a MediaController is a snapshot that can lag our own previous
        // command, and guarding on it can swallow the re-enable entirely.
        activeController.trackSelectionParameters = activeController.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !enabled)
            .build()
    }

    /**
     * If the first frame never arrives while playing, stop wasting bandwidth
     * on a video nobody can see and fall back to audio-only for this track.
     * Only playing time counts toward the timeout: pausing neither burns the
     * budget nor triggers an instant fallback on resume, and a transient
     * null current track (e.g. during reconnect) does not kill the watchdog.
     */
    private fun startVideoWatchdog(trackId: String) {
        videoWatchdogJob?.cancel()
        videoWatchdogJob = scope.launch {
            var playingWaitedMs = 0L
            while (isActive) {
                delay(VIDEO_WATCHDOG_POLL_MS)
                val snapshot = _state.value
                if (!snapshot.videoModeEnabled || videoTextureView == null ||
                    snapshot.videoFirstFrameRendered || snapshot.videoNotice != null
                ) {
                    return@launch
                }
                val currentId = snapshot.currentTrack?.id
                if (currentId != null && currentId != trackId) return@launch
                if (controller?.playWhenReady == true) {
                    playingWaitedMs += VIDEO_WATCHDOG_POLL_MS
                    if (playingWaitedMs >= VIDEO_FIRST_FRAME_TIMEOUT_MS) {
                        Log.w(VIDEO_LOG_TAG, "watchdog: no first frame track=$trackId")
                        fallBackToAudio(trackId)
                        return@launch
                    }
                }
            }
        }
    }

    /** Rebuilds the timeline with the current video flag, keeping position. */
    private fun rebuildTimelineForVideoMode(failedTrackId: String? = null, attempt: Int = 0) {
        val activeController = controller ?: return
        if (activeController.mediaItemCount == 0) return
        if (queue.size != activeController.mediaItemCount) {
            // The controller's timeline snapshot can lag a just-issued
            // setMediaItems; retry briefly instead of silently doing nothing
            // (state has already flipped, so a no-op would strand the UI).
            if (attempt < VIDEO_REBUILD_MAX_ATTEMPTS) {
                scope.launch {
                    delay(VIDEO_REBUILD_RETRY_DELAY_MS)
                    rebuildTimelineForVideoMode(failedTrackId, attempt + 1)
                }
            }
            return
        }
        val index = activeController.currentMediaItemIndex.coerceIn(0, queue.lastIndex)
        val position = activeController.currentPosition.coerceAtLeast(0L)
        val resume = activeController.playWhenReady
        activeController.setMediaItems(
            queue.map { track ->
                track.toMediaItem(video = videoModeOn() && track.id != failedTrackId)
            },
            index,
            position,
        )
        activeController.prepare()
        if (resume) activeController.play()
    }

    private fun fallBackToAudio(trackId: String) {
        videoWatchdogJob?.cancel()
        videoWatchdogJob = null
        _state.update {
            it.copy(
                videoFallbackTrackId = trackId,
                videoNotice = ErrorText.VIDEO_UNAVAILABLE,
                videoWidth = 0,
                videoHeight = 0,
                videoFirstFrameRendered = false,
                errorMessage = null,
            )
        }
        rebuildTimelineForVideoMode(failedTrackId = trackId)
    }

    private fun videoModeOn(): Boolean = _state.value.videoModeEnabled

    /** Records explicit taste feedback (favorite / playlist-add / dislike) locally. */
    fun recordFeedback(track: Track, signal: String) {
        val store = historyStore ?: return
        val event = ListeningEvent(
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            artistId = track.artistId,
            album = track.album,
            albumId = track.albumId,
            artworkUrl = track.artworkUrl,
            durationSeconds = track.durationSeconds,
            playedMs = 0L,
            durationMs = track.durationMs ?: 0L,
            completed = false,
            timestampMs = System.currentTimeMillis(),
            sourceTag = signal,
            signal = signal,
        )
        scope.launch {
            withContext(Dispatchers.IO) {
                try {
                    store.record(event)
                } catch (_: Throwable) {
                    // Best-effort local feedback only.
                }
            }
        }
    }

    fun togglePlayPause() {
        val activeController = controller ?: return
        when {
            activeController.playbackState == Player.STATE_ENDED -> {
                activeController.seekTo(0L)
                activeController.play()
            }

            activeController.playWhenReady -> activeController.pause()

            else -> {
                if (activeController.playbackState == Player.STATE_IDLE) {
                    activeController.prepare()
                }
                activeController.play()
            }
        }
    }

    fun next() {
        val activeController = controller ?: return
        if (activeController.hasNextMediaItem()) {
            activeController.seekToNextMediaItem()
        }
    }

    fun previous() {
        val activeController = controller ?: return
        if (activeController.currentPosition > 3_000L) {
            activeController.seekTo(0L)
        } else if (activeController.hasPreviousMediaItem()) {
            activeController.seekToPreviousMediaItem()
        } else {
            activeController.seekTo(0L)
        }
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun retry() {
        val activeController = controller ?: return
        _state.update { it.copy(errorMessage = null) }
        activeController.prepare()
        activeController.play()
    }

    fun dismissError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private fun startTicker() {
        if (tickerJob != null) return
        tickerJob = scope.launch {
            while (isActive) {
                // Paused playback needs no position polling; state changes
                // (play/pause, seek, track change) still arrive via onEvents.
                controller?.takeIf { it.playWhenReady }?.let(::refresh)
                delay(500L)
            }
        }
    }

    private fun refresh(player: Player) {
        val mediaId = player.currentMediaItem?.mediaId
        val track = queue.firstOrNull { it.id == mediaId }
            ?: queue.getOrNull(player.currentMediaItemIndex)
            ?: player.currentMediaItem?.mediaMetadata?.extras
                ?.getString(TRACK_SNAPSHOT_KEY)
                ?.let { raw -> runCatching { TrackSnapshotCodec.decode(JSONObject(raw)) }.getOrNull() }

        val playbackDuration = player.duration
            .takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0L }
        val duration = playbackDuration ?: track?.durationMs ?: 0L
        track?.let { updateListeningSession(it, player, duration) }
        val playIntentActive = player.playWhenReady &&
            player.playbackState != Player.STATE_ENDED &&
            player.playbackState != Player.STATE_IDLE

        // A new track starts as a fresh video attempt: clear stale size/notice
        // so the artwork stays visible while the video source is prepared.
        if (track?.id != lastVideoTrackId) {
            val newTrackId = track?.id
            lastVideoTrackId = newTrackId
            VideoDiagnostics.reset()
            videoWatchdogJob?.cancel()
            videoWatchdogJob = null
            _state.update {
                it.copy(
                    videoWidth = 0,
                    videoHeight = 0,
                    videoFirstFrameRendered = false,
                    videoNotice = null,
                    videoFallbackTrackId = null,
                )
            }
            if (newTrackId != null && videoModeOn() && videoTextureView != null) {
                startVideoWatchdog(newTrackId)
            }
        }

        val surfaceVideoSize = player.videoSize
        _state.update { current ->
            current.copy(
                connected = true,
                currentTrack = if (mediaId == null) null else track ?: current.currentTrack,
                isPlaying = playIntentActive,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                positionMs = player.currentPosition.coerceIn(0L, duration.takeIf { it > 0L } ?: Long.MAX_VALUE),
                durationMs = duration,
                hasNext = player.hasNextMediaItem(),
                hasPrevious = player.hasPreviousMediaItem(),
                errorMessage = if (player.playerError != null) current.errorMessage else null,
                queue = queue,
                currentIndex = player.currentMediaItemIndex.coerceAtLeast(0),
                shuffleEnabled = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
                bufferedPositionMs = player.bufferedPosition
                    .takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0L } ?: 0L,
                playbackSpeed = player.playbackParameters.speed.takeIf { it > 0f } ?: 1f,
                videoWidth = if (videoModeOn() && videoTextureView != null) {
                    surfaceVideoSize.width.coerceAtLeast(0)
                } else {
                    0
                },
                videoHeight = if (videoModeOn() && videoTextureView != null) {
                    surfaceVideoSize.height.coerceAtLeast(0)
                } else {
                    0
                },
                videoDebugInfo = if (videoModeOn()) {
                    val w = if (videoTextureView != null) surfaceVideoSize.width.coerceAtLeast(0) else 0
                    val h = if (videoTextureView != null) surfaceVideoSize.height.coerceAtLeast(0) else 0
                    "${VideoDiagnostics.summary()} ${w}x$h " +
                        "frame=${if (current.videoFirstFrameRendered) "ya" else "belum"}"
                } else {
                    ""
                },
            )
        }
    }

    private var lastPrefetchTrackId: String? = null

    /**
     * Warms everything the *next* moments will need: lyrics + artwork for the
     * track that just started, and the stream resolution + artwork for the
     * following queue entry so transitions and the lyrics button are instant.
     * All warming is deduplicated downstream; this only avoids re-issuing the
     * same work on every 500 ms UI refresh.
     */
    private fun prefetchAround(tracks: List<Track>, index: Int) {
        val current = tracks.getOrNull(index) ?: return
        if (lastPrefetchTrackId == current.id) return
        lastPrefetchTrackId = current.id
        if (lyricsPrefetchEnabled()) {
            lyricsPrefetch?.invoke(current)
        }
        artworkPrefetch?.invoke(current)
        tracks.getOrNull(index + 1)?.let { next ->
            streamPrefetch?.invoke(next.id)
            artworkPrefetch?.invoke(next)
        }
        if (videoModeOn()) {
            videoPrefetch?.invoke(current.id)
            tracks.getOrNull(index + 1)?.let { next -> videoPrefetch?.invoke(next.id) }
        }
    }

    private fun cacheTracks(tracks: List<Track>) {
        val store = trackCacheStore ?: return
        scope.launch {
            withContext(Dispatchers.IO) {
                try {
                    store.upsertAll(tracks)
                } catch (_: Throwable) {
                    // Best-effort local metadata cache only.
                }
            }
        }
    }

    private fun updateListeningSession(track: Track, player: Player, durationMs: Long) {
        if (trackedTrack?.id != track.id) {
            finalizeTrackedSession(completed = false)
            trackedTrack = track
            trackedMaxPositionMs = 0L
            trackedListenedMs = 0L
            trackedLastPositionMs = player.currentPosition
            trackedDurationMs = durationMs
            trackedSourceTag = currentSourceTag
            val queueIndex = queue.indexOfFirst { it.id == track.id }
            if (queueIndex >= 0) {
                prefetchAround(queue, queueIndex)
            }
        }
        trackedDurationMs = maxOf(trackedDurationMs, durationMs, track.durationMs ?: 0L)

        val activelyPlaying = player.playWhenReady &&
            player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED
        if (activelyPlaying) {
            val position = player.currentPosition
            val delta = position - trackedLastPositionMs
            if (delta in 0..2_000L) {
                trackedListenedMs += delta
            }
            trackedLastPositionMs = position
            trackedMaxPositionMs = maxOf(trackedMaxPositionMs, position)
        }

        if (player.playbackState == Player.STATE_ENDED) {
            finalizeTrackedSession(completed = true)
        }
    }

    private fun finalizeTrackedSession(completed: Boolean) {
        val track = trackedTrack ?: return
        val playedMs = maxOf(trackedListenedMs, minOf(trackedMaxPositionMs, trackedListenedMs + 2_000L))
        val durationMs = maxOf(trackedDurationMs, track.durationMs ?: 0L)
        val sourceTag = trackedSourceTag
        trackedTrack = null
        trackedMaxPositionMs = 0L
        trackedListenedMs = 0L
        trackedLastPositionMs = 0L
        trackedDurationMs = 0L
        trackedSourceTag = null

        if (playedMs < 5_000L) return

        val isCompleted = completed || (durationMs > 0L && playedMs >= (durationMs * 0.9).toLong())
        val event = ListeningEvent(
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            artistId = track.artistId,
            album = track.album,
            albumId = track.albumId,
            artworkUrl = track.artworkUrl,
            durationSeconds = track.durationSeconds,
            playedMs = playedMs,
            durationMs = durationMs,
            completed = isCompleted,
            timestampMs = System.currentTimeMillis(),
            sourceTag = sourceTag,
            signal = SIGNAL_PLAY,
        )
        scope.launch {
            withContext(Dispatchers.IO) {
                // Both stores are best-effort and must never affect playback.
                runCatching { historyStore?.record(event) }
                runCatching { statsStore?.recordPlay(event) }
            }
        }
    }

    private fun PlaybackException.toPlaybackMessage(): String {
        var current: Throwable? = this
        var guard = 0
        while (current != null && guard < 10) {
            if (current is StreamPlaybackException) {
                return current.message ?: ErrorText.GENERIC
            }
            current = current.cause
            guard++
        }
        return toUserMessage()
    }
}

private const val TRACK_SNAPSHOT_KEY = "tamamusic_track_snapshot"

/** Diagnostics for the video path. Never log signed URLs, headers or tokens. */
private const val VIDEO_LOG_TAG = "TamaVideo"
private const val VIDEO_FIRST_FRAME_TIMEOUT_MS = 20_000L
private const val VIDEO_WATCHDOG_POLL_MS = 1_000L
private const val VIDEO_REBUILD_MAX_ATTEMPTS = 3
private const val VIDEO_REBUILD_RETRY_DELAY_MS = 300L

/** Stable media URI; video mode only adds the flag the media source factory reads. */
internal fun trackStreamUri(trackId: String, video: Boolean): String =
    if (video) "tamamusic://stream/$trackId?$VIDEO_QUERY_PARAM=$VIDEO_QUERY_VALUE"
    else "tamamusic://stream/$trackId"

private fun Track.toMediaItem(video: Boolean): MediaItem {
    val extras = Bundle().apply {
        putString(TRACK_SNAPSHOT_KEY, TrackSnapshotCodec.encode(this@toMediaItem).toString())
    }
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist)
        .setAlbumTitle(album)
        .setExtras(extras)
        .apply { artworkUrl?.let { setArtworkUri(it.toUri()) } }
        .build()

    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(trackStreamUri(id, video))
        .setMediaMetadata(metadata)
        .build()
}
