package com.tamamusic.data.remote

import com.metrolist.innertubex.extraction.ExtractedStream
import com.tamamusic.domain.model.ResolvedStream
import com.tamamusic.domain.model.StreamPlaybackException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class StreamProviderVideoTest {

    private fun audioStream(): ResolvedStream.Direct = ResolvedStream.Direct(
        url = "https://example.invalid/audio",
        headers = emptyMap(),
        contentLengthBytes = 1024L,
        durationMs = 60_000L,
        mimeType = "audio/mp4",
    )

    private fun videoStream(): ResolvedStream.Direct = ResolvedStream.Direct(
        url = "https://example.invalid/video",
        headers = emptyMap(),
        contentLengthBytes = 2048L,
        durationMs = 60_000L,
        mimeType = "video/mp4",
    )

    private fun extractedStream(
        audioUrl: String,
        videoUrl: String?,
        videoContentLengthBytes: Long? = null,
        videoMimeType: String? = null,
    ): ExtractedStream = ExtractedStream(
        videoId = "video-1",
        audioUrl = audioUrl,
        headers = emptyMap(),
        loudnessDb = null,
        expiresAt = null,
        contentLengthBytes = 1024L,
        itag = 251,
        mimeType = "audio/webm",
        codecs = null,
        bitrate = null,
        sampleRate = null,
        clientName = "WEB_REMIX",
        profileId = "test",
        requireBoundedRange = false,
        rangeChunkSizeBytes = 0L,
        videoUrl = videoUrl,
        videoContentLengthBytes = videoContentLengthBytes,
        videoMimeType = videoMimeType,
    )

    @Test
    fun videoRequestsUseTheirOwnUrlAndCacheEntry() = runBlocking {
        val calls = AtomicInteger(0)
        val provider = InnerTubeStreamProvider(
            client = null,
            extractorOverride = { _, wantVideo ->
                calls.incrementAndGet()
                val stream = if (wantVideo) videoStream() else audioStream()
                stream to (System.currentTimeMillis() + 60_000L)
            },
        )

        val video = provider.resolve("video-1", wantVideo = true)
        val audio = provider.resolve("video-1", wantVideo = false)

        assertEquals("https://example.invalid/video", (video as ResolvedStream.Direct).url)
        assertEquals("https://example.invalid/audio", (audio as ResolvedStream.Direct).url)
        assertEquals(2, calls.get())
        assertEquals(2, provider.cachedEntryCount())
    }

    @Test
    fun videoExtractionWithoutVideoFieldsNeverFallsBackToAudio() {
        val extracted = extractedStream(audioUrl = "https://example.invalid/audio", videoUrl = null)

        val error = runCatching { extracted.toResolvedStream(wantVideo = true) }.exceptionOrNull()

        assertTrue(error is StreamPlaybackException)
    }

    @Test
    fun videoExtractionKeepsVideoMetadata() {
        val extracted = extractedStream(
            audioUrl = "https://example.invalid/audio",
            videoUrl = "https://example.invalid/video",
            videoContentLengthBytes = 4096L,
            videoMimeType = "video/webm",
        )

        val resolved = extracted.toResolvedStream(wantVideo = true) as ResolvedStream.Direct

        assertEquals("https://example.invalid/video", resolved.url)
        assertEquals(4096L, resolved.contentLengthBytes)
        assertEquals("video/webm", resolved.mimeType)
    }

    @Test
    fun audioExtractionStillUsesAudioUrl() {
        val extracted = extractedStream(audioUrl = "https://example.invalid/audio", videoUrl = "https://example.invalid/video")

        val resolved = extracted.toResolvedStream(wantVideo = false) as ResolvedStream.Direct

        assertEquals("https://example.invalid/audio", resolved.url)
    }
}
