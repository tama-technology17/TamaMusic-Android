package com.tamamusic.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoModeStatusTest {

    @Test
    fun offWhenVideoModeIsDisabled() {
        assertEquals(
            VideoModeStatus.OFF,
            videoModeStatus(enabled = false, firstFrameRendered = false, notice = null),
        )
    }

    @Test
    fun enabledWithoutFirstFrameIsPreparing() {
        assertEquals(
            VideoModeStatus.PREPARING,
            videoModeStatus(enabled = true, firstFrameRendered = false, notice = null),
        )
    }

    @Test
    fun firstFrameMeansReady() {
        assertEquals(
            VideoModeStatus.READY,
            videoModeStatus(enabled = true, firstFrameRendered = true, notice = null),
        )
    }

    @Test
    fun fallbackNoticeWinsOverPreparingAndReady() {
        assertEquals(
            VideoModeStatus.UNAVAILABLE,
            videoModeStatus(enabled = true, firstFrameRendered = false, notice = "Video tidak tersedia."),
        )
        assertEquals(
            VideoModeStatus.UNAVAILABLE,
            videoModeStatus(enabled = true, firstFrameRendered = true, notice = "Video tidak tersedia."),
        )
    }
}
