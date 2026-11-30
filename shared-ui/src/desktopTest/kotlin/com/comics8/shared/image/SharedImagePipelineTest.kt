package com.comics8.shared.image

import coil3.BitmapImage
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.decode.DataSource
import coil3.fetch.SourceFetchResult
import coil3.memory.MemoryCache
import coil3.request.Options
import coil3.request.CachePolicy
import coil3.request.SuccessResult
import coil3.request.maxBitmapSize
import coil3.size.Size
import coil3.toUri
import com.comics8.core.image.ImageCacheConfig
import com.comics8.core.image.ReaderDecodeSizing
import com.comics8.core.model.ImageTile
import com.comics8.core.source.LocalImageUri
import com.comics8.core.source.local.CoverThumbCache
import com.comics8.core.source.local.ZipImageUri
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

class SharedImagePipelineTest {
    @Test
    fun readerImageSizingCachesDownsampledImageAndDoesNotReuseSmallerThumbnail() = runBlocking {
        val root = createTempDirectory("shared-cache-test").toFile().apply { deleteOnExit() }
        val pngFile = File(root, "page.png")
        val surface = Surface.makeRasterN32Premul(2000, 3000)
        val snapshot = surface.makeImageSnapshot()
        pngFile.writeBytes(snapshot.encodeToData(EncodedImageFormat.PNG, 100)!!.bytes)
        snapshot.close()
        surface.close()

        val loader = buildComicsImageLoader(
            context = PlatformContext.INSTANCE,
            httpClient = OkHttpClient(),
            coverThumbs = CoverThumbCache(File(root, "thumbs"), SkiaThumbEncoder),
            readerCacheDir = File(root, "reader"),
            diskCacheDir = File(root, "disk"),
            diskCacheMaxBytes = 8L * 1024L * 1024L,
            memoryCache = MemoryCache.Builder().maxSizeBytes(32L * 1024L * 1024L).build(),
            fallbacksProvider = { emptyList() },
        )
        try {
            val url = LocalImageUri.fromFile(pngFile)
            val thumbResult = loader.execute(
                coil3.request.ImageRequest.Builder(PlatformContext.INSTANCE)
                    .data(url)
                    .maxBitmapSize(Size(ImageCacheConfig.THUMBNAIL_MAX_EDGE_PX, ImageCacheConfig.THUMBNAIL_MAX_EDGE_PX))
                    .build(),
            ) as SuccessResult
            assertThat(thumbResult.image.height).isEqualTo(ImageCacheConfig.THUMBNAIL_MAX_EDGE_PX)

            val firstReaderResult = loader.execute(
                coil3.request.ImageRequest.Builder(PlatformContext.INSTANCE)
                    .data(url)
                    .readerImageSizing(Size(ReaderDecodeSizing.DEFAULT_SHORT_EDGE_PX, ReaderDecodeSizing.LONG_EDGE_PX))
                    .build(),
            ) as SuccessResult
            assertThat(firstReaderResult.dataSource).isNotEqualTo(DataSource.MEMORY_CACHE)
            assertThat(firstReaderResult.image.shareable).isTrue()
            assertThat(firstReaderResult.image.width).isEqualTo(ReaderDecodeSizing.DEFAULT_SHORT_EDGE_PX)
            assertThat(firstReaderResult.image.height).isEqualTo(2700)

            val cachedReaderResult = loader.execute(
                coil3.request.ImageRequest.Builder(PlatformContext.INSTANCE)
                    .data(url)
                    .readerImageSizing(Size(ReaderDecodeSizing.DEFAULT_SHORT_EDGE_PX, ReaderDecodeSizing.LONG_EDGE_PX))
                    .build(),
            ) as SuccessResult
            assertThat(cachedReaderResult.dataSource).isEqualTo(DataSource.MEMORY_CACHE)
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun skiaReaderTileDecoderSplitsTallImageIntoExpectedSlices() = runBlocking {
        val root = createTempDirectory("shared-tile-test").toFile().apply { deleteOnExit() }
        val pngFile = File(root, "strip.png")
        val surface = Surface.makeRasterN32Premul(100, 1000)
        val snapshot = surface.makeImageSnapshot()
        pngFile.writeBytes(snapshot.encodeToData(EncodedImageFormat.PNG, 100)!!.bytes)
        snapshot.close()
        surface.close()

        val loader = buildComicsImageLoader(
            context = PlatformContext.INSTANCE,
            httpClient = OkHttpClient(),
            coverThumbs = CoverThumbCache(File(root, "thumbs"), SkiaThumbEncoder),
            readerCacheDir = File(root, "reader"),
            diskCacheDir = File(root, "disk"),
            diskCacheMaxBytes = 8L * 1024L * 1024L,
            memoryCache = MemoryCache.Builder().maxSizeBytes(8L * 1024L * 1024L).build(),
            fallbacksProvider = { emptyList() },
            extraComponents = { add(SkiaReaderTileDecoder.Factory()) },
        )
        try {
            val url = LocalImageUri.fromFile(pngFile)
            val tile0 = ImageTile(imageIndex = 0, tileIndex = 0, tileCount = 4)
            val request = coil3.request.ImageRequest.Builder(PlatformContext.INSTANCE)
                .data(url)
                .memoryCacheKey(readerTileIdentity(url, tile0))
                .readerTile(tile0)
                .readerImageSizing(Size(1800, 16384))
                .build()
            val res0 = loader.execute(request) as SuccessResult
            assertThat(res0.image.width).isEqualTo(100)
            assertThat(res0.image.height).isEqualTo(250)
            assertThat(res0.image).isInstanceOf(BitmapImage::class.java)
            assertThat(res0.image.shareable).isTrue()

            val tile3 = ImageTile(imageIndex = 0, tileIndex = 3, tileCount = 4)
            val request3 = coil3.request.ImageRequest.Builder(PlatformContext.INSTANCE)
                .data(url)
                .memoryCacheKey(readerTileIdentity(url, tile3))
                .readerTile(tile3, sourceKey = url)
                .readerImageSizing(Size(1800, 16384))
                .build()
            val res3 = loader.execute(request3) as SuccessResult
            assertThat(res3.image.width).isEqualTo(100)
            assertThat(res3.image.height).isEqualTo(250)

            val cached = loader.execute(request) as SuccessResult
            assertThat(cached.dataSource).isEqualTo(DataSource.MEMORY_CACHE)
        } finally {
            SkiaTileSourceCache.clear()
            loader.shutdown()
        }
    }

    @Test
    fun skiaTileSourceCacheReusesDecodedSourceAndClearsCleanly() = runBlocking {
        SkiaTileSourceCache.clear()
        val surface = Surface.makeRasterN32Premul(20, 40)
        surface.canvas.drawRect(Rect.makeLTRB(0f, 0f, 20f, 20f), Paint().apply { color = 0xFFFF0000.toInt() })
        surface.canvas.drawRect(Rect.makeLTRB(0f, 20f, 20f, 40f), Paint().apply { color = 0xFF0000FF.toInt() })
        val snapshot = surface.makeImageSnapshot()
        val pngBytes = snapshot.encodeToData(EncodedImageFormat.PNG, 100)!!.bytes
        snapshot.close()
        surface.close()

        val decodeCalls = AtomicInteger(0)
        val key = "test://strip-${System.nanoTime()}"
        try {
            val h1 = SkiaTileSourceCache.withDecodedSource(
                key = key,
                forceRefresh = false,
                decode = {
                    decodeCalls.incrementAndGet()
                    Image.makeFromEncoded(pngBytes)
                },
            ) { it.height }
            val h2 = SkiaTileSourceCache.withDecodedSource(
                key = key,
                forceRefresh = false,
                decode = {
                    decodeCalls.incrementAndGet()
                    Image.makeFromEncoded(pngBytes)
                },
            ) { it.height }
            assertThat(h1).isEqualTo(40)
            assertThat(h2).isEqualTo(40)
            assertThat(decodeCalls.get()).isEqualTo(1)

            SkiaTileSourceCache.clear()
            SkiaTileSourceCache.withDecodedSource(
                key = key,
                forceRefresh = false,
                decode = {
                    decodeCalls.incrementAndGet()
                    Image.makeFromEncoded(pngBytes)
                },
            ) { it.width }
            assertThat(decodeCalls.get()).isEqualTo(2)

            SkiaTileSourceCache.withDecodedSource(
                key = key,
                forceRefresh = true,
                decode = {
                    decodeCalls.incrementAndGet()
                    Image.makeFromEncoded(pngBytes)
                },
            ) { it.width }
            assertThat(decodeCalls.get()).isEqualTo(3)
        } finally {
            SkiaTileSourceCache.clear()
        }
    }

    @Test
    fun localAndZipFetchersHandleColonPathsAndArchiveEntries() = runBlocking {
        val root = createTempDirectory("shared-fetchers").toFile().apply { deleteOnExit() }
        val surface = Surface.makeRasterN32Premul(2, 3)
        val snapshot = surface.makeImageSnapshot()
        val pngBytes = snapshot.encodeToData(EncodedImageFormat.PNG, 100)!!.bytes
        snapshot.close()
        surface.close()

        val colonFile = File(root, "author:foo/page.png").apply {
            parentFile.mkdirs()
            writeBytes(pngBytes)
        }
        val zipFile = File(root, "chap.cbz")
        ZipOutputStream(zipFile.outputStream().buffered()).use { zos ->
            zos.putNextEntry(ZipEntry("001.webp"))
            zos.write("webp".toByteArray())
            zos.closeEntry()
        }

        val loader = buildComicsImageLoader(
            context = PlatformContext.INSTANCE,
            httpClient = OkHttpClient(),
            coverThumbs = CoverThumbCache(File(root, "thumbs"), SkiaThumbEncoder),
            readerCacheDir = File(root, "reader"),
            diskCacheDir = File(root, "disk"),
            diskCacheMaxBytes = 8L * 1024L * 1024L,
            memoryCache = MemoryCache.Builder().maxSizeBytes(8L * 1024L * 1024L).build(),
            fallbacksProvider = { emptyList() },
        )
        try {
            val fileFetcher = LocalFileImageFetcher.Factory()
                .create(("file://" + colonFile.absolutePath).toUri(), Options(PlatformContext.INSTANCE), loader)
            assertThat(fileFetcher).isNotNull()
            val fileResult = fileFetcher!!.fetch() as SourceFetchResult
            assertThat(fileResult.mimeType).isEqualTo("image/png")
            assertThat(fileResult.source.source().readByteArray()).isEqualTo(pngBytes)

            val singleSlashResult = loader.execute(
                coil3.request.ImageRequest.Builder(PlatformContext.INSTANCE)
                    .data(LocalImageUri.fromFile(colonFile))
                    .build(),
            ) as SuccessResult
            assertThat(singleSlashResult.image.width).isEqualTo(2)
            assertThat(singleSlashResult.image.height).isEqualTo(3)

            val zipUri = ZipImageUri.encode(zipFile, "001.webp").toUri()
            val zipFetcher = ZipImageFetcher.Factory().create(zipUri, Options(PlatformContext.INSTANCE), loader)
            assertThat(zipFetcher).isNotNull()
            val zipResult = zipFetcher!!.fetch() as SourceFetchResult
            assertThat(zipResult.mimeType).isEqualTo("image/webp")
            assertThat(zipResult.source.source().readUtf8()).isEqualTo("webp")
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun readerImageSizingDisablesDiskCacheByDefaultAndAllowsItForTiledStrips() {
        val normalRequest = coil3.request.ImageRequest.Builder(PlatformContext.INSTANCE)
            .data("https://example.com/page1.jpg")
            .readerImageSizing(Size(ReaderDecodeSizing.DEFAULT_SHORT_EDGE_PX, ReaderDecodeSizing.LONG_EDGE_PX))
            .build()
        assertThat(normalRequest.diskCachePolicy).isEqualTo(CachePolicy.DISABLED)
        assertThat(normalRequest.memoryCachePolicy).isEqualTo(CachePolicy.ENABLED)

        val tiledRequest = coil3.request.ImageRequest.Builder(PlatformContext.INSTANCE)
            .data("https://example.com/strip.jpg")
            .readerImageSizing(Size(ReaderDecodeSizing.DEFAULT_SHORT_EDGE_PX, ReaderDecodeSizing.LONG_EDGE_PX), allowDiskCache = true)
            .build()
        assertThat(tiledRequest.diskCachePolicy).isEqualTo(CachePolicy.ENABLED)
        assertThat(tiledRequest.memoryCachePolicy).isEqualTo(CachePolicy.ENABLED)
    }

    @Test
    fun computeAvifSampleSizeReturnsPowerOfTwoDownsampleFactor() {
        assertThat(computeAvifSampleSize(1800, 2700, 1800, 2700)).isEqualTo(1)
        assertThat(computeAvifSampleSize(3000, 4500, 1800, 2700)).isEqualTo(1)
        assertThat(computeAvifSampleSize(3600, 5400, 1800, 2700)).isEqualTo(2)
        assertThat(computeAvifSampleSize(5400, 8100, 1800, 2700)).isEqualTo(2)
        assertThat(computeAvifSampleSize(7200, 10800, 1800, 2700)).isEqualTo(4)
        assertThat(computeAvifSampleSize(0, 1000, 500, 500)).isEqualTo(1)
        assertThat(computeAvifSampleSize(1000, 1000, 0, 500)).isEqualTo(1)
    }
}
