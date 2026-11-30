package com.comics8.shared.image

import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.CachePolicy
import coil3.request.Options
import com.comics8.core.image.AvifDecoder
import com.comics8.core.image.DecodedAvifBuffer
import com.comics8.core.model.ImageTile
import com.comics8.core.model.ReaderTiles
import com.comics8.core.source.local.ThumbEncoder
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import java.nio.IntBuffer
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

object SkiaThumbEncoder : ThumbEncoder {
    override fun webp(bytes: ByteArray, longEdgePx: Int, quality: Int): ByteArray {
        val q = quality.coerceIn(1, 100)
        val src = decodeToSkiaImage(bytes) ?: error("decode failed")
        src.use {
            val w = src.width.coerceAtLeast(1)
            val h = src.height.coerceAtLeast(1)
            val longEdge = maxOf(w, h)
            val scale = if (longEdge <= longEdgePx) 1.0 else longEdgePx.toDouble() / longEdge
            val tw = (w * scale).toInt().coerceAtLeast(1)
            val th = (h * scale).toInt().coerceAtLeast(1)
            return if (tw == w && th == h) {
                src.encodeWebp(q)
            } else {
                Surface.makeRasterN32Premul(tw, th).use { surface ->
                    surface.canvas.clear(0xFFFFFFFF.toInt())
                    surface.canvas.drawImageRect(
                        src,
                        Rect.makeWH(w.toFloat(), h.toFloat()),
                        Rect.makeWH(tw.toFloat(), th.toFloat()),
                        SamplingMode.LINEAR,
                        null,
                        true,
                    )
                    surface.makeImageSnapshot().use { it.encodeWebp(q) }
                }
            }
        }
    }

    private fun Image.encodeWebp(quality: Int): ByteArray {
        val data = encodeToData(EncodedImageFormat.WEBP, quality) ?: error("webp encode failed")
        return data.use { it.bytes }
    }
}

fun decodeToSkiaImage(bytes: ByteArray): Image? =
    try {
        Image.makeFromEncoded(bytes)
    } catch (_: Throwable) {
        decodeAvifToSkiaImage(bytes)
    }

fun decodeAvifToSkiaImage(bytes: ByteArray): Image? =
    AvifDecoder.decodeBuffer(bytes)?.let { decodedAvifToSkiaImage(it) }

private fun decodedAvifToSkiaImage(decoded: DecodedAvifBuffer, sample: Int = 1): Image {
    val step = sample.coerceAtLeast(1)
    val dstW = (decoded.width / step).coerceAtLeast(1)
    val dstH = (decoded.height / step).coerceAtLeast(1)
    val rgba = argbToRgba(decoded.argbPixels, decoded.width, decoded.height, sample = step)
    val info = ImageInfo(
        width = dstW,
        height = dstH,
        colorType = ColorType.RGBA_8888,
        alphaType = ColorAlphaType.UNPREMUL,
    )
    return Image.makeRaster(info, rgba, dstW * 4)
}

private fun argbToRgba(
    argb: IntBuffer,
    srcWidth: Int,
    srcHeight: Int,
    sample: Int,
): ByteArray {
    val buf = argb.slice()
    val dstW = (srcWidth / sample).coerceAtLeast(1)
    val dstH = (srcHeight / sample).coerceAtLeast(1)
    val rgba = ByteArray(dstW * dstH * 4)
    var dstIdx = 0
    for (y in 0 until dstH) {
        val srcRowOffset = (y * sample) * srcWidth
        for (x in 0 until dstW) {
            val pixel = buf.get(srcRowOffset + (x * sample))
            rgba[dstIdx++] = ((pixel ushr 16) and 0xFF).toByte()
            rgba[dstIdx++] = ((pixel ushr 8) and 0xFF).toByte()
            rgba[dstIdx++] = (pixel and 0xFF).toByte()
            rgba[dstIdx++] = ((pixel ushr 24) and 0xFF).toByte()
        }
    }
    return rgba
}

/**
 * Renders [srcRect] from [src] directly into a single immutable [Bitmap] backed by a Skia [Canvas],
 * avoiding the intermediate raster [Surface] and snapshot copy.
 */
private fun renderScaledSliceBitmap(
    src: Image,
    srcRect: Rect,
    targetWidth: Int,
    targetHeight: Int,
): Bitmap {
    val bitmap = Bitmap().apply {
        allocPixels(ImageInfo.makeN32Premul(targetWidth, targetHeight))
    }
    try {
        Canvas(bitmap).use { canvas ->
            canvas.clear(0xFFFFFFFF.toInt())
            canvas.drawImageRect(
                src,
                srcRect,
                Rect.makeWH(targetWidth.toFloat(), targetHeight.toFloat()),
                SamplingMode.LINEAR,
                null,
                true,
            )
        }
        bitmap.setImmutable()
        return bitmap
    } catch (t: Throwable) {
        bitmap.close()
        throw t
    }
}

/**
 * Short-lived, reference-counted cache for decoded strip source [Image]s shared across sibling
 * slices of the same tall webtoon image on Desktop.
 *
 * Avoids repeating full-image decodes (and transient native `Malloc Large` spikes) for every tile
 * slice while deterministically calling `Image.close()` after a short idle TTL or on memory trim.
 */
object SkiaTileSourceCache {
    private const val MAX_ENTRIES = 1
    private const val IDLE_TTL_MS = 4_000L
    private const val MAX_SHARED_RASTER_BYTES = 64L * 1024L * 1024L

    private class Entry(
        val key: String,
        val image: Image,
        var refCount: Int = 1,
        var evicted: Boolean = false,
        var lastUsedAtNanos: Long = System.nanoTime(),
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>(4, 0.75f, true)
    private val keyLocks = Array(8) { Mutex() }
    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "comics8-skia-tile-cache-ttl").apply { isDaemon = true }
    }
    private var scheduledExpiry: ScheduledFuture<*>? = null

    suspend fun <T> withDecodedSource(
        key: String?,
        forceRefresh: Boolean,
        decode: suspend () -> Image,
        block: (Image) -> T,
    ): T {
        if (key.isNullOrBlank()) {
            return decode().use(block)
        }

        if (forceRefresh) {
            evictKey(key)
        } else {
            acquireIfPresent(key)?.let { entry ->
                return try {
                    block(entry.image)
                } finally {
                    release(entry)
                }
            }
        }

        val mutex = keyLocks[(key.hashCode() and Int.MAX_VALUE) % keyLocks.size]
        val entry = mutex.withLock {
            if (!forceRefresh) {
                acquireIfPresent(key)?.let { return@withLock it }
            }
            val decoded = decode()
            val prepared = prepareForSharedReads(decoded)
            insertAndAcquire(key, prepared)
        }
        return try {
            block(entry.image)
        } finally {
            release(entry)
        }
    }

    fun clear() {
        val toClose = ArrayList<Image>()
        synchronized(lock) {
            scheduledExpiry?.cancel(false)
            scheduledExpiry = null
            for (entry in entries.values) {
                entry.evicted = true
                if (entry.refCount == 0) {
                    toClose += entry.image
                }
            }
            entries.clear()
        }
        toClose.forEach { runCatching { it.close() } }
    }

    private fun prepareForSharedReads(src: Image): Image {
        val estimatedBytes = src.width.toLong() * src.height.toLong() * 4L
        if (estimatedBytes <= 0L || estimatedBytes > MAX_SHARED_RASTER_BYTES) return src
        return try {
            Bitmap.makeFromImage(src).use { bmp ->
                bmp.setImmutable()
                Image.makeFromBitmap(bmp)
            }.also { src.close() }
        } catch (_: Throwable) {
            src
        }
    }

    private fun acquireIfPresent(key: String): Entry? {
        val toClose = ArrayList<Image>()
        val result = synchronized(lock) {
            val now = System.nanoTime()
            collectExpiredLocked(now, toClose)
            val entry = entries[key]
            if (entry != null) {
                entry.refCount++
                entry.lastUsedAtNanos = now
                scheduleExpiryLocked(IDLE_TTL_MS)
            }
            entry
        }
        toClose.forEach { runCatching { it.close() } }
        return result
    }

    private fun insertAndAcquire(key: String, image: Image): Entry {
        val toClose = ArrayList<Image>()
        val entry = synchronized(lock) {
            val now = System.nanoTime()
            collectExpiredLocked(now, toClose)
            entries.remove(key)?.let { previous ->
                previous.evicted = true
                if (previous.refCount == 0) toClose += previous.image
            }
            while (entries.size >= MAX_ENTRIES) {
                val oldestKey = entries.entries.first().key
                val removed = entries.remove(oldestKey) ?: break
                removed.evicted = true
                if (removed.refCount == 0) toClose += removed.image
            }
            val created = Entry(key = key, image = image, refCount = 1, lastUsedAtNanos = now)
            entries[key] = created
            scheduleExpiryLocked(IDLE_TTL_MS)
            created
        }
        toClose.forEach { runCatching { it.close() } }
        return entry
    }

    private fun release(entry: Entry) {
        val shouldClose = synchronized(lock) {
            entry.refCount = (entry.refCount - 1).coerceAtLeast(0)
            entry.lastUsedAtNanos = System.nanoTime()
            if (entry.evicted && entry.refCount == 0) {
                true
            } else {
                if (entries.isNotEmpty()) {
                    scheduleExpiryLocked(IDLE_TTL_MS)
                }
                false
            }
        }
        if (shouldClose) {
            runCatching { entry.image.close() }
        }
    }

    private fun evictKey(key: String) {
        val toClose = synchronized(lock) {
            val removed = entries.remove(key) ?: return
            removed.evicted = true
            if (removed.refCount == 0) removed.image else null
        }
        toClose?.let { runCatching { it.close() } }
    }

    private fun evictExpired() {
        val toClose = ArrayList<Image>()
        synchronized(lock) {
            val now = System.nanoTime()
            collectExpiredLocked(now, toClose)
            if (entries.isNotEmpty()) {
                val ttlNanos = TimeUnit.MILLISECONDS.toNanos(IDLE_TTL_MS)
                val nextDelayMs = entries.values.minOf { entry ->
                    val remainingNanos = (entry.lastUsedAtNanos + ttlNanos) - now
                    TimeUnit.NANOSECONDS.toMillis(remainingNanos).coerceAtLeast(100L)
                }
                scheduleExpiryLocked(nextDelayMs)
            } else {
                scheduledExpiry = null
            }
        }
        toClose.forEach { runCatching { it.close() } }
    }

    private fun collectExpiredLocked(now: Long, toClose: MutableList<Image>) {
        val ttlNanos = TimeUnit.MILLISECONDS.toNanos(IDLE_TTL_MS)
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next().value
            if (entry.refCount == 0 && (now - entry.lastUsedAtNanos) >= ttlNanos) {
                iterator.remove()
                entry.evicted = true
                toClose += entry.image
            }
        }
    }

    private fun scheduleExpiryLocked(delayMs: Long) {
        scheduledExpiry?.cancel(false)
        scheduledExpiry = scheduler.schedule(::evictExpired, delayMs, TimeUnit.MILLISECONDS)
    }
}

class SkiaAvifCoilDecoder(
    private val source: ImageSource,
    private val options: Options,
) : Decoder {
    override suspend fun decode(): DecodeResult {
        currentCoroutineContext().ensureActive()
        val bytes = source.source().use { it.readByteArray() }
        val decoded = AvifDecoder.decodeBufferCancellable(bytes) ?: error("Failed to decode AVIF")

        val (targetW, targetH) = computeTargetBitmapSize(decoded.width, decoded.height, options)
        val inSampleSize = computeAvifSampleSize(decoded.width, decoded.height, targetW, targetH)
        val sampledW = (decoded.width / inSampleSize).coerceAtLeast(1)
        val sampledH = (decoded.height / inSampleSize).coerceAtLeast(1)
        val bitmap = if (sampledW == targetW && sampledH == targetH) {
            val rgba = argbToRgba(decoded.argbPixels, decoded.width, decoded.height, sample = inSampleSize)
            val info = ImageInfo(
                width = targetW,
                height = targetH,
                colorType = ColorType.RGBA_8888,
                alphaType = ColorAlphaType.UNPREMUL,
            )
            Bitmap().apply {
                allocPixels(info)
                installPixels(info, rgba, targetW * 4)
                setImmutable()
            }
        } else {
            decodedAvifToSkiaImage(decoded, sample = inSampleSize).use { src ->
                renderScaledSliceBitmap(
                    src = src,
                    srcRect = Rect.makeWH(src.width.toFloat(), src.height.toFloat()),
                    targetWidth = targetW,
                    targetHeight = targetH,
                )
            }
        }
        return DecodeResult(
            image = bitmap.asImage(shareable = true),
            isSampled = targetW < decoded.width || targetH < decoded.height,
        )
    }

    class Factory : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
            if (result.mimeType.equals("image/avif", ignoreCase = true)) {
                return SkiaAvifCoilDecoder(result.source, options)
            }
            val peek = result.source.source().peek()
            val header = ByteArray(64)
            val read = peek.read(header)
            if (read >= 12 && AvifDecoder.isAvif(if (read == header.size) header else header.copyOf(read))) {
                return SkiaAvifCoilDecoder(result.source, options)
            }
            return null
        }
    }
}

/**
 * Decodes only the requested vertical slice of a page image on Skia (Desktop) using Coil 3's
 * [ReaderTileKey] request extra.
 */
class SkiaReaderTileDecoder(
    private val source: ImageSource,
    private val options: Options,
    private val tile: ImageTile,
) : Decoder {
    override suspend fun decode(): DecodeResult {
        currentCoroutineContext().ensureActive()
        val cacheKey = options.extras[ReaderTileSourceKey] ?: source.fileOrNull()?.toString()
        val forceRefresh = options.diskCachePolicy == CachePolicy.WRITE_ONLY ||
            options.memoryCachePolicy == CachePolicy.WRITE_ONLY
        return SkiaTileSourceCache.withDecodedSource(
            key = cacheKey,
            forceRefresh = forceRefresh,
            decode = {
                currentCoroutineContext().ensureActive()
                val bytes = source.source().use { it.readByteArray() }
                try {
                    Image.makeFromEncoded(bytes)
                } catch (_: Throwable) {
                    AvifDecoder.decodeBufferCancellable(bytes)?.let { decodedAvifToSkiaImage(it) }
                } ?: error("Failed to decode image slice")
            },
        ) { src ->
            val sourceWidth = src.width.coerceAtLeast(1)
            val sourceHeight = src.height.coerceAtLeast(1)
            val rows = ReaderTiles.sourceRowRange(tile.tileIndex, tile.tileCount, sourceHeight)
            if (rows.isEmpty()) error("Empty image slice")

            val rowCount = rows.count()
            val widthScale = options.maxTileWidthPx().let { maxW ->
                if (sourceWidth > maxW) maxW.toFloat() / sourceWidth else 1.0f
            }
            val heightScale = if (rowCount > READER_MAX_TILE_HEIGHT_PX) {
                READER_MAX_TILE_HEIGHT_PX.toFloat() / rowCount
            } else {
                1.0f
            }
            val scale = minOf(widthScale, heightScale).coerceAtMost(1.0f)
            val targetWidth = (sourceWidth * scale).roundToInt().coerceAtLeast(1)
            val targetHeight = (rowCount * scale).roundToInt().coerceAtLeast(1)

            val bitmap = renderScaledSliceBitmap(
                src = src,
                srcRect = Rect.makeLTRB(0f, rows.first.toFloat(), sourceWidth.toFloat(), (rows.last + 1).toFloat()),
                targetWidth = targetWidth,
                targetHeight = targetHeight,
            )
            DecodeResult(
                image = bitmap.asImage(shareable = true),
                isSampled = scale < 1.0f,
            )
        }
    }

    class Factory : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
            val tile = options.extras[ReaderTileKey] ?: return null
            val mimeType = result.mimeType?.lowercase()
            if (mimeType != null && mimeType !in REGION_DECODABLE_MIME_TYPES) return null
            return SkiaReaderTileDecoder(result.source, options, tile)
        }
    }

    private companion object {
        val REGION_DECODABLE_MIME_TYPES = setOf("image/jpeg", "image/jpg", "image/png", "image/webp", "image/avif")
    }
}
