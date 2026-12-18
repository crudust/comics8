package com.comics8.core.source.local

import com.comics8.core.image.ImageCacheConfig
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ThumbSizingTest {
    @Test
    fun storageThumbAndMaxAspectFitWithinCoilMaxEdge() {
        assertThat(ImageCacheConfig.STORAGE_THUMBNAIL_PX * ThumbSizing.MAX_ASPECT_RATIO)
            .isAtMost(ImageCacheConfig.THUMBNAIL_MAX_EDGE_PX)
    }

    @Test
    fun computesShortEdgeTargetsForPortraitLandscapeAndExtremeRatios() {
        assertThat(ThumbSizing.compute(1400, 2000, 240)).isEqualTo(
            ThumbCropPlan(0, 0, 1400, 2000, 240, 343),
        )
        assertThat(ThumbSizing.compute(2000, 1414, 240)).isEqualTo(
            ThumbCropPlan(0, 0, 2000, 1414, 339, 240),
        )
        assertThat(ThumbSizing.compute(1920, 1080, 240)).isEqualTo(
            ThumbCropPlan(0, 0, 1920, 1080, 427, 240),
        )
        assertThat(ThumbSizing.compute(800, 4000, 240)).isEqualTo(
            ThumbCropPlan(0, 1200, 800, 1600, 240, 480),
        )
        assertThat(ThumbSizing.compute(4000, 800, 240)).isEqualTo(
            ThumbCropPlan(1200, 0, 1600, 800, 480, 240),
        )
    }

    @Test
    fun doesNotUpscaleSmallImagesAndStillCapsExtremeAspect() {
        assertThat(ThumbSizing.compute(40, 30, 240)).isEqualTo(
            ThumbCropPlan(0, 0, 40, 30, 40, 30),
        )
        assertThat(ThumbSizing.compute(100, 500, 240)).isEqualTo(
            ThumbCropPlan(0, 150, 100, 200, 100, 200),
        )
    }
}
