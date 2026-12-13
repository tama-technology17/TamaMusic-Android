package com.tamamusic.player

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import android.os.Bundle
import com.tamamusic.data.local.ListeningHistoryStore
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
)

/**
 * Single source of truth for the UI. Owns a MediaController connection to
 * [MusicService], which in turn owns the ExoPlayer instance.
 */
@UnstableApi
class PlayerManager(
    context: Context,
    private val historyStore: ListeningHistoryStore? = null,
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

    private data class PendingPlay(val tracks: List<Track>, val index: Int, val sourceTag: String? = null)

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

        override fun onPlayerError(error: PlaybackException) {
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
        connect()

        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        val startId = tracks[safeIndex].id
        val newQueue = tracks.distinctBy { it.id }
        val newIndex = newQueue.indexOfFirst { it.id == startId }.coerceAtLeast(0)

        queue = newQueue
        currentSourceTag = sourceTag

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
                )
            }
            return
        }

        activeController.setMediaItems(
            newQueue.map { it.toMediaItem() },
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
            )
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
        activeController.addMediaItem(track.toMediaItem())
        _state.update { it.copy(queue = queue) }
    }

    fun playNext(track: Track) {
        val existingIndex = queue.indexOfFirst { it.id == track.id }
        if (existingIndex >= 0 && controller != null) {
            seekToIndex(existingIndex)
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
        activeController.addMediaItem(insertIndex, track.toMediaItem())
        _state.update { it.copy(queue = queue) }
    }

    fun clearQueue() {
        finalizeTrackedSession(completed = false)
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
                controller?.let(::refresh)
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
            )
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

        val store = historyStore ?: return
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
                try {
                    store.record(event)
                } catch (_: Throwable) {
                    // Listening history is best-effort and must never affect playback.
                }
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

private fun Track.toMediaItem(): MediaItem {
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
        .setUri("tamamusic://stream/$id")
        .setMediaMetadata(metadata)
        .build()
}
