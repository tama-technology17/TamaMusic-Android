package com.tamamusic.util

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatBytesTest {

    @Test
    fun bytesBelowOneKilobyteStayWhole() {
        assertEquals("0 B", formatBytes(0L))
        assertEquals("812 B", formatBytes(812L))
        assertEquals("1023 B", formatBytes(1023L))
    }

    @Test
    fun largerSizesUseOneDecimalAndTheLargestUnit() {
        assertEquals("1.0 KB", formatBytes(1024L))
        assertEquals("1.5 KB", formatBytes(1536L))
        assertEquals("1.0 MB", formatBytes(1024L * 1024L))
        assertEquals("2.5 MB", formatBytes((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.0 GB", formatBytes(1024L * 1024L * 1024L))
    }
}
