package com.comics8.core.image

/**
 * Shared image disk-cache sizing constants for both Android and Desktop.
 *
 * Thumbnail disk caches (Coil HTTP disk cache and local/network [CoverThumbCache]) share the same
 * 100MB hard cap / 80MB trim target because reader page images are kept memory-only by default.
 */
object ImageCacheConfig {
    const val THUMBNAIL_DISK_CACHE_MAX_BYTES: Long = 100L * 1024L * 1024L
    const val THUMBNAIL_DISK_CACHE_TARGET_BYTES: Long = 80L * 1024L * 1024L
    const val THUMBNAIL_MAX_EDGE_PX: Int = 480
    /** Short-edge target for cached local/network thumbnails; paired with 2:1 crop cap <= [THUMBNAIL_MAX_EDGE_PX]. */
    const val STORAGE_THUMBNAIL_PX: Int = 240
    const val DESKTOP_MEMORY_CACHE_MAX_BYTES: Long = 96L * 1024L * 1024L
    const val DESKTOP_SKIA_CPU_RESOURCE_CACHE_MAX_BYTES: Int = 16 * 1024 * 1024
    const val DESKTOP_SKIA_GPU_RESOURCE_CACHE_LIMIT_PROP: String = "32M"
    const val MEMORY_CACHE_TRIM_DIVISOR: Int = 4
}
