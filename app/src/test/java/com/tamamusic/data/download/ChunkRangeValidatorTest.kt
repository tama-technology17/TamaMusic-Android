package com.tamamusic.data.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ChunkRangeValidatorTest {
    @Test
    fun acceptsContiguousChunksAndComputesSize() {
        val validator = ChunkRangeValidator(expectedBytes = 2_000, expectedDurationMs = 5_000)
        validator.accept(0, 1_200, 1_200, 0, 3_000)
        validator.accept(1_200, 2_000, 800, 3_000, 2_000)
        validator.finish()
        assertEquals(2_000, validator.writtenBytes)
    }

    @Test
    fun rejectsGapBetweenChunks() {
        val validator = ChunkRangeValidator(2_000, 5_000)
        validator.accept(0, 1_200, 1_200, 0, 3_000)
        assertThrows(IncompleteDownloadException::class.java) {
            validator.accept(1_600, 2_000, 400, 3_000, 2_000)
        }
    }

    @Test
    fun rejectsChunkWhoseDataSizeMismatchesRange() {
        val validator = ChunkRangeValidator(null, null)
        assertThrows(IncompleteDownloadException::class.java) {
            validator.accept(0, 1_200, 1_000, 0, 1_000)
        }
    }

    @Test
    fun rejectsChunksBeyondExpectedLength() {
        val validator = ChunkRangeValidator(1_000, null)
        assertThrows(IncompleteDownloadException::class.java) {
            validator.accept(0, 2_000, 2_000, null, null)
        }
    }

    @Test
    fun finishRejectsShortDownload() {
        val validator = ChunkRangeValidator(2_000, null)
        validator.accept(0, 1_200, 1_200, null, null)
        assertThrows(IncompleteDownloadException::class.java) { validator.finish() }
    }

    @Test
    fun finishRejectsDurationMismatch() {
        val validator = ChunkRangeValidator(2_000, 300_000)
        validator.accept(0, 2_000, 2_000, 0, 2_000)
        assertThrows(IncompleteDownloadException::class.java) { validator.finish() }
    }

    @Test
    fun finishAcceptsUnknownDuration() {
        val validator = ChunkRangeValidator(null, null)
        validator.accept(0, 2_000, 2_000, null, null)
        validator.finish()
    }
}
