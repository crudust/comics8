package com.comics8.core.image

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.roundToInt

class ReaderDecodeSizingTest {
    @Test
    fun thumbnailDiskCacheConstantsAreUnified() {
        assertThat(ImageCacheConfig.THUMBNAIL_DISK_CACHE_MAX_BYTES).isEqualTo(100L * 1024L * 1024L)
        assertThat(ImageCacheConfig.THUMBNAIL_DISK_CACHE_TARGET_BYTES).isEqualTo(80L * 1024L * 1024L)
        assertThat(ImageCacheConfig.THUMBNAIL_DISK_CACHE_TARGET_BYTES)
            .isLessThan(ImageCacheConfig.THUMBNAIL_DISK_CACHE_MAX_BYTES)
        assertThat(ImageCacheConfig.THUMBNAIL_MAX_EDGE_PX).isEqualTo(480)
        assertThat(ImageCacheConfig.DESKTOP_MEMORY_CACHE_MAX_BYTES).isEqualTo(96L * 1024L * 1024L)
        assertThat(ImageCacheConfig.DESKTOP_NATIVE_RECLAIM_EVICTION_BYTES).isEqualTo(64L * 1024L * 1024L)
        assertThat(ImageCacheConfig.DESKTOP_SKIA_CPU_RESOURCE_CACHE_MAX_BYTES).isEqualTo(16 * 1024 * 1024)
        assertThat(ImageCacheConfig.DESKTOP_SKIA_GPU_RESOURCE_CACHE_LIMIT_PROP).isEqualTo("32M")
        assertThat(ImageCacheConfig.MEMORY_CACHE_TRIM_DIVISOR).isEqualTo(4)
    }

    @Test
    fun targetShortEdgePxScalesQuantizesAndClamps() {
        // 1080p phone: 1080 * 1.35 = 1458 -> quantized to 1408 (11 * 128)
        assertThat(ReaderDecodeSizing.targetShortEdgePx(1080, 2400)).isEqualTo(1408)
        // 1440p phone / desktop: 1440 * 1.35 = 1944 -> quantized to 1920 (15 * 128)
        assertThat(ReaderDecodeSizing.targetShortEdgePx(1440, 3120)).isEqualTo(1920)
        assertThat(ReaderDecodeSizing.targetShortEdgePx(2560, 1440)).isEqualTo(1920)
        // 4K display clamps at MAX_SHORT_EDGE_PX (2160)
        assertThat(ReaderDecodeSizing.targetShortEdgePx(3840, 2160)).isEqualTo(ReaderDecodeSizing.MAX_SHORT_EDGE_PX)
        // Small 720p screen clamps at MIN_SHORT_EDGE_PX (1280)
        assertThat(ReaderDecodeSizing.targetShortEdgePx(720, 1280)).isEqualTo(ReaderDecodeSizing.MIN_SHORT_EDGE_PX)
        // Invalid dimensions fall back to DEFAULT_SHORT_EDGE_PX
        assertThat(ReaderDecodeSizing.targetShortEdgePx(0, 1080)).isEqualTo(ReaderDecodeSizing.DEFAULT_SHORT_EDGE_PX)
        assertThat(ReaderDecodeSizing.targetShortEdgePx(-1, 1080)).isEqualTo(ReaderDecodeSizing.DEFAULT_SHORT_EDGE_PX)
    }

    @Test
    fun targetShortEdgePxIsRotationInvariant() {
        assertThat(ReaderDecodeSizing.targetShortEdgePx(1080, 2400))
            .isEqualTo(ReaderDecodeSizing.targetShortEdgePx(2400, 1080))
        assertThat(ReaderDecodeSizing.targetShortEdgePx(1600, 2560))
            .isEqualTo(ReaderDecodeSizing.targetShortEdgePx(2560, 1600))
    }

    @Test
    fun axisBoundsNormalAndSplitSpreadProtectBothOrientations() {
        val normal = ReaderDecodeSizing.axisBounds(1080, 2400, isSplitSpread = false)
        assertThat(normal.maxWidthPx).isEqualTo(1408)
        assertThat(normal.maxHeightPx).isEqualTo(ReaderDecodeSizing.LONG_EDGE_PX)

        val split = ReaderDecodeSizing.axisBounds(1080, 2400, isSplitSpread = true)
        assertThat(split.maxWidthPx).isEqualTo(2816)
        assertThat(split.maxHeightPx).isEqualTo((1408 * ReaderDecodeSizing.SPLIT_PORTRAIT_HEIGHT_RATIO).roundToInt())
    }
}
