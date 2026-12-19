package com.comics8.shared.image

import androidx.compose.ui.graphics.ImageBitmap
import coil3.Image

/**
 * Decoded bitmap handle + off-main pixel accessor used by dual-page split content-crop calculation
 * without pulling platform bitmap classes into common composables or copying HARDWARE bitmaps
 * on the main thread.
 */
interface CropImageTarget {
    val imageBitmap: ImageBitmap
    val width: Int
    val height: Int

    /**
     * Runs [block] with a pixel reader for this image, performing any platform GPU->CPU copy
     * lazily and releasing temporary buffers before returning. Must be invoked off the main thread.
     */
    fun <T> withPixelReader(block: (getPixelRgb: (x: Int, y: Int) -> Int) -> T): T?
}

expect fun extractCropImageTarget(image: Image): CropImageTarget?
