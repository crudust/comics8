package com.comics8.shared.image

import coil3.Extras
import coil3.decode.DecodeUtils
import coil3.fetch.SourceFetchResult
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.maxBitmapSize
import coil3.size.Dimension
import coil3.size.Precision
import coil3.size.Scale
import coil3.size.Size
import com.comics8.core.image.AvifDecoder
import com.comics8.core.image.ReaderDecodeSizing
import com.comics8.core.model.CropRect
import com.comics8.core.model.ImageHalf
import com.comics8.core.model.ImageTile
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

fun ReaderDecodeSizing.DecodeBounds.toCoilSize(): Size = Size(maxWidthPx, maxHeightPx)

/** Maximum decoded height per vertical tile slice; slices taller than this are sampled down. */
const val READER_MAX_TILE_HEIGHT_PX = 4096

/** Maximum decoded tile width in pixels derived from Coil's [Options.maxBitmapSize]. */
fun Options.maxTileWidthPx(): Int {
    val width = (maxBitmapSize.width as? Dimension.Pixels)?.px ?: return Int.MAX_VALUE
    return width.coerceAtLeast(1)
}

/** Marks a request as one vertical slice of [ImageTile] instead of the whole page image. */
val ReaderTileKey: Extras.Key<ImageTile?> = Extras.Key(null)

/** Canonical source URL/key shared by sibling slices of the same strip image. */
val ReaderTileSourceKey: Extras.Key<String?> = Extras.Key(null)

internal const val READER_TILE_IDENTITY_MARKER = "#tile/"

/**
 * Memory cache identity of a reader image slice. Slices of one image must not share a cache entry
 * because they hold different regions, while an unsliced image keeps its plain url identity.
 */
fun readerTileIdentity(url: String, tile: ImageTile?): String =
    if (tile == null || tile.tileCount <= 1) url else "$url$READER_TILE_IDENTITY_MARKER${tile.tileIndex}/${tile.tileCount}"

/** Attaches the slice to render so platform tile decoders decode only that region. */
fun ImageRequest.Builder.readerTile(
    tile: ImageTile?,
    sourceKey: String? = null,
): ImageRequest.Builder = apply {
    if (tile != null && tile.tileCount > 1) {
        extras[ReaderTileKey] = tile
        if (!sourceKey.isNullOrBlank()) {
            extras[ReaderTileSourceKey] = sourceKey
        }
    }
}

/**
 * Decode caps and cache policy for reader images: nothing is upscaled, bounds come from
 * [ReaderDecodeSizing], and normal reader pages stay memory-only (skipping Coil disk cache)
 * so they do not evict thumbnails. Multi-tile strips opt into [allowDiskCache] so sibling
 * slices reuse the downloaded source without re-fetching it over HTTP.
 */
fun ImageRequest.Builder.readerImageSizing(
    maxBitmapSize: Size,
    allowDiskCache: Boolean = false,
): ImageRequest.Builder =
    size(Size.ORIGINAL)
        .scale(Scale.FIT)
        .precision(Precision.INEXACT)
        .maxBitmapSize(maxBitmapSize)
        .diskCachePolicy(if (allowDiskCache) CachePolicy.ENABLED else CachePolicy.DISABLED)

/** Computes the downsampled target bitmap dimensions honoring [Options.size], [Options.scale], and [Options.maxBitmapSize]. */
fun computeTargetBitmapSize(
    srcWidth: Int,
    srcHeight: Int,
    options: Options,
): Pair<Int, Int> {
    val dstW = (options.size.width as? Dimension.Pixels)?.px ?: srcWidth
    val dstH = (options.size.height as? Dimension.Pixels)?.px ?: srcHeight
    val multiplier = DecodeUtils.computeSizeMultiplier(
        srcWidth = srcWidth,
        srcHeight = srcHeight,
        dstWidth = dstW,
        dstHeight = dstH,
        scale = options.scale,
        maxSize = options.maxBitmapSize,
    ).coerceAtMost(1.0)
    if (multiplier >= 1.0) return srcWidth to srcHeight
    val targetW = (srcWidth * multiplier).roundToInt().coerceAtLeast(1)
    val targetH = (srcHeight * multiplier).roundToInt().coerceAtLeast(1)
    return targetW to targetH
}

/** Computes the power-of-two subsampling factor for AVIF pixel copy before final scaling. */
fun computeAvifSampleSize(
    srcWidth: Int,
    srcHeight: Int,
    targetWidth: Int,
    targetHeight: Int,
): Int {
    if (srcWidth <= 0 || srcHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) return 1
    return minOf(srcWidth / targetWidth, srcHeight / targetHeight)
        .takeHighestOneBit()
        .coerceAtLeast(1)
}

/** Returns `true` when [SourceFetchResult] carries an AVIF MIME type or `ftyp` AVIF header. */
fun SourceFetchResult.isAvifSource(): Boolean {
    if (mimeType.equals("image/avif", ignoreCase = true)) return true
    val peek = source.source().peek()
    val header = ByteArray(64)
    val read = peek.read(header)
    return read >= 12 && AvifDecoder.isAvif(if (read == header.size) header else header.copyOf(read))
}

/** Caches computed split-mode content crop rectangles by `(url, half)`. */
object ReaderCropRectCache {
    private val cache = ConcurrentHashMap<Pair<String, ImageHalf>, CropRect>()

    fun get(url: String, half: ImageHalf): CropRect? =
        if (url.isBlank()) null else cache[url to half]

    fun put(url: String, half: ImageHalf, rect: CropRect) {
        if (url.isBlank()) return
        if (cache.size > 200) cache.clear()
        cache[url to half] = rect
    }

    fun clear() {
        cache.clear()
    }
}
