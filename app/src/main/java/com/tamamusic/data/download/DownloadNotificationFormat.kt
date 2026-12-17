package com.tamamusic.data.download

import java.util.Locale

/** Whole-percent progress clamped to a known positive total. */
internal fun downloadPercent(bytes: Long, totalBytes: Long?): Int? {
    if (totalBytes == null || totalBytes <= 0L) return null
    return ((bytes.coerceIn(0L, totalBytes) * 100L) / totalBytes).toInt()
}

/** Compact binary byte count for lock-screen and notification text. */
internal fun formatDownloadBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    if (safe < 1_024L) return "$safe B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = safe.toDouble()
    var unitIndex = -1
    while (value >= 1_024.0 && unitIndex < units.lastIndex) {
        value /= 1_024.0
        unitIndex++
    }
    return String.format(Locale.US, "%.1f %s", value, units[unitIndex])
}
