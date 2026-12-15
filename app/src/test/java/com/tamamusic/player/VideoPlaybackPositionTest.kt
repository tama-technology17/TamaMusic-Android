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
            "sumber=sabr token=ada mv=- playerErr=- loadErr=- prodErr=- mvFail=-",
            buildVideoDiagnosticsSummary(
                kind = "sabr",
                poTokenPresent = true,
                counterpartState = null,
                playerErrorCode = null,
                loadErrorClass = null,
                producerFailureClass = null,
                musicVideoFailureClass = null,
            ),
        )
        assertEquals(
            "sumber=mv-sabr token=tidak mv=http:403 playerErr=2002 loadErr=IOException prodErr=SabrProtocolException mvFail=StreamPlaybackException",
            buildVideoDiagnosticsSummary(
                kind = "mv-sabr",
                poTokenPresent = false,
                counterpartState = "http:403",
                playerErrorCode = 2002,
                loadErrorClass = "IOException",
                producerFailureClass = "SabrProtocolException",
                musicVideoFailureClass = "StreamPlaybackException",
            ),
        )
        assertEquals(
            "sumber=- token=- mv=- playerErr=- loadErr=- prodErr=- mvFail=-",
            buildVideoDiagnosticsSummary(
                kind = null,
                poTokenPresent = null,
                counterpartState = null,
                playerErrorCode = null,
                loadErrorClass = null,
                producerFailureClass = null,
                musicVideoFailureClass = null,
            ),
        )
    }
}
