package com.tamamusic.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent

class NowPlayingWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == AppWidgetManager.ACTION_APPWIDGET_UPDATE) {
            val ids = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS)
                ?: AppWidgetManager.getInstance(context).getAppWidgetIds(
                    ComponentName(context, NowPlayingWidgetProvider::class.java),
                )
            val pendingResult = goAsync()
            NowPlayingWidgetRenderer.updateAll(context, ids) {
                pendingResult.finish()
            }
            return
        }
        super.onReceive(context, intent)
    }
}
