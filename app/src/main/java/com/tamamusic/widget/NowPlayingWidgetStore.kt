package com.tamamusic.widget

import android.content.Context

class NowPlayingWidgetStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): NowPlayingWidgetSnapshot? =
        NowPlayingWidgetCodec.decode(prefs.getString(KEY_SNAPSHOT, null))

    fun save(snapshot: NowPlayingWidgetSnapshot) {
        prefs.edit()
            .putString(KEY_SNAPSHOT, NowPlayingWidgetCodec.encode(snapshot))
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "now_playing_widget"
        const val KEY_SNAPSHOT = "snapshot"
    }
}
