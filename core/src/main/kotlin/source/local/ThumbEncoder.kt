package com.comics8.core.source.local

import kotlin.math.roundToInt

fun interface ThumbEncoder {
    fun webp(bytes: ByteArray, shortEdgePx: Int, quality: Int): ByteArray
}

data class ThumbCropPlan(
    val cropLeft: Int,
    val cropTop: Int,
    val cropWidth: Int,
    val cropHeight: Int,
    val targetWidth: Int,
    val targetHeight: Int,
)

object ThumbSizing {
    const val MAX_ASPECT_RATIO: Int = 2

    fun compute(srcWidth: Int, srcHeight: Int, shortEdgePx: Int): ThumbCropPlan {
        val w = srcWidth.coerceAtLeast(1)
        val h = srcHeight.coerceAtLeast(1)
        val targetShort = shortEdgePx.coerceAtLeast(1)

        val cropLeft: Int
        val cropTop: Int
        val cropWidth: Int
        val cropHeight: Int
        when {
            w > h * MAX_ASPECT_RATIO -> {
                cropWidth = h * MAX_ASPECT_RATIO
                cropHeight = h
                cropLeft = (w - cropWidth) / 2
                cropTop = 0
            }
            h > w * MAX_ASPECT_RATIO -> {
                cropWidth = w
                cropHeight = w * MAX_ASPECT_RATIO
                cropLeft = 0
                cropTop = (h - cropHeight) / 2
            }
            else -> {
                cropLeft = 0
                cropTop = 0
                cropWidth = w
                cropHeight = h
            }
        }

        val cropShort = minOf(cropWidth, cropHeight)
        val targetWidth: Int
        val targetHeight: Int
        if (cropShort <= targetShort) {
            targetWidth = cropWidth
            targetHeight = cropHeight
        } else {
            val scale = targetShort.toDouble() / cropShort
            targetWidth = (cropWidth * scale).roundToInt().coerceAtLeast(1)
            targetHeight = (cropHeight * scale).roundToInt().coerceAtLeast(1)
        }

        return ThumbCropPlan(
            cropLeft = cropLeft,
            cropTop = cropTop,
            cropWidth = cropWidth,
            cropHeight = cropHeight,
            targetWidth = targetWidth,
            targetHeight = targetHeight,
        )
    }
}
