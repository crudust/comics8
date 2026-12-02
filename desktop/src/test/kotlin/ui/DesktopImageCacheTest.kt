package com.comics8.desktop.ui

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.asImage
import coil3.decode.Decoder
import coil3.memory.MemoryCache
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.maxBitmapSize
import coil3.size.Precision
import coil3.size.Scale
import coil3.size.Size
import com.comics8.core.model.EpisodeItem
import com.comics8.core.model.EpisodePage
import com.comics8.core.model.ListingPage
import com.comics8.core.model.ToonItem
import com.comics8.core.network.ComicImageInterceptor
import com.comics8.core.source.ComicSource
import com.comics8.core.source.LocalImageUri
import com.comics8.core.source.RequestPolicy
import com.comics8.core.source.SearchQuery
import com.comics8.core.source.SourceCatalog
import com.comics8.core.source.SourceHttp
import com.comics8.core.source.SourceRegistry
import com.comics8.core.source.local.CoverThumbCache
import com.comics8.core.source.local.ZipImageUri
import com.comics8.desktop.ui.util.DesktopCoil
import com.comics8.core.image.ImageCacheConfig
import com.comics8.core.image.ImageDecodeOutOfMemoryException
import com.comics8.core.image.ReaderDecodeSizing
import com.comics8.desktop.ui.util.ReclaimingMemoryCache
import com.comics8.shared.image.SkiaThumbEncoder
import com.comics8.shared.image.buildComicsImageLoader
import com.comics8.shared.image.readerImageSizing
import org.jetbrains.skia.Bitmap
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import java.io.File
import java.net.SocketTimeoutException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

class DesktopImageCacheTest {
    private fun isolatedLoader(
        httpClient: OkHttpClient = OkHttpClient(),
        registry: SourceRegistry = SourceRegistry(),
    ): Pair<ImageLoader, File> {
        val tempRoot = createTempDirectory("desk-coil-test").toFile().apply { deleteOnExit() }
        val thumbs = CoverThumbCache(File(tempRoot, "thumbs"), SkiaThumbEncoder)
        val memCache = MemoryCache.Builder().maxSizeBytes(32L * 1024L * 1024L).build()
        val loader = DesktopCoil.createImageLoader(
            httpClient = httpClient,
            registry = registry,
            readerCacheDir = File(tempRoot, "reader"),
            diskCacheDir = File(tempRoot, "disk"),
            diskCacheMaxBytes = 32L * 1024L * 1024L,
            memoryCache = memCache,
            coverThumbs = thumbs,
        )
        return loader to tempRoot
    }

    @Test
    fun desktopMemoryCacheUsesSharedConfigCap() {
        assertThat(DesktopCoil.memoryCache.maxSize).isEqualTo(ImageCacheConfig.DESKTOP_MEMORY_CACHE_MAX_BYTES)
    }

    @Test
    fun configureSkiaMemoryLimitsSetsDefaultAndPreservesExplicitOverride() {
        val key = "skiko.gpu.resourceCacheLimit"
        val previous = System.getProperty(key)
        try {
            System.clearProperty(key)
            DesktopCoil.configureSkiaMemoryLimits()
            assertThat(System.getProperty(key)).isEqualTo(ImageCacheConfig.DESKTOP_SKIA_GPU_RESOURCE_CACHE_LIMIT_PROP)

            System.setProperty(key, "64M")
            DesktopCoil.configureSkiaMemoryLimits()
            assertThat(System.getProperty(key)).isEqualTo("64M")
        } finally {
            if (previous == null) {
                System.clearProperty(key)
            } else {
                System.setProperty(key, previous)
            }
        }
    }

    @Test
    fun loadsLocalFileUrlWithColonInPath() = runBlocking {
        val root = createTempDirectory("desk-img").toFile()
        root.deleteOnExit()
        val file = File(root, "hitomi/artist:asanagi/0001.png")
        file.parentFile.mkdirs()
        file.writeBytes(ONE_PIXEL_PNG)

        val (loader, _) = isolatedLoader()
        try {
            val encoded = LocalImageUri.fromFile(file)
            val raw = "file://" + file.absolutePath
            for (url in listOf(encoded, raw)) {
                val result = loader.execute(
                    ImageRequest.Builder(PlatformContext.INSTANCE)
                        .data(url)
                        .build(),
                )
                assertThat(result).isInstanceOf(SuccessResult::class.java)
                val success = result as SuccessResult
                assertThat(success.image.width).isEqualTo(1)
                assertThat(success.image.height).isEqualTo(1)
            }
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun loadsComics8ZipUri() = runBlocking {
        val root = createTempDirectory("desk-zip-img").toFile()
        root.deleteOnExit()
        val zip = File(root, "book.cbz")
        ZipOutputStream(zip.outputStream().buffered()).use { zos ->
            zos.putNextEntry(ZipEntry("nested/0001.png"))
            zos.write(ONE_PIXEL_PNG)
            zos.closeEntry()
        }
        val url = ZipImageUri.encode(zip, "nested/0001.png")
        assertThat(url).startsWith("${ZipImageUri.SCHEME}:")

        val (loader, _) = isolatedLoader()
        try {
            val result = loader.execute(
                ImageRequest.Builder(PlatformContext.INSTANCE)
                    .data(url)
                    .build(),
            )
            assertThat(result).isInstanceOf(SuccessResult::class.java)
            val success = result as SuccessResult
            assertThat(success.image.width).isEqualTo(1)
            assertThat(success.image.height).isEqualTo(1)
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun decodesAvifImage() = runBlocking {
        val file = File("/tmp/test_001.avif")
        if (file.exists()) {
            val bytes = file.readBytes()
            val (loader, _) = isolatedLoader()
            try {
                val result = loader.execute(
                    ImageRequest.Builder(PlatformContext.INSTANCE)
                        .data(bytes)
                        .readerImageSizing(Size(ReaderDecodeSizing.DEFAULT_SHORT_EDGE_PX, ReaderDecodeSizing.LONG_EDGE_PX))
                        .build(),
                )
                assertThat(result).isInstanceOf(SuccessResult::class.java)
                val success = result as SuccessResult
                assertThat(success.image.width).isEqualTo(ReaderDecodeSizing.DEFAULT_SHORT_EDGE_PX)
                assertThat(success.image.height).isEqualTo(2546)
                assertThat(success.image.shareable).isTrue()

                val webp = SkiaThumbEncoder.webp(bytes, 320, 80)
                assertThat(webp).isNotEmpty()
            } finally {
                loader.shutdown()
            }
        }
    }

    @Test
    fun decodesReaderWithShortEdgeRetention() = runBlocking {
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(200, 3000)
        val image = surface.makeImageSnapshot()
        val data = image.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG, 100)!!
        val bytes = data.bytes
        surface.close()
        image.close()

        val (loader, _) = isolatedLoader()
        try {
            val readerResult = loader.execute(
                ImageRequest.Builder(PlatformContext.INSTANCE)
                    .data(bytes)
                    .readerImageSizing(Size(ReaderDecodeSizing.DEFAULT_SHORT_EDGE_PX, ReaderDecodeSizing.LONG_EDGE_PX))
                    .build(),
            ) as SuccessResult
            assertThat(readerResult.image.width).isEqualTo(200)
            assertThat(readerResult.image.height).isEqualTo(3000)

            val gridResult = loader.execute(
                ImageRequest.Builder(PlatformContext.INSTANCE)
                    .data(bytes)
                    .size(Size.ORIGINAL)
                    .scale(Scale.FIT)
                    .precision(Precision.EXACT)
                    .maxBitmapSize(Size(480, 480))
                    .build(),
            ) as SuccessResult
            assertThat(gridResult.image.height).isEqualTo(480)
            assertThat(gridResult.image.width).isEqualTo(32)
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun corruptImageBytesFallBackToAlternateUrl() = runBlocking {
        val unique = System.nanoTime()
        val origUrl = "https://host-a.example/corrupt-$unique.png"
        val fbUrl = "https://host-b.example/corrupt-$unique.png"
        val reg = SourceRegistry(
            listOf(
                testFallbackSource(
                    id = "desk-corrupt",
                    origin = "https://host-a.example",
                    hosts = setOf("host-a.example", "host-b.example"),
                    fallbacks = { url -> if (url == origUrl) listOf(fbUrl) else emptyList() },
                ),
            ),
        )
        val requested = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(ComicImageInterceptor(reg))
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requested += url
                val body = if (url == origUrl) {
                    "not-a-valid-image".toByteArray().toResponseBody("application/octet-stream".toMediaType())
                } else {
                    ONE_PIXEL_PNG.toResponseBody("image/png".toMediaType())
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body)
                    .build()
            }
            .build()

        val (loader, _) = isolatedLoader(httpClient = client, registry = reg)
        try {
            val result = loader.execute(
                ImageRequest.Builder(PlatformContext.INSTANCE)
                    .data(origUrl)
                    .readerImageSizing(Size(ReaderDecodeSizing.DEFAULT_SHORT_EDGE_PX, ReaderDecodeSizing.LONG_EDGE_PX))
                    .build(),
            )
            assertThat(result).isInstanceOf(SuccessResult::class.java)
            assertThat(requested).containsExactly(origUrl, fbUrl).inOrder()
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun forceRetrySendsManualRetryHeaderAndRecoversAfterTimeout() = runBlocking {
        val unique = System.nanoTime()
        val origUrl = "https://host-a.example/timeout-$unique.png"
        val fb1 = "https://host-b.example/timeout-$unique.png"
        val fb2 = "https://host-c.example/timeout-$unique.png"
        val fb3 = "https://host-d.example/timeout-$unique.png"
        val reg = SourceRegistry(
            listOf(
                testFallbackSource(
                    id = "desk-manual",
                    origin = "https://host-a.example",
                    hosts = setOf("host-a.example", "host-b.example", "host-c.example", "host-d.example"),
                    fallbacks = { url -> if (url == origUrl) listOf(fb1, fb2, fb3) else emptyList() },
                ),
            ),
        )
        val requested = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(ComicImageInterceptor(reg, maxFallbacks = 2))
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requested += url
                assertThat(req.header(ComicImageInterceptor.HEADER_RETRY_MODE)).isNull()
                when (url) {
                    origUrl -> throw SocketTimeoutException("Read timed out")
                    fb1, fb2 -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(ONE_PIXEL_PNG.toResponseBody("image/png".toMediaType()))
                        .build()
                }
            }
            .build()

        val (loader, _) = isolatedLoader(httpClient = client, registry = reg)
        try {
            // Auto mode must fail on SocketTimeoutException without touching fallbacks
            val autoResult = loader.execute(
                ImageRequest.Builder(PlatformContext.INSTANCE)
                    .data(origUrl)
                    .readerImageSizing(Size(ReaderDecodeSizing.DEFAULT_SHORT_EDGE_PX, ReaderDecodeSizing.LONG_EDGE_PX))
                    .build(),
            )
            assertThat(autoResult).isInstanceOf(ErrorResult::class.java)
            assertThat(requested).containsExactly(origUrl)

            // Manual retry triggers fallback on timeout and tries >2 fallbacks
            requested.clear()
            val manualResult = loader.execute(
                ImageRequest.Builder(PlatformContext.INSTANCE)
                    .data(origUrl)
                    .readerImageSizing(Size(ReaderDecodeSizing.DEFAULT_SHORT_EDGE_PX, ReaderDecodeSizing.LONG_EDGE_PX))
                    .memoryCachePolicy(CachePolicy.WRITE_ONLY)
                    .diskCachePolicy(CachePolicy.WRITE_ONLY)
                    .httpHeaders(
                        NetworkHeaders.Builder()
                            .set(ComicImageInterceptor.HEADER_RETRY_MODE, ComicImageInterceptor.RETRY_MODE_MANUAL)
                            .build(),
                    )
                    .build(),
            )
            assertThat(manualResult).isInstanceOf(SuccessResult::class.java)
            assertThat(requested).containsExactly(origUrl, fb1, fb2, fb3).inOrder()
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun fallbackInterceptorDoesNotRetryOrEvictDiskCacheOnOutOfMemoryFailure() = runBlocking {
        val unique = System.nanoTime()
        val origUrl = "https://host-a.example/oom-$unique.avif"
        val fbUrl = "https://host-b.example/oom-$unique.avif"
        val requested = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                requested += req.url.toString()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(ONE_PIXEL_PNG.toResponseBody("image/png".toMediaType()))
                    .build()
            }
            .build()

        val tempRoot = createTempDirectory("desk-oom-test").toFile().apply { deleteOnExit() }
        val diskCacheDir = File(tempRoot, "disk")
        val loader = buildComicsImageLoader(
            context = PlatformContext.INSTANCE,
            httpClient = client,
            coverThumbs = CoverThumbCache(File(tempRoot, "thumbs"), SkiaThumbEncoder),
            readerCacheDir = File(tempRoot, "reader"),
            diskCacheDir = diskCacheDir,
            diskCacheMaxBytes = 8L * 1024L * 1024L,
            memoryCache = MemoryCache.Builder().maxSizeBytes(8L * 1024L * 1024L).build(),
            fallbacksProvider = { url -> if (url == origUrl) listOf(fbUrl) else emptyList() },
            extraComponents = {
                add(
                    Decoder.Factory { _, _, _ ->
                        Decoder { throw ImageDecodeOutOfMemoryException("oom", OutOfMemoryError("heap")) }
                    },
                )
            },
        )
        try {
            // Seed disk cache entry for origUrl and ensure OOM does not evict it or call fbUrl.
            val diskCache = loader.diskCache!!
            diskCache.openEditor(origUrl)!!.let { editor ->
                diskCache.fileSystem.write(editor.data) { write(ONE_PIXEL_PNG) }
                editor.commit()
            }

            val result = loader.execute(
                ImageRequest.Builder(PlatformContext.INSTANCE)
                    .data(origUrl)
                    .build(),
            )
            assertThat(result).isInstanceOf(ErrorResult::class.java)
            assertThat((result as ErrorResult).throwable).isInstanceOf(ImageDecodeOutOfMemoryException::class.java)
            assertThat(requested).isEmpty()
            diskCache.openSnapshot(origUrl).use { snapshot ->
                assertThat(snapshot).isNotNull()
            }
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun reclaimingMemoryCacheTriggersCallbackOnEvictionThresholdAndResetsCleanly() {
        val delegate = MemoryCache.Builder()
            .maxSizeBytes(1024L)
            .weakReferencesEnabled(false)
            .build()
        var reclaimCalls = 0
        val cache = ReclaimingMemoryCache(
            delegate = delegate,
            reclaimThresholdBytes = 500L,
            onReclaimThresholdReached = { reclaimCalls++ },
        )
        val bitmaps = mutableListOf<Bitmap>()
        fun newImageValue(): MemoryCache.Value {
            val bmp = Bitmap().apply {
                allocN32Pixels(10, 10)
                setImmutable()
            }
            bitmaps += bmp
            return MemoryCache.Value(bmp.asImage(shareable = true))
        }
        try {
            val k1 = MemoryCache.Key("k1")
            val k2 = MemoryCache.Key("k2")
            val k3 = MemoryCache.Key("k3")
            val k4 = MemoryCache.Key("k4")

            cache[k1] = newImageValue() // size=400, evicted=0
            cache[k2] = newImageValue() // size=800, evicted=0
            assertThat(reclaimCalls).isEqualTo(0)

            cache[k3] = newImageValue() // evicts k1 (400 < 500)
            assertThat(reclaimCalls).isEqualTo(0)

            cache[k4] = newImageValue() // evicts k2 (400 + 400 = 800 >= 500)
            assertThat(reclaimCalls).isEqualTo(1)

            // Overwrite k4 -> evicts previous 400 (< 500)
            cache[k4] = newImageValue()
            assertThat(reclaimCalls).isEqualTo(1)

            // Remove k3 -> evicts 400 (400 + 400 >= 500)
            assertThat(cache.remove(k3)).isTrue()
            assertThat(reclaimCalls).isEqualTo(2)

            // Partial eviction cleared before reaching threshold does not carry over
            assertThat(cache.remove(k4)).isTrue() // 400 < 500
            cache.clear()
            cache[k1] = newImageValue()
            assertThat(cache.remove(k1)).isTrue() // 400 < 500
            assertThat(reclaimCalls).isEqualTo(2)
        } finally {
            cache.clear()
            bitmaps.forEach { it.close() }
        }
    }

    private fun testFallbackSource(
        id: String,
        origin: String,
        hosts: Set<String>,
        fallbacks: (String) -> List<String>,
    ): ComicSource = object : ComicSource {
        override val id: String = id
        override val displayName: String = id
        override val origin: String = origin
        override val catalogs: List<SourceCatalog> = emptyList()
        override val defaultPolicy: RequestPolicy = RequestPolicy(userAgent = "test-agent")
        override suspend fun loadListing(catalogId: String, page: Int, http: SourceHttp) =
            ListingPage(emptyList(), 1, 1)
        override suspend fun search(query: SearchQuery, http: SourceHttp) = emptyList<ToonItem>()
        override suspend fun loadEpisodes(item: ToonItem, page: Int, http: SourceHttp) =
            EpisodePage(emptyList(), 1, 1)
        override suspend fun resolveImages(episode: EpisodeItem, item: ToonItem, http: SourceHttp) =
            emptyList<String>()
        override fun imageFallbacks(url: String): List<String> = fallbacks(url)
        override fun ownsHost(host: String): Boolean = host.lowercase() in hosts
    }

    companion object {
        private val ONE_PIXEL_PNG = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x02, 0x00, 0x00, 0x00, 0x90.toByte(), 0x77, 0x53,
            0xDE.toByte(), 0x00, 0x00, 0x00, 0x0C, 0x49, 0x44, 0x41, 0x54,
            0x08, 0xD7.toByte(), 0x63, 0xF8.toByte(), 0xCF.toByte(), 0xC0.toByte(), 0x00, 0x00,
            0x00, 0x03, 0x00, 0x01, 0x00, 0x05, 0xFE.toByte(), 0xD4.toByte(),
            0xEF.toByte(), 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
            0xAE.toByte(), 0x42, 0x60, 0x82.toByte(),
        )
    }
}
