package com.tamamusic.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoModeStatusTest {

    @Test
    fun offWhenVideoModeIsDisabled() {
        assertEquals(VideoModeStatus.OFF, videoModeStatus(enabled = false, videoWidth = 0, notice = null))
    }

    @Test
    fun enabledWithoutSizeIsPreparing() {
        assertEquals(VideoModeStatus.PREPARING, videoModeStatus(enabled = true, videoWidth = 0, notice = null))
    }

    @Test
    fun positiveWidthMeansReady() {
        assertEquals(VideoModeStatus.READY, videoModeStatus(enabled = true, videoWidth = 1280, notice = null))
    }

    @Test
    fun fallbackNoticeWinsOverPreparingAndReady() {
        assertEquals(
            VideoModeStatus.UNAVAILABLE,
            videoModeStatus(enabled = true, videoWidth = 0, notice = "Video tidak tersedia."),
        )
        assertEquals(
            VideoModeStatus.UNAVAILABLE,
            videoModeStatus(enabled = true, videoWidth = 1280, notice = "Video tidak tersedia."),
        )
    }
}
