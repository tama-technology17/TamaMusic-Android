package com.tamamusic.data.image

/** Recognizes text in an image URI and returns coordinate-tagged lines. */
interface ImageTextRecognizer {
    suspend fun recognize(imageUri: String): OcrPage

    /** Releases native ML Kit resources. Safe to call more than once. */
    fun close() {}
}
