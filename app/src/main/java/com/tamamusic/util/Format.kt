package com.tamamusic.util

import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

fun formatDuration(seconds: Int?): String {
    if (seconds == null || seconds <= 0) return ""
    return formatMillis(seconds * 1000L)
}

/**
 * Human Indonesian listening total for the statistics page:
 * "45 detik", "12 menit", "1 jam", "12 jam 34 menit". Values are floored
 * to whole units so a partially played minute never rounds itself up.
 */
fun formatListeningDuration(millis: Long): String {
    if (millis <= 0L) return "0 menit"
    val totalSeconds = millis / 1000L
    if (totalSeconds < 60L) return "$totalSeconds detik"
    val totalMinutes = totalSeconds / 60L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> "$hours jam $minutes menit"
        hours > 0L -> "$hours jam"
        else -> "$minutes menit"
    }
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

/** Human byte size: "812 B", "4.2 MB", "1.1 GB". */
fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    var value = bytes.toDouble()
    var unit = "B"
    for (next in listOf("KB", "MB", "GB")) {
        value /= 1024.0
        unit = next
        if (value < 1024.0) break
    }
    return String.format(Locale.US, "%.1f %s", value, unit)
}

private val releaseDateFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("id-ID"))

/** Formats a GitHub RFC 3339 release timestamp as "16 Des 2026"; null if unusable. */
fun formatReleaseDate(iso: String?): String? {
    if (iso.isNullOrBlank()) return null
    return try {
        OffsetDateTime.parse(iso).toLocalDate().format(releaseDateFormatter)
    } catch (_: Exception) {
        null
    }
}
