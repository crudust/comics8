package com.comics8.shared.image

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import coil3.BitmapImage
import coil3.Image

actual fun extractCropImageTarget(image: Image): CropImageTarget? {
    val raw = (image as? BitmapImage)?.bitmap ?: return null
    if (raw.isRecycled) return null
    val imageBitmap = raw.asImageBitmap()
    val width = raw.width
    val height = raw.height
    return object : CropImageTarget {
        override val imageBitmap: ImageBitmap = imageBitmap
        override val width: Int = width
        override val height: Int = height

        override fun <T> withPixelReader(block: (getPixelRgb: (x: Int, y: Int) -> Int) -> T): T? {
            if (raw.isRecycled) return null
            val needsCopy = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                raw.config == Bitmap.Config.HARDWARE
            val readable = if (needsCopy) {
                raw.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            } else {
                raw
            }
            return try {
                block { x, y -> readable.getPixel(x, y) }
            } finally {
                if (needsCopy && readable !== raw && !readable.isRecycled) {
                    readable.recycle()
                }
            }
        }
    }
}
