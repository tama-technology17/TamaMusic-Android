package com.tamamusic.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.toBitmap
import com.tamamusic.MainActivity
import com.tamamusic.R
import com.tamamusic.player.MusicService
import com.tamamusic.util.ArtworkUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object NowPlayingWidgetRenderer {
    private const val ARTWORK_PX = 192
    private const val REQ_OPEN = 100
    private const val REQ_PREVIOUS = 101
    private const val REQ_TOGGLE = 102
    private const val REQ_NEXT = 103

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun updateAll(
        context: Context,
        appWidgetIds: IntArray,
        onFinished: (() -> Unit)? = null,
    ) {
        if (appWidgetIds.isEmpty()) {
            onFinished?.invoke()
            return
        }
        val appContext = context.applicationContext
        scope.launch {
            try {
                val store = NowPlayingWidgetStore(appContext)
                val snapshot = store.load() ?: NowPlayingWidgetSnapshot()
                val manager = AppWidgetManager.getInstance(appContext)
                manager.updateAppWidget(
                    appWidgetIds,
                    buildViews(appContext, snapshot, artwork = null),
                )

                val artworkUrl = snapshot.artworkUrl
                if (snapshot.hasTrack && !artworkUrl.isNullOrBlank()) {
                    val artwork = loadArtwork(appContext, artworkUrl)
                    if (artwork != null) {
                        val latest = store.load()
                        if (latest != null &&
                            latest.trackId == snapshot.trackId &&
                            latest.artworkUrl == artworkUrl
                        ) {
                            manager.updateAppWidget(
                                appWidgetIds,
                                buildViews(appContext, latest, artwork),
                            )
                        }
                    }
                }
            } finally {
                onFinished?.invoke()
            }
        }
    }

    private suspend fun loadArtwork(context: Context, url: String): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(ArtworkUrl.sized(url, ARTWORK_PX))
                    .size(ARTWORK_PX)
                    .allowHardware(false)
                    .crossfade(false)
                    .build()
                context.imageLoader.execute(request).image?.toBitmap()
            }.getOrNull()
        }

    private fun buildViews(
        context: Context,
        snapshot: NowPlayingWidgetSnapshot,
        artwork: Bitmap?,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_now_playing)

        views.setOnClickPendingIntent(R.id.widget_root, openAppIntent(context))
        views.setOnClickPendingIntent(R.id.widget_previous, serviceIntent(context, REQ_PREVIOUS, MusicService.ACTION_WIDGET_PREVIOUS))
        views.setOnClickPendingIntent(R.id.widget_play_pause, serviceIntent(context, REQ_TOGGLE, MusicService.ACTION_WIDGET_TOGGLE))
        views.setOnClickPendingIntent(R.id.widget_next, serviceIntent(context, REQ_NEXT, MusicService.ACTION_WIDGET_NEXT))

        views.setContentDescription(R.id.widget_root, context.getString(R.string.widget_action_open))
        views.setContentDescription(R.id.widget_previous, context.getString(R.string.widget_action_previous))
        views.setContentDescription(R.id.widget_next, context.getString(R.string.widget_action_next))
        views.setContentDescription(
            R.id.widget_play_pause,
            context.getString(
                if (snapshot.isPlaying) R.string.widget_action_pause else R.string.widget_action_play,
            ),
        )

        if (!snapshot.hasTrack) {
            views.setTextViewText(R.id.widget_title, context.getString(R.string.widget_empty_title))
            views.setTextViewText(R.id.widget_subtitle, context.getString(R.string.widget_empty_subtitle))
            views.setViewVisibility(R.id.widget_artwork, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_idle_icon, android.view.View.VISIBLE)
            views.setViewVisibility(R.id.widget_progress, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_controls, android.view.View.GONE)
            return views
        }

        val positionMs = WidgetFormat.effectivePositionMs(snapshot, System.currentTimeMillis())
        views.setTextViewText(R.id.widget_title, snapshot.title.ifBlank { context.getString(R.string.widget_now_playing_label) })
        views.setTextViewText(
            R.id.widget_subtitle,
            if (snapshot.isBuffering) context.getString(R.string.widget_buffering) else snapshot.artist,
        )
        views.setImageViewResource(
            R.id.widget_play_pause,
            if (snapshot.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
        )
        views.setViewVisibility(R.id.widget_progress, android.view.View.VISIBLE)
        views.setViewVisibility(R.id.widget_controls, android.view.View.VISIBLE)
        views.setProgressBar(
            R.id.widget_progress,
            1000,
            WidgetFormat.progressPermille(positionMs, snapshot.durationMs),
            false,
        )
        views.setTextViewText(R.id.widget_position, WidgetFormat.formatTime(positionMs))
        views.setTextViewText(R.id.widget_duration, WidgetFormat.formatTime(snapshot.durationMs))

        if (artwork != null) {
            views.setViewVisibility(R.id.widget_artwork, android.view.View.VISIBLE)
            views.setViewVisibility(R.id.widget_idle_icon, android.view.View.GONE)
            views.setImageViewBitmap(R.id.widget_artwork, artwork)
        } else {
            views.setViewVisibility(R.id.widget_artwork, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_idle_icon, android.view.View.VISIBLE)
        }
        return views
    }

    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            REQ_OPEN,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun serviceIntent(context: Context, requestCode: Int, action: String): PendingIntent {
        val intent = Intent(context, MusicService::class.java).setAction(action)
        return PendingIntent.getService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
