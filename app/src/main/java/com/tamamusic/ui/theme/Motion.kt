package com.tamamusic.ui.theme

import androidx.compose.animation.core.CubicBezierEasing

/** Motion vocabulary for the editorial UI. Slow enough to feel premium,
 *  short enough that navigation never waits for an animation. */
object TamaMotion {
    const val quick = 160
    const val standard = 260
    const val emphasized = 420
    const val long = 620

    val enter = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    val exit = CubicBezierEasing(0.4f, 0f, 1f, 1f)
    val smooth = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
}
