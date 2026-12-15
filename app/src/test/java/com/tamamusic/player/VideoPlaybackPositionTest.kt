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

    @Test
    fun diagnosticsSummaryShowsKindTokenAndErrors() {
        assertEquals(
            "sumber=sabr token=ada playerErr=- loadErr=- prodErr=-",
            buildVideoDiagnosticsSummary(
                kind = "sabr",
                poTokenPresent = true,
                playerErrorCode = null,
                loadErrorClass = null,
                producerFailureClass = null,
            ),
        )
        assertEquals(
            "sumber=sabr token=tidak playerErr=2002 loadErr=IOException prodErr=SabrProtocolException",
            buildVideoDiagnosticsSummary(
                kind = "sabr",
                poTokenPresent = false,
                playerErrorCode = 2002,
                loadErrorClass = "IOException",
                producerFailureClass = "SabrProtocolException",
            ),
        )
        assertEquals(
            "sumber=- token=- playerErr=- loadErr=- prodErr=-",
            buildVideoDiagnosticsSummary(
                kind = null,
                poTokenPresent = null,
                playerErrorCode = null,
                loadErrorClass = null,
                producerFailureClass = null,
            ),
        )
    }
}
