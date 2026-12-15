package com.tamamusic.player

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoPlaybackPositionTest {

    @Test
    fun holderStartsAtZeroAndSupplierReflectsUpdates() {
        val holder = SabrPlaybackPosition()

        assertEquals(0L, holder.positionMs)
        assertEquals(0L, holder.supplier().invoke())

        holder.update(12_345L)

        assertEquals(12_345L, holder.positionMs)
        assertEquals(12_345L, holder.supplier().invoke())
    }

    @Test
    fun holderCoercesNegativePositionsToZero() {
        val holder = SabrPlaybackPosition()

        holder.update(-500L)

        assertEquals(0L, holder.positionMs)
    }

}
