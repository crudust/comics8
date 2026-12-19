package com.comics8.shared.image

import coil3.BitmapImage
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.asImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.memory.MemoryCache
import coil3.request.Options
import coil3.request.CachePolicy
import coil3.request.SuccessResult
import coil3.request.maxBitmapSize
import coil3.size.Scale
import coil3.size.Size
import coil3.toUri
import okio.Buffer
import okio.FileSystem
import com.comics8.core.image.DecodedAvifBuffer
import com.comics8.core.image.ImageCacheConfig
import com.comics8.core.image.ReaderDecodeSizing
import com.comics8.core.model.ImageTile
import com.comics8.core.source.LocalImageUri
import com.comics8.core.source.local.CoverThumbCache
import com.comics8.core.source.local.ZipImageUri
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.jetbrains.skia.Bitmap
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
            ZipImageFetcher.clearCache()
            loader.shutdown()
        }
    }

    @Test
    fun skiaTileSourceCacheHoldsMultipleAdjacentStripsWithoutThrashing() = runBlocking {
        SkiaTileSourceCache.clear()
        val pngBytes = Surface.makeRasterN32Premul(16, 32).use { s ->
            s.canvas.clear(0xFF224466.toInt())
            s.makeImageSnapshot().use { it.encodeToData(EncodedImageFormat.PNG, 100)!!.bytes }
        }
        val decodeCallsA = AtomicInteger(0)
        val decodeCallsB = AtomicInteger(0)
        val keyA = "test://strip-a-${System.nanoTime()}"
        val keyB = "test://strip-b-${System.nanoTime()}"
        try {
            SkiaTileSourceCache.withDecodedSource(keyA, false, {
                decodeCallsA.incrementAndGet()
                Image.makeFromEncoded(pngBytes)
            }) { it.height }
            SkiaTileSourceCache.withDecodedSource(keyB, false, {
                decodeCallsB.incrementAndGet()
                Image.makeFromEncoded(pngBytes)
            }) { it.height }
            // Adjacent strip A must still be resident after strip B loads (no 1-slot seam thrash).
            SkiaTileSourceCache.withDecodedSource(keyA, false, {
                decodeCallsA.incrementAndGet()
                Image.makeFromEncoded(pngBytes)
            }) { it.height }

            assertThat(decodeCallsA.get()).isEqualTo(1)
            assertThat(decodeCallsB.get()).isEqualTo(1)
        } finally {
            SkiaTileSourceCache.clear()
        }
    }

    @Test
    fun zipImageFetcherPoolReusesArchiveAndInvalidatesOnFileModification() = runBlocking {
        val root = createTempDirectory("shared-zip-pool").toFile().apply { deleteOnExit() }
        val zipFile = File(root, "book.cbz")
        ZipOutputStream(zipFile.outputStream().buffered()).use { zos ->
            zos.putNextEntry(ZipEntry("001.jpg"))
            zos.write("page-one".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("002.jpg"))
            zos.write("page-two".toByteArray())
            zos.closeEntry()
        }

        val pool = ZipImageFetcher.ArchivePool(maxEntries = 2)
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
            val factory = ZipImageFetcher.Factory(pool)
            val res1 = factory.create(ZipImageUri.encode(zipFile, "001.jpg").toUri(), Options(PlatformContext.INSTANCE), loader)!!
                .fetch() as SourceFetchResult
            val res2 = factory.create(ZipImageUri.encode(zipFile, "002.jpg").toUri(), Options(PlatformContext.INSTANCE), loader)!!
                .fetch() as SourceFetchResult
            assertThat(res1.source.source().readUtf8()).isEqualTo("page-one")
            assertThat(res2.source.source().readUtf8()).isEqualTo("page-two")

            // Overwrite archive with different size/mtime and verify pool invalidates stale handle.
            ZipOutputStream(zipFile.outputStream().buffered()).use { zos ->
                zos.putNextEntry(ZipEntry("001.jpg"))
                zos.write("updated-page-one-content".toByteArray())
                zos.closeEntry()
            }
            zipFile.setLastModified(System.currentTimeMillis() + 5_000L)

            val updated = factory.create(ZipImageUri.encode(zipFile, "001.jpg").toUri(), Options(PlatformContext.INSTANCE), loader)!!
                .fetch() as SourceFetchResult
            assertThat(updated.source.source().readUtf8()).isEqualTo("updated-page-one-content")
        } finally {
            pool.clear()
            loader.shutdown()
        }
    }

    @Test
    fun isAvifSourceDetectsMimeTypeAndHeaderBytes() {
        val byMime = SourceFetchResult(
            source = ImageSource(Buffer().write("not-header".toByteArray()), FileSystem.SYSTEM),
            mimeType = "image/avif",
            dataSource = DataSource.DISK,
        )
        assertThat(byMime.isAvifSource()).isTrue()

        val ftypAvif = byteArrayOf(
            0x00, 0x00, 0x00, 0x1C,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'a'.code.toByte(), 'v'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(),
            0x00, 0x00, 0x00, 0x00,
        )
        val byHeader = SourceFetchResult(
            source = ImageSource(Buffer().write(ftypAvif), FileSystem.SYSTEM),
            mimeType = "application/octet-stream",
            dataSource = DataSource.DISK,
        )
        assertThat(byHeader.isAvifSource()).isTrue()

        val notAvif = SourceFetchResult(
            source = ImageSource(Buffer().write("not-an-avif-image".toByteArray()), FileSystem.SYSTEM),
            mimeType = "image/jpeg",
            dataSource = DataSource.DISK,
        )
        assertThat(notAvif.isAvifSource()).isFalse()
    }

    @Test
    fun extractCropImageTargetReadsPixelsLazily() {
        val bmp = Bitmap().apply {
            allocN32Pixels(4, 4)
        }
        try {
            org.jetbrains.skia.Canvas(bmp).use { c ->
                c.clear(0xFF112233.toInt())
            }
            bmp.setImmutable()
            val target = extractCropImageTarget(bmp.asImage(shareable = true))
            assertThat(target).isNotNull()
            assertThat(target!!.width).isEqualTo(4)
            assertThat(target.height).isEqualTo(4)
            val pixel = target.withPixelReader { getPixel -> getPixel(2, 2) }
            assertThat(pixel).isEqualTo(0xFF112233.toInt())
        } finally {
            bmp.close()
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

    @Test
    fun writeAvifToSkiaBitmapStreamsAcrossStripBoundariesAndSampling() {
        val width = 10
        val height = 70
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                pixels[y * width + x] = when (y) {
                    0 -> 0xFFFF1122.toInt() // opaque R=0xFF, G=0x11, B=0x22
                    31 -> 0xFF334455.toInt() // strip 0 end
                    32 -> 0xFF667788.toInt() // strip 1 start
                    63 -> 0x80C86432.toInt() // alpha ~0.502, unpremul RGB (200, 100, 50)
                    64 -> 0xFF12AB34.toInt() // trailing short strip start
                    else -> 0xFFABCDEF.toInt()
                }
            }
        }
        val decoded = DecodedAvifBuffer(width, height, java.nio.IntBuffer.wrap(pixels))

        writeAvifToSkiaBitmap(decoded, sample = 1).use { bmp ->
            assertThat(bmp.width).isEqualTo(width)
            assertThat(bmp.height).isEqualTo(height)
            assertThat(bmp.isImmutable).isTrue()
            assertThat(bmp.getColor(0, 0)).isEqualTo(0xFFFF1122.toInt())
            assertThat(bmp.getColor(9, 31)).isEqualTo(0xFF334455.toInt())
            assertThat(bmp.getColor(0, 32)).isEqualTo(0xFF667788.toInt())
            assertThat(bmp.getColor(4, 64)).isEqualTo(0xFF12AB34.toInt())
            assertThat(bmp.getColor(9, 69)).isEqualTo(0xFFABCDEF.toInt())

            val semi = bmp.getColor(0, 63)
            val a = (semi ushr 24) and 0xFF
            val r = (semi ushr 16) and 0xFF
            val g = (semi ushr 8) and 0xFF
            val b = semi and 0xFF
            assertThat(a).isWithin(2).of(0x80)
            assertThat(r).isWithin(3).of(200)
            assertThat(g).isWithin(3).of(100)
            assertThat(b).isWithin(3).of(50)
        }

        writeAvifToSkiaBitmap(decoded, sample = 2).use { sampled ->
            assertThat(sampled.width).isEqualTo(5)
            assertThat(sampled.height).isEqualTo(35)
            assertThat(sampled.getColor(0, 0)).isEqualTo(0xFFFF1122.toInt())
            assertThat(sampled.getColor(0, 16)).isEqualTo(0xFF667788.toInt())
            assertThat(sampled.getColor(2, 32)).isEqualTo(0xFF12AB34.toInt())
        }
    }

    @Test
    fun macNativeAvifDecoderPreservesOrientationChannelsAlphaAndDownsamples() = runBlocking {
        if (!System.getProperty("os.name").orEmpty().lowercase().contains("mac")) return@runBlocking
        assertThat(MacNativeAvifDecoder.isAvailable).isTrue()

        val surface = Surface.makeRasterN32Premul(20, 40)
        val pngBytes = surface.use { s ->
            s.canvas.drawRect(Rect.makeLTRB(0f, 0f, 20f, 20f), Paint().apply { color = 0xFFFF0000.toInt() })
            s.canvas.drawRect(Rect.makeLTRB(0f, 20f, 10f, 40f), Paint().apply { color = 0x800000FF.toInt() })
            s.canvas.drawRect(Rect.makeLTRB(10f, 20f, 20f, 40f), Paint().apply { color = 0xFF00FF00.toInt() })
            s.makeImageSnapshot().use { snap ->
                snap.encodeToData(EncodedImageFormat.PNG, 100)!!.bytes
            }
        }

        val fullOpts = Options(
            context = PlatformContext.INSTANCE,
            size = Size(100, 100),
            scale = Scale.FIT,
        )
        val full = MacNativeAvifDecoder.decodeBitmap(pngBytes, fullOpts)
        assertThat(full).isNotNull()
        assertThat(full!!.isSampled).isFalse()
        val fullBmp = (full.image as BitmapImage).bitmap
        try {
            assertThat(fullBmp.width).isEqualTo(20)
            assertThat(fullBmp.height).isEqualTo(40)
            assertThat(fullBmp.isImmutable).isTrue()

            val top = fullBmp.getColor(2, 2)
            assertThat((top ushr 24) and 0xFF).isEqualTo(0xFF)
            assertThat((top ushr 16) and 0xFF).isGreaterThan(240)
            assertThat((top ushr 8) and 0xFF).isLessThan(15)
            assertThat(top and 0xFF).isLessThan(15)

            val bottomLeft = fullBmp.getColor(2, 35)
            assertThat((bottomLeft ushr 24) and 0xFF).isWithin(5).of(0x80)
            assertThat((bottomLeft ushr 16) and 0xFF).isLessThan(15)
            assertThat((bottomLeft ushr 8) and 0xFF).isLessThan(15)
            assertThat(bottomLeft and 0xFF).isGreaterThan(230)

            val bottomRight = fullBmp.getColor(17, 35)
            assertThat((bottomRight ushr 24) and 0xFF).isEqualTo(0xFF)
            assertThat((bottomRight ushr 16) and 0xFF).isLessThan(15)
            assertThat((bottomRight ushr 8) and 0xFF).isGreaterThan(240)
            assertThat(bottomRight and 0xFF).isLessThan(15)
        } finally {
            fullBmp.close()
        }

        val downOpts = Options(
            context = PlatformContext.INSTANCE,
            size = Size(10, 20),
            scale = Scale.FIT,
        )
        val down = MacNativeAvifDecoder.decodeBitmap(pngBytes, downOpts)
        assertThat(down).isNotNull()
        assertThat(down!!.isSampled).isTrue()
        val downBmp = (down.image as BitmapImage).bitmap
        try {
            assertThat(downBmp.width).isEqualTo(10)
            assertThat(downBmp.height).isEqualTo(20)
            val topDown = downBmp.getColor(2, 2)
            assertThat((topDown ushr 16) and 0xFF).isGreaterThan(240)
            val rightDown = downBmp.getColor(8, 17)
            assertThat((rightDown ushr 8) and 0xFF).isGreaterThan(240)
        } finally {
            downBmp.close()
        }
    }

    @Test
    fun skiaThumbEncoderTargetsShortEdgeCapsAspectAndUsesMipmapAntiAliasing() {
        fun solidPng(w: Int, h: Int): ByteArray = Surface.makeRasterN32Premul(w, h).use { s ->
            s.canvas.clear(0xFF336699.toInt())
            s.makeImageSnapshot().use { it.encodeToData(EncodedImageFormat.PNG, 100)!!.bytes }
        }

        fun decodeDims(webp: ByteArray): Pair<Int, Int> = Image.makeFromEncoded(webp).use { it.width to it.height }

        assertThat(decodeDims(SkiaThumbEncoder.webp(solidPng(1400, 2000), 240, 80))).isEqualTo(240 to 343)
        assertThat(decodeDims(SkiaThumbEncoder.webp(solidPng(2000, 1414), 240, 80))).isEqualTo(339 to 240)
        assertThat(decodeDims(SkiaThumbEncoder.webp(solidPng(800, 4000), 240, 80))).isEqualTo(240 to 480)
        assertThat(decodeDims(SkiaThumbEncoder.webp(solidPng(40, 30), 240, 80))).isEqualTo(40 to 30)

        // 1px alternating black/white vertical stripes: mipmap downscale averages to mid-gray instead of aliasing.
        val stripePng = Surface.makeRasterN32Premul(1600, 1600).use { s ->
            val black = Paint().apply { color = 0xFF000000.toInt() }
            val white = Paint().apply { color = 0xFFFFFFFF.toInt() }
            for (x in 0 until 1600) {
                s.canvas.drawRect(Rect.makeXYWH(x.toFloat(), 0f, 1f, 1600f), if (x % 2 == 0) black else white)
            }
            s.makeImageSnapshot().use { it.encodeToData(EncodedImageFormat.PNG, 100)!!.bytes }
        }
        val downscaledWebp = SkiaThumbEncoder.webp(stripePng, 240, 80)
        Image.makeFromEncoded(downscaledWebp).use { img ->
            assertThat(img.width).isEqualTo(240)
            assertThat(img.height).isEqualTo(240)
            Bitmap.makeFromImage(img).use { bmp ->
                for (x in 40..200 step 13) {
                    val c = bmp.getColor(x, 120)
                    val r = (c ushr 16) and 0xFF
                    val g = (c ushr 8) and 0xFF
                    val b = c and 0xFF
                    assertThat(r).isIn(90..165)
                    assertThat(g).isIn(90..165)
                    assertThat(b).isIn(90..165)
                }
            }
        }
    }
}
