package com.comics8.desktop.ui.util

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import com.comics8.core.image.AvifDecoder
import com.comics8.core.image.ImageCacheConfig
import com.comics8.core.network.ImageFallbacks
import com.comics8.core.source.SourceRegistry
import com.comics8.core.source.local.CoverThumbCache
import com.comics8.shared.image.ReaderCropRectCache
import com.comics8.shared.image.SkiaAvifCoilDecoder
import com.comics8.shared.image.SkiaReaderTileDecoder
import com.comics8.shared.image.SkiaThumbEncoder
import com.comics8.shared.image.SkiaTileSourceCache
import com.comics8.shared.image.buildComicsImageLoader
import okhttp3.OkHttpClient
import org.jetbrains.skia.Graphics
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

object DesktopCoil {
    private const val SKIKO_GPU_CACHE_LIMIT_KEY = "skiko.gpu.resourceCacheLimit"

    private val cacheRoot = File(System.getProperty("user.home"), ".comics8/cache")
    private val singletonRegistered = AtomicBoolean(false)

    val coverThumbs = CoverThumbCache(
        File(System.getProperty("user.home"), ".comics8/thumbs"),
        SkiaThumbEncoder,
        maxSizeBytes = ImageCacheConfig.THUMBNAIL_DISK_CACHE_MAX_BYTES,
        targetSizeBytes = ImageCacheConfig.THUMBNAIL_DISK_CACHE_TARGET_BYTES,
    )

    val memoryCache: MemoryCache = MemoryCache.Builder()
        .maxSizeBytes(ImageCacheConfig.DESKTOP_MEMORY_CACHE_MAX_BYTES)
        .weakReferencesEnabled(false)
        .build()

    @Volatile
    private var imageLoader: ImageLoader? = null

    /**
     * Applies default Skia GPU and CPU resource cache caps when not already overridden by JVM
     * launch arguments. Must be invoked before Compose initializes Skiko so
     * `skiko.gpu.resourceCacheLimit` takes effect.
     */
    fun configureSkiaMemoryLimits() {
        if (System.getProperty(SKIKO_GPU_CACHE_LIMIT_KEY).isNullOrBlank()) {
            System.setProperty(
                SKIKO_GPU_CACHE_LIMIT_KEY,
                ImageCacheConfig.DESKTOP_SKIA_GPU_RESOURCE_CACHE_LIMIT_PROP,
            )
        }
        runCatching {
            Graphics.resourceCacheTotalLimit = ImageCacheConfig.DESKTOP_SKIA_CPU_RESOURCE_CACHE_MAX_BYTES
        }
    }

    fun createImageLoader(
        httpClient: OkHttpClient,
        registry: SourceRegistry,
        readerCacheDir: File = File(cacheRoot, "network_reader"),
        diskCacheDir: File = File(cacheRoot, "coil"),
        diskCacheMaxBytes: Long = ImageCacheConfig.THUMBNAIL_DISK_CACHE_MAX_BYTES,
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
        val previous = this.imageLoader
        val next = createImageLoader(httpClient = httpClient, registry = registry)
        this.imageLoader = next
        AvifDecoder.onMemoryPressure = ::relieveMemoryPressure
        if (singletonRegistered.compareAndSet(false, true)) {
            SingletonImageLoader.setSafe { this.imageLoader ?: next }
        }
        previous?.shutdown()
    }

    fun relieveMemoryPressure() {
        SkiaTileSourceCache.clear()
        memoryCache.trimToSize(memoryCache.maxSize / ImageCacheConfig.MEMORY_CACHE_TRIM_DIVISOR)
        ReaderCropRectCache.clear()
        runCatching { Graphics.purgeAllCaches() }
        System.gc()
    }

    fun clearMemory() {
        memoryCache.clear()
        ReaderCropRectCache.clear()
        SkiaTileSourceCache.clear()
        runCatching { Graphics.purgeAllCaches() }
    }

    fun trimMemory() {
        memoryCache.trimToSize(memoryCache.maxSize / ImageCacheConfig.MEMORY_CACHE_TRIM_DIVISOR)
        ReaderCropRectCache.clear()
        SkiaTileSourceCache.clear()
        runCatching { Graphics.purgeAllCaches() }
    }

    fun clearFailures() {
        coverThumbs.clearFailures()
    }

    fun close() {
        AvifDecoder.onMemoryPressure = null
        memoryCache.clear()
        ReaderCropRectCache.clear()
        SkiaTileSourceCache.clear()
        runCatching { Graphics.purgeAllCaches() }
        imageLoader?.shutdown()
        imageLoader = null
    }
}
