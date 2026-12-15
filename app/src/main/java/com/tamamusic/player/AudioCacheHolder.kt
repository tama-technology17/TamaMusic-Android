package com.tamamusic.player

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.tamamusic.data.local.AudioCacheSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Owns the on-disk audio [SimpleCache] shared by every playback open.
 *
 * Only progressive (Direct) streams are byte-cached: they are addressed by
 * byte offset, which is exactly how [SimpleCache] stores ranges. SABR streams
 * are addressed by playback time with an approximate byte mapping, so they
 * deliberately bypass this cache (see `ResolvedStream.Sabr`).
 *
 * Cache keys are the video id, never the signed URL, so URL rotation does not
 * invalidate already-downloaded bytes.
 */
@UnstableApi
class AudioCacheHolder(context: Context) {

    private val appContext = context.applicationContext

    @Volatile
    var enabled: Boolean = true
        private set

    @Volatile
    private var configuredMaxBytes: Long = AudioCacheSize.MB_256.bytes

    @Volatile
    private var createdMaxBytes: Long = AudioCacheSize.MB_256.bytes

    // Created lazily on the first playback open (a loader thread) so process
    // start never pays SimpleCache's index load on the main thread.
    @Volatile
    private var cacheInstance: SimpleCache? = null
    private val cacheLock = Any()

    private fun cache(): SimpleCache {
        cacheInstance?.let { return it }
        synchronized(cacheLock) {
            cacheInstance?.let { return it }
            val created = createCache(configuredMaxBytes)
            createdMaxBytes = configuredMaxBytes
            cacheInstance = created
            return created
        }
    }

    /** Takes effect for the next playback open. */
    fun applyEnabled(value: Boolean) {
        enabled = value
    }

    /**
     * Records the new bound. The running cache is recreated immediately only
     * while it is still empty (app start); otherwise the new size applies from
     * the next process start, which the Settings UI tells the user.
     */
    fun applyMaxBytes(bytes: Long) {
        val target = AudioCacheSize.fromBytes(bytes).bytes
        configuredMaxBytes = target
        if (target == createdMaxBytes && cacheInstance != null) return
        synchronized(cacheLock) {
            val current = cacheInstance ?: return@synchronized
            if (target == createdMaxBytes) return@synchronized
            if (current.cacheSpace == 0L) {
                runCatching { current.release() }
                cacheInstance = null
                createdMaxBytes = target
            }
        }
    }

    fun configuredMaxBytes(): Long = configuredMaxBytes

    fun cacheSpaceBytes(): Long =
        cacheInstance?.let { runCatching { it.cacheSpace }.getOrDefault(0L) } ?: 0L

    fun wrapDataSource(videoId: String, upstream: DataSource.Factory): DataSource.Factory {
        if (!enabled) return upstream
        // A broken cache directory must never brick playback: fall back to
        // the uncached upstream instead of failing every open.
        val cache = runCatching { cache() }.getOrNull() ?: return upstream
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheKeyFactory(VideoIdCacheKeyFactory(videoId))
            .setFlags(CacheDataSource.FLAG_BLOCK_ON_CACHE or CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    suspend fun clear() {
        val current = cacheInstance ?: return
        withContext(Dispatchers.IO) {
            runCatching {
                current.keys.toList().forEach { key ->
                    runCatching { current.removeResource(key) }
                }
            }
        }
    }

    private fun createCache(maxBytes: Long): SimpleCache {
        val dir = File(appContext.cacheDir, CACHE_DIR_NAME)
        dir.mkdirs()
        return SimpleCache(dir, LeastRecentlyUsedCacheEvictor(maxBytes))
    }

    private companion object {
        const val CACHE_DIR_NAME = "audio_cache"
    }
}

/** Cache identity is the stable video id, independent of signed URL churn. */
@UnstableApi
class VideoIdCacheKeyFactory(private val videoId: String) : CacheKeyFactory {
    override fun buildCacheKey(dataSpec: DataSpec): String = videoId
}
