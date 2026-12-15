package com.tamamusic

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.tamamusic.di.AppContainer
import okio.Path.Companion.toOkioPath

class TamaMusicApplication : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory())
            }
            // Explicit budgets: Coil's defaults are silent, so size the caches
            // deliberately (25% of the memory-cache allowance, 250 MB on disk).
            .memoryCache(
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build(),
            )
            .diskCache(
                DiskCache.Builder()
                    .directory(cacheDir.resolve(IMAGE_CACHE_DIR).toOkioPath())
                    .maxSizeBytes(IMAGE_DISK_CACHE_BYTES)
                    .build(),
            )
            .crossfade(true)
            .build()

    companion object {
        const val IMAGE_CACHE_DIR = "coil_image_cache"
        const val IMAGE_DISK_CACHE_BYTES = 250L * 1024L * 1024L
    }
}
