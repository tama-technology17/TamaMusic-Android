package com.tamamusic.util

import java.util.Locale

fun formatDuration(seconds: Int?): String {
    if (seconds == null || seconds <= 0) return ""
    return formatMillis(seconds * 1000L)
}

fun formatMillis(millis: Long): String {
    if (millis <= 0L) return "0:00"
    val totalSeconds = millis / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}
