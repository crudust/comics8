package com.comics8.shared.ui.image

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.Extras
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Size
import com.comics8.core.model.CropRect
import com.comics8.core.model.ImageHalf
import com.comics8.core.model.ImageTile
import com.comics8.core.model.computeContentCropRect
import com.comics8.core.network.ComicImageInterceptor
import com.comics8.shared.image.ReaderCropRectCache
import com.comics8.shared.image.extractCropImageTarget
import com.comics8.shared.image.readerImageSizing
import com.comics8.shared.image.readerTile
import com.comics8.shared.image.readerTileIdentity
import com.comics8.shared.ui.icons.BrokenImage
import com.comics8.shared.ui.theme.LocalStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ReaderRefreshNonceKey: Extras.Key<Long> = Extras.Key(0L)

@Composable
fun ReaderImage(
    url: String?,
    contentDescription: String?,
    maxBitmapSize: Size,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center,
    half: ImageHalf = ImageHalf.FULL,
    tile: ImageTile? = null,
    refreshEpoch: Long = 0L,
    minPlaceholderHeight: Dp = 480.dp,
    onDimensionsLoaded: ((width: Int, height: Int) -> Unit)? = null,
    onRefreshEpisode: (() -> Unit)? = null,
) {
    val strings = LocalStrings.current
    val platformContext = LocalPlatformContext.current
    var retryKey by remember(url) { mutableIntStateOf(0) }
    val initialRefreshEpoch = remember(url) { refreshEpoch }
    val isRefreshed = refreshEpoch > initialRefreshEpoch
    val imageModel = remember(url, tile, retryKey, refreshEpoch, maxBitmapSize, platformContext) {
        val isTiled = tile != null && tile.tileCount > 1
        ImageRequest.Builder(platformContext)
            .data(url)
            .readerTile(tile, sourceKey = url)
            .readerImageSizing(maxBitmapSize, allowDiskCache = isTiled)
            .apply {
                if (isTiled) {
                    memoryCacheKey(readerTileIdentity(url.toString(), tile))
                }
                if (retryKey > 0 || isRefreshed) {
                    memoryCachePolicy(CachePolicy.WRITE_ONLY)
                    if (isTiled) {
                        diskCachePolicy(CachePolicy.WRITE_ONLY)
                    }
                    // Distinct extra nonce ensures consecutive retries or refresh bumps always
                    // produce a non-equal ImageRequest that Coil re-executes.
                    extras[ReaderRefreshNonceKey] = (retryKey.toLong() shl 32) xor refreshEpoch
                    httpHeaders(
                        NetworkHeaders.Builder()
                            .set(ComicImageInterceptor.HEADER_RETRY_MODE, ComicImageInterceptor.RETRY_MODE_MANUAL)
                            .build(),
                    )
                }
            }
            .build()
    }

    SubcomposeAsyncImage(
        model = imageModel,
        contentDescription = contentDescription,
        contentScale = contentScale,
        alignment = alignment,
        modifier = modifier,
        onSuccess = { successState ->
            val img = successState.result.image
            if (img.width > 0 && img.height > 0) {
                onDimensionsLoaded?.invoke(img.width, img.height)
            }
        },
        loading = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .defaultMinSize(minHeight = minPlaceholderHeight),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(36.dp),
                    strokeWidth = 3.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        error = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .defaultMinSize(minHeight = 200.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { retryKey++ },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(16.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.BrokenImage,
                        contentDescription = strings.errorImageLoadFailed,
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
                        modifier = Modifier.size(36.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = strings.errorCannotLoadImage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "(${strings.actionRetry})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (retryKey >= 1 && onRefreshEpisode != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = strings.actionRefresh,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable { onRefreshEpisode() }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        },
        success = { successState ->
            if (half == ImageHalf.FULL) {
                SubcomposeAsyncImageContent()
            } else {
                val cropKeyUrl = url.orEmpty()
                val cachedRect = remember(half, cropKeyUrl, refreshEpoch) {
                    ReaderCropRectCache.get(cropKeyUrl, half)
                }
                val cropTarget = remember(successState.result.image) {
                    extractCropImageTarget(successState.result.image)
                }
                if (cropTarget != null) {
                    val w = cropTarget.width
                    val h = cropTarget.height
                    val regionLeft = if (half == ImageHalf.LEFT) 0 else w / 2
                    val regionRight = if (half == ImageHalf.LEFT) w / 2 else w
                    val fallbackRect = remember(regionLeft, regionRight, h) {
                        CropRect(regionLeft, 0, regionRight, h)
                    }
                    val cropRect by produceState(
                        initialValue = cachedRect ?: fallbackRect,
                        key1 = cropTarget,
                        key2 = half,
                        key3 = cropKeyUrl,
                    ) {
                        val hit = cachedRect ?: ReaderCropRectCache.get(cropKeyUrl, half)
                        if (hit != null) {
                            value = hit
                        } else {
                            val computed = withContext(Dispatchers.Default) {
                                try {
                                    cropTarget.withPixelReader { getPixelRgb ->
                                        computeContentCropRect(
                                            regionLeft = regionLeft,
                                            regionTop = 0,
                                            regionRight = regionRight,
                                            regionBottom = h,
                                            maxCropFractionX = 0.45f,
                                            maxCropFractionY = 0.20f,
                                            whiteThreshold = 225,
                                            whiteRatio = 0.95f,
                                            getPixelRgb = getPixelRgb,
                                        )
                                    } ?: fallbackRect
                                } catch (_: Exception) {
                                    fallbackRect
                                }
                            }
                            ReaderCropRectCache.put(cropKeyUrl, half, computed)
                            value = computed
                        }
                    }

                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val srcW = cropRect.width.toFloat()
                            val srcH = cropRect.height.toFloat()
                            if (srcW > 0f && srcH > 0f && size.width > 0f && size.height > 0f) {
                                val pageAspectRatio = srcW / srcH
                                val containerWidth = size.width
                                val containerHeight = size.height
                                val containerAspectRatio = containerWidth / containerHeight

                                val dstWidth: Float
                                val dstHeight: Float
                                if (containerAspectRatio > pageAspectRatio) {
                                    dstHeight = containerHeight
                                    dstWidth = dstHeight * pageAspectRatio
                                } else {
                                    dstWidth = containerWidth
                                    dstHeight = dstWidth / pageAspectRatio
                                }

                                val dstLeft = (containerWidth - dstWidth) / 2f
                                val dstTop = (containerHeight - dstHeight) / 2f

                                drawImage(
                                    image = cropTarget.imageBitmap,
                                    srcOffset = IntOffset(cropRect.left, cropRect.top),
                                    srcSize = IntSize(cropRect.width, cropRect.height),
                                    dstOffset = IntOffset(dstLeft.toInt(), dstTop.toInt()),
                                    dstSize = IntSize(dstWidth.toInt(), dstHeight.toInt()),
                                )
                            }
                        }
                    }
                } else {
                    SubcomposeAsyncImageContent()
                }
            }
        },
    )
}
