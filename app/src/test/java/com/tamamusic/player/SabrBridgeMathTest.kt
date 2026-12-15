package com.tamamusic.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SabrBridgeMathTest {

    @Test
    fun producerStartsAtMappedTimeOnFreshOpen() {
        assertEquals(0L, producerStartTimeMs(mappedTimeMs = 0L, skipInitialization = false))
        assertEquals(150_000L, producerStartTimeMs(mappedTimeMs = 150_000L, skipInitialization = false))
    }

    @Test
    fun producerPrerollsBeforeSeekTargetOnReopen() {
        assertEquals(140_000L, producerStartTimeMs(mappedTimeMs = 150_000L, skipInitialization = true))
        assertEquals(0L, producerStartTimeMs(mappedTimeMs = 5_000L, skipInitialization = true))
    }
}
