package com.tamamusic.ui.player.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AmllLineEffectsTest {

    private fun effects(
        distance: Int,
        isActive: Boolean = false,
        isSynced: Boolean = true,
        apiLevel: Int = 34,
        isLowRam: Boolean = false,
        reduceMotion: Boolean = false,
    ) = amllEffectsFor(distance, isActive, isSynced, apiLevel, isLowRam, reduceMotion)

    @Test
    fun activeLineIsFullStrengthWithGlow() {
        val fx = effects(distance = 0, isActive = true)
        assertEquals(1f, fx.alpha, 0.001f)
        assertEquals(1f, fx.scale, 0.001f)
        assertEquals(0f, fx.blurRadiusDp, 0.001f)
        assertTrue(fx.glow)
    }

    @Test
    fun glowIsDisabledOnLowRamAndReduceMotion() {
        assertFalse(effects(0, isActive = true, isLowRam = true).glow)
        assertFalse(effects(0, isActive = true, reduceMotion = true).glow)
    }

    @Test
    fun alphaAndScaleDecreaseMonotonicallyWithDistance() {
        val alphas = (1..6).map { effects(it).alpha }
        // Strictly decreasing through distance 4, then deliberately capped.
        assertTrue(alphas.zipWithNext().all { (a, b) -> a >= b })
        assertTrue(alphas[0] > alphas[1] && alphas[1] > alphas[2] && alphas[2] > alphas[3])
        val scales = (1..6).map { effects(it).scale }
        assertTrue(scales.zipWithNext().all { (a, b) -> a >= b })
    }

    @Test
    fun blurRequiresApi31AndNonLowRam() {
        assertEquals(2f, effects(2, apiLevel = 31).blurRadiusDp, 0.001f)
        assertEquals(0f, effects(2, apiLevel = 30).blurRadiusDp, 0.001f)
        assertEquals(0f, effects(4, apiLevel = 26).blurRadiusDp, 0.001f)
        assertEquals(0f, effects(4, apiLevel = 34, isLowRam = true).blurRadiusDp, 0.001f)
        assertEquals(MAX_BLUR_DP, effects(9, apiLevel = 34).blurRadiusDp, 0.001f)
    }

    @Test
    fun immediateNeighbourStaysSharp() {
        val fx = effects(1)
        assertEquals(0.74f, fx.alpha, 0.001f)
        assertEquals(0f, fx.blurRadiusDp, 0.001f)
        assertFalse(fx.glow)
    }

    @Test
    fun unsyncedLinesRenderUniformly() {
        val fx = effects(5, isSynced = false)
        assertEquals(0.9f, fx.alpha, 0.001f)
        assertEquals(1f, fx.scale, 0.001f)
        assertEquals(0f, fx.blurRadiusDp, 0.001f)
    }

    @Test
    fun wordProgressFollowsTheWindow() {
        assertEquals(0f, amllWordProgress(900L, 1_000, 3_000, reduceMotion = false), 0.001f)
        assertEquals(0.5f, amllWordProgress(2_000L, 1_000, 3_000, reduceMotion = false), 0.001f)
        assertEquals(1f, amllWordProgress(3_000L, 1_000, 3_000, reduceMotion = false), 0.001f)
        assertEquals(1f, amllWordProgress(9_999L, 1_000, 3_000, reduceMotion = false), 0.001f)
    }

    @Test
    fun wordProgressSnapsWithReduceMotion() {
        assertEquals(0f, amllWordProgress(2_999L, 1_000, 3_000, reduceMotion = true), 0.001f)
        assertEquals(1f, amllWordProgress(3_000L, 1_000, 3_000, reduceMotion = true), 0.001f)
    }

    @Test
    fun maskEndExtendsPastProgressButClampsAtOne() {
        assertEquals(0f, amllMaskEndFraction(0f, SOFT_EDGE_FRACTION), 0.001f)
        assertEquals(
            0.5f + SOFT_EDGE_FRACTION,
            amllMaskEndFraction(0.5f, SOFT_EDGE_FRACTION),
            0.001f,
        )
        assertEquals(1f, amllMaskEndFraction(0.99f, SOFT_EDGE_FRACTION), 0.001f)
    }

    @Test
    fun focusAnchorIsAboutOneThirdDown() {
        assertEquals(340, amllFocusAnchorOffsetPx(1_000))
        assertEquals(0, amllFocusAnchorOffsetPx(0))
    }
}
