package com.tamamusic.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseFormatTest {

    @Test
    fun formatsIsoReleaseDateInIndonesian() {
        assertEquals("16 Des 2026", formatReleaseDate("2026-12-16T10:00:00Z"))
        assertEquals("1 Jan 2027", formatReleaseDate("2027-01-01T00:30:00+07:00"))
    }

    @Test
    fun blankOrInvalidDateIsNull() {
        assertNull(formatReleaseDate(null))
        assertNull(formatReleaseDate(""))
        assertNull(formatReleaseDate("bukan-tanggal"))
    }
}
