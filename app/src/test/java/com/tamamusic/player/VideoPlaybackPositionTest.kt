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
    fun diagnosticsSummaryShowsKindTokenAndErrors() {
        assertEquals(
            "sumber=sabr token=ada mv=- type=- map=- durDiff=- playerErr=- loadErr=- prodErr=- mvFail=- wr=- heur=-",
            buildVideoDiagnosticsSummary(
                kind = "sabr",
                poTokenPresent = true,
                counterpartState = null,
                targetType = null,
                mapKind = null,
                durationDiffMs = null,
                playerErrorCode = null,
                loadErrorClass = null,
                producerFailureClass = null,
                musicVideoFailureClass = null,
            ),
        )
        assertEquals(
            "sumber=mv-sabr token=tidak mv=http:403 type=OMV map=identity durDiff=1s playerErr=2002 loadErr=IOException prodErr=SabrProtocolException mvFail=StreamPlaybackException wr=- heur=-",
            buildVideoDiagnosticsSummary(
                kind = "mv-sabr",
                poTokenPresent = false,
                counterpartState = "http:403",
                targetType = "OMV",
                mapKind = "identity",
                durationDiffMs = 1500L,
                playerErrorCode = 2002,
                loadErrorClass = "IOException",
                producerFailureClass = "SabrProtocolException",
                musicVideoFailureClass = "StreamPlaybackException",
            ),
        )
    }

    @Test
    fun holderCoercesNegativePositionsToZero() {
        val holder = SabrPlaybackPosition()

        holder.update(-500L)

        assertEquals(0L, holder.positionMs)
    }

}
