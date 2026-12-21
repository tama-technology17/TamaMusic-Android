package com.tamamusic.data.image

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * On-device ML Kit text recognition (bundled Latin model). The bitmap is
 * downscaled before OCR so a 12 MP gallery photo does not allocate tens of
 * megabytes on low-RAM devices.
 */
class MlKitImageTextRecognizer(
    private val context: Context,
    private val maxDimensionPx: Int = DEFAULT_MAX_DIMENSION,
) : ImageTextRecognizer {

    private val recognizerLazy = lazy<TextRecognizer> {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    @Volatile
    private var closed = false

    override suspend fun recognize(imageUri: String): OcrPage = withContext(Dispatchers.IO) {
        check(!closed) { "Recognizer sudah ditutup" }
        val bitmap = decodeBitmap(context.contentResolver, Uri.parse(imageUri), maxDimensionPx)
        val input = InputImage.fromBitmap(bitmap, 0)
        var task: Task<Text>? = null
        try {
            val result = suspendCancellableCoroutine<Text> { continuation ->
                val processed = recognizerLazy.value.process(input)
                task = processed
                processed.addOnSuccessListener { text ->
                    if (continuation.isActive) continuation.resume(text)
                }
                processed.addOnFailureListener { error ->
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
                processed.addOnCanceledListener {
                    if (continuation.isActive) continuation.cancel()
                }
            }
            OcrPage(
                width = bitmap.width,
                height = bitmap.height,
                lines = result.toOcrLines(),
            )
        } finally {
            val activeTask = task
            if (activeTask == null || activeTask.isComplete) {
                bitmap.recycle()
            } else {
                // Cancellation can return before ML Kit stops reading pixels;
                // wait for the task so the bitmap is never recycled too early.
                activeTask.addOnCompleteListener { bitmap.recycle() }
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        if (recognizerLazy.isInitialized()) {
            recognizerLazy.value.close()
        }
    }

    companion object {
        private const val DEFAULT_MAX_DIMENSION = 1600

        private fun Text.toOcrLines(): List<OcrLine> = buildList {
            textBlocks.forEach { block ->
                block.lines.forEach { line ->
                    val box = line.boundingBox ?: return@forEach
                    if (line.text.isNotBlank()) {
                        add(
                            OcrLine(
                                text = line.text,
                                left = box.left,
                                top = box.top,
                                right = box.right,
                                bottom = box.bottom,
                            ),
                        )
                    }
                }
            }
        }

        private fun decodeBitmap(
            resolver: ContentResolver,
            uri: Uri,
            maxDimension: Int,
        ): Bitmap {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(resolver, uri)
                return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    // Software allocation is required by ML Kit InputImage.
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val width = info.size.width
                    val height = info.size.height
                    val longest = max(width, height)
                    if (longest > maxDimension && longest > 0) {
                        val scale = maxDimension.toFloat() / longest
                        decoder.setTargetSize(
                            (width * scale).roundToInt().coerceAtLeast(1),
                            (height * scale).roundToInt().coerceAtLeast(1),
                        )
                    }
                }
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            require(bounds.outWidth > 0 && bounds.outHeight > 0) {
                "Gambar tidak bisa dibaca"
            }
            var sample = 1
            val longest = max(bounds.outWidth, bounds.outHeight)
            while (longest / (sample * 2) >= maxDimension) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            } ?: error("Gambar tidak bisa dibaca")

            val rotated = applyExifOrientation(resolver, uri, decoded)
            val scaled = if (max(rotated.width, rotated.height) > maxDimension) {
                val scale = maxDimension.toFloat() / max(rotated.width, rotated.height)
                val width = (rotated.width * scale).roundToInt().coerceAtLeast(1)
                val height = (rotated.height * scale).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(rotated, width, height, true).also { resized ->
                    if (resized !== rotated) rotated.recycle()
                }
            } else {
                rotated
            }
            return scaled
        }

        @Suppress("DEPRECATION")
        private fun applyExifOrientation(
            resolver: ContentResolver,
            uri: Uri,
            bitmap: Bitmap,
        ): Bitmap {
            val orientation = runCatching {
                resolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.postRotate(90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.postRotate(270f)
                    matrix.postScale(-1f, 1f)
                }
                else -> return bitmap
            }
            return Bitmap.createBitmap(
                bitmap,
                0,
                0,
                bitmap.width,
                bitmap.height,
                matrix,
                true,
            ).also { rotated ->
                if (rotated !== bitmap) bitmap.recycle()
            }
        }
    }
}
