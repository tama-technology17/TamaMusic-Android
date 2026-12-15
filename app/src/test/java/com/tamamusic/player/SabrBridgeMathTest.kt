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

    @Test
    fun producerTimeAdvancesToChunkEndAndNeverRegresses() {
        assertEquals(12_000L, nextProducerTimeMs(0L, chunkStartMs = 10_000L, chunkDurationMs = 2_000L))
        assertEquals(12_000L, nextProducerTimeMs(12_000L, chunkStartMs = 10_000L, chunkDurationMs = 2_000L))
        assertEquals(12_000L, nextProducerTimeMs(12_000L, chunkStartMs = 11_000L, chunkDurationMs = null))
        assertEquals(12_000L, nextProducerTimeMs(12_000L, chunkStartMs = null, chunkDurationMs = 5_000L))
    }
}
