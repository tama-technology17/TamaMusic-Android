package com.tamamusic.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import com.tamamusic.player.PlayerUiState

class NowPlayingWidgetPublisher(context: Context) {
    private val appContext = context.applicationContext
    private val store = NowPlayingWidgetStore(appContext)
    private var lastObserved: NowPlayingWidgetSnapshot? = null
    private var lastPublishedAtMs = 0L

    fun onState(state: PlayerUiState) {
        val nowMs = System.currentTimeMillis()
        val track = state.currentTrack
        val snapshot = NowPlayingWidgetSnapshot(
            trackId = track?.id.orEmpty(),
            title = track?.title.orEmpty(),
            artist = track?.artist.orEmpty(),
            artworkUrl = track?.artworkUrl,
            isPlaying = track != null && state.isPlaying,
            isBuffering = track != null && state.isBuffering,
            positionMs = state.positionMs.coerceAtLeast(0L),
            durationMs = state.durationMs.takeIf { it > 0L } ?: track?.durationMs ?: 0L,
            updatedAtMs = nowMs,
        )
        val previous = lastObserved
        lastObserved = snapshot
        if (!WidgetUpdatePolicy.shouldPublish(previous, snapshot, lastPublishedAtMs, nowMs)) return

        lastPublishedAtMs = nowMs
        store.save(snapshot)
        val manager = AppWidgetManager.getInstance(appContext)
        val ids = manager.getAppWidgetIds(
            ComponentName(appContext, NowPlayingWidgetProvider::class.java),
        )
        if (ids.isNotEmpty()) {
            NowPlayingWidgetRenderer.updateAll(appContext, ids)
        }
    }
}
