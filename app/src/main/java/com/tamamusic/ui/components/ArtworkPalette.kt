package com.tamamusic.ui.components

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.tamamusic.TamaMusicApplication
import com.tamamusic.ui.theme.Ink
import com.tamamusic.util.ArtworkUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Extracts a vivid dominant colour from album artwork by sampling a tiny
 * decoded thumbnail. Runs off the main thread once per artwork URL and returns
 * [Ink] until a colour is available.
 */
@Composable
fun rememberArtworkColor(url: String?, sizePx: Int = 40): Color {
    val context = LocalContext.current
    val trackCacheStore = remember(context) {
        (context.applicationContext as? TamaMusicApplication)?.container?.trackCacheStore
    }
    // Colours survive process death in the track cache, so returning songs
    // tint instantly instead of re-decoding a thumbnail first.
    val remembered = remember(url, trackCacheStore) {
        trackCacheStore?.dominantColorFor(url)?.let { Color(it) }
    }
    val state by produceState(initialValue = remembered ?: Ink, key1 = url, key2 = sizePx) {
        if (url.isNullOrBlank()) {
            value = Ink
            return@produceState
        }
        trackCacheStore?.dominantColorFor(url)?.let { argb ->
            value = Color(argb)
            return@produceState
        }
        val sampled = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(ArtworkUrl.sized(url, 128))
                    .size(sizePx, sizePx)
                    .build()
                val result = context.imageLoader.execute(request)
                val image = (result as? SuccessResult)?.image as? BitmapImage
                image?.bitmap?.let(::dominantColor)
            }.getOrNull()
        }
        if (sampled != null) {
            value = sampled
            trackCacheStore?.rememberDominantColor(url, sampled.toArgb())
        }
    }
    return state
}

private fun dominantColor(source: Bitmap): Color? {
    val bitmap = runCatching {
        if (source.config == Bitmap.Config.HARDWARE) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            source
        }
    }.getOrNull() ?: return null
    val width = bitmap.width.coerceAtMost(64)
    val height = bitmap.height.coerceAtMost(64)
    if (width <= 0 || height <= 0) return null
    val scaled = if (bitmap.width != width || bitmap.height != height) {
        Bitmap.createScaledBitmap(bitmap, width, height, false)
    } else {
        bitmap
    }
    var weightSum = 0.0
    var red = 0.0
    var green = 0.0
    var blue = 0.0
    val hsv = FloatArray(3)
    for (y in 0 until scaled.height) {
        for (x in 0 until scaled.width) {
            val pixel = scaled.getPixel(x, y)
            val alpha = android.graphics.Color.alpha(pixel) / 255f
            if (alpha < 0.5f) continue
            android.graphics.Color.colorToHSV(pixel, hsv)
            val saturation = hsv[1]
            val brightness = hsv[2]
            // Favour colourful, mid-bright pixels; near-black/grey backgrounds
            // should not wash the tint out.
            val weight = (0.18f + saturation * 0.82f) *
                (0.25f + brightness * 0.75f) * alpha
            weightSum += weight
            red += android.graphics.Color.red(pixel) * weight
            green += android.graphics.Color.green(pixel) * weight
            blue += android.graphics.Color.blue(pixel) * weight
        }
    }
    if (scaled !== bitmap) scaled.recycle()
    if (weightSum <= 0.0001) return null
    return Color(
        red = (red / weightSum / 255.0).toFloat().coerceIn(0f, 1f),
        green = (green / weightSum / 255.0).toFloat().coerceIn(0f, 1f),
        blue = (blue / weightSum / 255.0).toFloat().coerceIn(0f, 1f),
    )
}
