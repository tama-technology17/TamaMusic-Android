package com.tamamusic.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.tamamusic.MainActivity
import com.tamamusic.R
import com.tamamusic.TamaMusicApplication
import java.io.IOException

@UnstableApi
class MusicService : MediaSessionService() {

    private companion object {
        const val VIDEO_LOG_TAG = "TamaVideo"
        const val POSITION_POLL_MS = 250L
    }

    private var mediaSession: MediaSession? = null

    // True player position for SABR flow control, polled from ExoPlayer.
    // SABR producers wait for this to advance before fetching more segments.
    private val playbackPosition = SabrPlaybackPosition()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val positionTick = object : Runnable {
        override fun run() {
            mediaSession?.player?.let { playbackPosition.update(it.currentPosition) }
            mainHandler.postDelayed(this, POSITION_POLL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val container = (application as TamaMusicApplication).container

        val trackDataSourceFactory = TrackDataSourceFactory(
            streamProvider = container.streamProvider,
            httpClient = container.innerTubeClient.httpClient,
            audioCacheHolder = container.audioCacheHolder,
            playbackPosition = playbackPosition,
            offlineStore = container.offlineStore,
        )
        val audioSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(trackDataSourceFactory)
        // Transient load failures (SABR probe hiccups, brief network drops)
        // get the default bounded retries instead of failing the video
        // source outright; PlayerManager's watchdog still falls back to
        // audio-only if no first frame arrives.
        val videoSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(trackDataSourceFactory)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy())
        val mediaSourceFactory = TrackMediaSourceFactory(audioSourceFactory, videoSourceFactory)

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(30_000L)
            .build()

        // Video-path diagnostics for logcat (`adb logcat -s TamaVideo`).
        // Deliberately free of URIs, headers and error messages: signed media
        // URLs must never end up in logs. Error class + Media3 codes only.
        player.addListener(
            object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    Log.d(VIDEO_LOG_TAG, "service video size ${videoSize.width}x${videoSize.height}")
                }

                override fun onRenderedFirstFrame() {
                    Log.d(VIDEO_LOG_TAG, "service first frame rendered")
                }

                override fun onPlayerError(error: PlaybackException) {
                    Log.w(
                        VIDEO_LOG_TAG,
                        "service player error code=${error.errorCode} type=${error::class.simpleName}",
                    )
                    VideoDiagnostics.recordPlayerError(error.errorCode)
                }
            },
        )
        player.addAnalyticsListener(
            object : AnalyticsListener {
                override fun onLoadError(
                    eventTime: AnalyticsListener.EventTime,
                    loadEventInfo: LoadEventInfo,
                    mediaLoadData: MediaLoadData,
                    error: IOException,
                    wasCanceled: Boolean,
                ) {
                    if (!wasCanceled) {
                        Log.w(
                            VIDEO_LOG_TAG,
                            "load error dataType=${mediaLoadData.dataType} error=${error::class.simpleName}",
                        )
                        VideoDiagnostics.recordLoadError(error::class.simpleName ?: "IOException")
                    }
                }
            },
        )

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .build()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelName(R.string.notification_channel_name)
            .build()
            .apply { setSmallIcon(R.drawable.ic_stat_music) }
        setMediaNotificationProvider(notificationProvider)

        mainHandler.post(positionTick)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(positionTick)
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
