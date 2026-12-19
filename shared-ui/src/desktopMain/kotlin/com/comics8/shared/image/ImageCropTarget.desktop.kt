package com.comics8.shared.image

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import coil3.BitmapImage
import coil3.Image

actual fun extractCropImageTarget(image: Image): CropImageTarget? {
    val bitmap = (image as? BitmapImage)?.bitmap ?: return null
    if (bitmap.isClosed) return null
    val imageBitmap = bitmap.asComposeImageBitmap()
    val width = bitmap.width
    val height = bitmap.height
    return object : CropImageTarget {
        override val imageBitmap: ImageBitmap = imageBitmap
        override val width: Int = width
        override val height: Int = height

        override fun <T> withPixelReader(block: (getPixelRgb: (x: Int, y: Int) -> Int) -> T): T? {
            if (bitmap.isClosed) return null
            return block { x, y -> bitmap.getColor(x, y) }
        }
    }
}
