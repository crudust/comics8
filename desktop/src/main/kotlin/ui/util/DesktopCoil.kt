package com.comics8.desktop.ui.util

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import com.comics8.core.network.ImageFallbacks
import com.comics8.core.source.SourceRegistry
import com.comics8.core.source.local.CoverThumbCache
import com.comics8.shared.image.ReaderCropRectCache
import com.comics8.shared.image.SkiaAvifCoilDecoder
import com.comics8.shared.image.SkiaReaderTileDecoder
import com.comics8.shared.image.SkiaThumbEncoder
import com.comics8.shared.image.buildComicsImageLoader
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object DesktopCoil {
    private const val MEMORY_MAX_BYTES = 320L * 1024L * 1024L
    private const val DISK_CACHE_MAX_BYTES = 400L * 1024L * 1024L
    private val cacheRoot = File(System.getProperty("user.home"), ".comics8/cache")
    private val singletonRegistered = AtomicBoolean(false)

    val coverThumbs = CoverThumbCache(
        File(System.getProperty("user.home"), ".comics8/thumbs"),
        SkiaThumbEncoder,
        maxSizeBytes = 300L * 1024L * 1024L,
        targetSizeBytes = 240L * 1024L * 1024L,
    )

    val memoryCache: MemoryCache = MemoryCache.Builder()
        .maxSizeBytes(MEMORY_MAX_BYTES)
        .build()

    @Volatile
    private var defaultHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var registry: SourceRegistry? = null

    @Volatile
    var imageLoader: ImageLoader = createImageLoader(
        httpClient = defaultHttpClient,
        registry = SourceRegistry(),
    )
        private set

    fun createImageLoader(
        httpClient: OkHttpClient,
        registry: SourceRegistry,
        readerCacheDir: File = File(cacheRoot, "network_reader"),
        diskCacheDir: File = File(cacheRoot, "coil"),
        diskCacheMaxBytes: Long = DISK_CACHE_MAX_BYTES,
        memoryCache: MemoryCache = this.memoryCache,
        coverThumbs: CoverThumbCache = this.coverThumbs,
    ): ImageLoader =
        buildComicsImageLoader(
            context = PlatformContext.INSTANCE,
            httpClient = httpClient,
            coverThumbs = coverThumbs,
            readerCacheDir = readerCacheDir,
            diskCacheDir = diskCacheDir,
            diskCacheMaxBytes = diskCacheMaxBytes,
            memoryCache = memoryCache,
            fallbacksProvider = { url -> ImageFallbacks.forUrl(url, registry) },
            extraComponents = {
                add(SkiaReaderTileDecoder.Factory())
                add(SkiaAvifCoilDecoder.Factory())
            },
        )

    fun configure(httpClient: OkHttpClient, registry: SourceRegistry) {
        this.defaultHttpClient = httpClient
        this.registry = registry
        val previous = this.imageLoader
        this.imageLoader = createImageLoader(httpClient = httpClient, registry = registry)
        if (singletonRegistered.compareAndSet(false, true)) {
            SingletonImageLoader.setSafe { this.imageLoader }
        } else {
            previous.shutdown()
        }
    }

    fun clearMemory() {
        memoryCache.clear()
        ReaderCropRectCache.clear()
    }

    fun trimMemory() {
        memoryCache.trimToSize(memoryCache.maxSize / 4)
    }

    fun clearFailures() {
        coverThumbs.clearFailures()
    }

    fun cancelPendingPreviews() = Unit

    fun close() {
        memoryCache.clear()
        ReaderCropRectCache.clear()
        imageLoader.shutdown()
    }
}
