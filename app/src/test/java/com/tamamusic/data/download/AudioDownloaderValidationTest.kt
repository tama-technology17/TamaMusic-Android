package com.tamamusic.data.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * The direct-download gate: nothing is saved unless its size can be proven.
 * A dropped connection must fail here, before the file can be renamed.
 */
class AudioDownloaderValidationTest {

    @Test
    fun completeBodyPasses() {
        validateDirectResult(written = 2_048L, expected = 2_048L)
    }

    @Test
    fun shortBodyIsRejected() {
        val error = assertThrows(IncompleteDownloadException::class.java) {
            validateDirectResult(written = 1_500L, expected = 2_048L)
        }
        assertEquals("Unduhan berhenti sebelum lagu selesai.", error.message)
    }

    @Test
    fun extraBytesAreRejected() {
        assertThrows(IncompleteDownloadException::class.java) {
            validateDirectResult(written = 3_000L, expected = 2_048L)
        }
    }

    @Test
    fun unknownLengthIsRejectedInsteadOfGuessed() {
        val error = assertThrows(IncompleteDownloadException::class.java) {
            validateDirectResult(written = 2_048L, expected = null)
        }
        assertEquals("Tidak bisa memastikan unduhan lengkap.", error.message)
    }

    @Test
    fun bodyBelowTheMinimumIsRejectedEvenWhenItMatches() {
        assertThrows(IncompleteDownloadException::class.java) {
            validateDirectResult(written = 512L, expected = 512L)
        }
        assertThrows(IncompleteDownloadException::class.java) {
            validateDirectResult(written = 0L, expected = 0L)
        }
    }

    @Test
    fun minimumSizedBodyPasses() {
        validateDirectResult(written = 1_024L, expected = 1_024L)
    }
}
