package com.comics8.core.image

import kotlin.math.roundToInt

/**
 * Resolution-adaptive decode bounds for comic and webtoon reader images.
 *
 * Caps are derived from the viewport's shorter physical edge with modest pinch-zoom headroom and
 * quantized to [BUCKET_STEP_PX] steps so device rotation or small window resizes do not thrash
 * memory cache keys.
 */
object ReaderDecodeSizing {
    data class DecodeBounds(
        val maxWidthPx: Int,
        val maxHeightPx: Int,
    )

    const val DEFAULT_SHORT_EDGE_PX: Int = 1800
    const val MIN_SHORT_EDGE_PX: Int = 1280
    const val MAX_SHORT_EDGE_PX: Int = 2160
    const val LONG_EDGE_PX: Int = 16384
    const val ZOOM_HEADROOM: Float = 1.35f
    const val BUCKET_STEP_PX: Int = 128
    const val SPLIT_PORTRAIT_HEIGHT_RATIO: Float = 1.45f

    /**
     * Computes a rotation-invariant target decode cap for the shorter edge of reader images from
     * the viewport dimensions in physical pixels.
     */
    fun targetShortEdgePx(displayWidthPx: Int, displayHeightPx: Int): Int {
        if (displayWidthPx <= 0 || displayHeightPx <= 0) return DEFAULT_SHORT_EDGE_PX
        val shortDisplayEdge = minOf(displayWidthPx, displayHeightPx)
        val raw = (shortDisplayEdge * ZOOM_HEADROOM).roundToInt()
        val quantized = ((raw + BUCKET_STEP_PX / 2) / BUCKET_STEP_PX) * BUCKET_STEP_PX
        return quantized.coerceIn(MIN_SHORT_EDGE_PX, MAX_SHORT_EDGE_PX)
    }

    /**
     * Computes axis-aligned `(maxWidthPx, maxHeightPx)` decode bounds for decoders such as Coil
     * `maxBitmapSize` that clamp X and Y axes independently.
     *
     * When [isSplitSpread] is true (single-page wide-spread slicing mode), width allowance doubles
     * so each sliced half of a two-page landscape spread keeps up to `shortCap` pixels, while
     * height is bounded to `shortCap * SPLIT_PORTRAIT_HEIGHT_RATIO` so portrait single pages in
     * the same episode do not decode at oversized resolution.
     */
    fun axisBounds(
        displayWidthPx: Int,
        displayHeightPx: Int,
        isSplitSpread: Boolean = false,
    ): DecodeBounds {
        val shortCap = targetShortEdgePx(displayWidthPx, displayHeightPx)
        if (!isSplitSpread) {
            return DecodeBounds(maxWidthPx = shortCap, maxHeightPx = LONG_EDGE_PX)
        }
        val splitHeightCap = (shortCap * SPLIT_PORTRAIT_HEIGHT_RATIO).roundToInt()
        return DecodeBounds(maxWidthPx = shortCap * 2, maxHeightPx = splitHeightCap)
    }
}
