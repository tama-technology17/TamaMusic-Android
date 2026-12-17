package com.tamamusic.data.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadProgressFormatTest {

    @Test
    fun percentIsClampedToKnownTotal() {
        assertEquals(0, downloadPercent(0L, 1_000L))
        assertEquals(50, downloadPercent(500L, 1_000L))
        assertEquals(99, downloadPercent(999L, 1_000L))
        assertEquals(100, downloadPercent(1_500L, 1_000L))
    }

    @Test
    fun percentIsUnknownWithoutPositiveTotal() {
        assertNull(downloadPercent(500L, null))
        assertNull(downloadPercent(500L, 0L))
        assertNull(downloadPercent(500L, -1L))
    }

    @Test
    fun byteCountUsesReadableUnits() {
        assertEquals("512 B", formatDownloadBytes(512L))
        assertEquals("1.0 KB", formatDownloadBytes(1_024L))
        assertEquals("1.5 KB", formatDownloadBytes(1_536L))
        assertEquals("1.2 MB", formatDownloadBytes(1_258_291L))
        assertEquals("2.0 GB", formatDownloadBytes(2L * 1_024L * 1_024L * 1_024L))
    }
}
