package com.tamamusic.data.remote

import com.tamamusic.domain.model.ResolvedStream
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class StreamProviderCacheTest {

    private fun directStream(): ResolvedStream.Direct = ResolvedStream.Direct(
        url = "https://example.invalid/audio",
        headers = emptyMap(),
        contentLengthBytes = 1024L,
        durationMs = 60_000L,
        mimeType = "audio/mp4",
    )

    @Test
    fun concurrentResolvesForSameVideoShareOneExtraction() = runBlocking {
        val calls = AtomicInteger(0)
        val provider = InnerTubeStreamProvider(
            client = null,
            extractorOverride = { _, _ ->
                calls.incrementAndGet()
                delay(120L)
                directStream() to (System.currentTimeMillis() + 60_000L)
            },
        )

        val results = (1..6).map { async { provider.resolve("video-1") } }.awaitAll()

        assertEquals(1, calls.get())
        assertTrue(results.all { it === results.first() })
        assertEquals(1, provider.cachedEntryCount())
    }

    @Test
    fun differentVideosResolveIndependently() = runBlocking {
        val calls = AtomicInteger(0)
        val provider = InnerTubeStreamProvider(
            client = null,
            extractorOverride = { _, _ ->
                calls.incrementAndGet()
                directStream() to (System.currentTimeMillis() + 60_000L)
            },
        )

        provider.resolve("video-a")
        provider.resolve("video-b")
        provider.resolve("video-a")

        assertEquals(2, calls.get())
    }

    @Test
    fun expiredEntriesAreReResolved() = runBlocking {
        val calls = AtomicInteger(0)
        val provider = InnerTubeStreamProvider(
            client = null,
            extractorOverride = { _, _ ->
                val attempt = calls.incrementAndGet()
                // First extraction is already expired; the second is fresh.
                val refreshAfter = if (attempt == 1) {
                    System.currentTimeMillis() - 1L
                } else {
                    System.currentTimeMillis() + 60_000L
                }
                directStream() to refreshAfter
            },
        )

        provider.resolve("video-1")
        provider.resolve("video-1")
        provider.resolve("video-1")

        assertEquals(2, calls.get())
    }

    @Test
    fun cacheIsBoundedToMaxEntries() = runBlocking {
        val provider = InnerTubeStreamProvider(
            client = null,
            extractorOverride = { _, _ ->
                directStream() to (System.currentTimeMillis() + 60_000L)
            },
        )

        repeat(InnerTubeStreamProvider.MAX_CACHE_ENTRIES + 8) { index ->
            provider.resolve("video-$index")
        }

        assertEquals(InnerTubeStreamProvider.MAX_CACHE_ENTRIES, provider.cachedEntryCount())
    }

    @Test
    fun prefetchWarmsCache() = runBlocking {
        val calls = AtomicInteger(0)
        val provider = InnerTubeStreamProvider(
            client = null,
            extractorOverride = { _, _ ->
                calls.incrementAndGet()
                directStream() to (System.currentTimeMillis() + 60_000L)
            },
        )

        provider.prefetch("video-9")
        delay(300L)

        assertEquals(1, calls.get())
        assertEquals(1, provider.cachedEntryCount())

        provider.resolve("video-9")
        assertEquals(1, calls.get())
    }
}
