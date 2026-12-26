package com.comics8.shared.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

data class ZoomTransformState(
    val scale: Float,
    val offset: Offset,
)

/**
 * Computes the next scale and clamped pan offset when zooming by [zoomFactor] around
 * [focalPoint] (in local [ZoomableBox] pixel coordinates, or container center when null).
 */
fun applyZoomChange(
    currentScale: Float,
    currentOffset: Offset,
    zoomFactor: Float,
    containerSize: IntSize,
    focalPoint: Offset? = null,
    minScale: Float = 1f,
    maxScale: Float = 5f,
    snapResetThreshold: Float = 1.02f,
): ZoomTransformState {
    if (!zoomFactor.isFinite() || zoomFactor <= 0f) {
        return ZoomTransformState(currentScale, currentOffset)
    }
    val newScale = (currentScale * zoomFactor).coerceIn(minScale, maxScale)
    if (newScale <= snapResetThreshold) {
        return ZoomTransformState(minScale, Offset.Zero)
    }
    val safeOldScale = currentScale.coerceAtLeast(minScale)
    val scaleRatio = newScale / safeOldScale
    val center = Offset(containerSize.width / 2f, containerSize.height / 2f)
    val relativeFocal = if (focalPoint != null) focalPoint - center else Offset.Zero
    val unclampedX = currentOffset.x * scaleRatio + relativeFocal.x * (1f - scaleRatio)
    val unclampedY = currentOffset.y * scaleRatio + relativeFocal.y * (1f - scaleRatio)
    val maxX = (containerSize.width * (newScale - 1f)) / 2f
    val maxY = (containerSize.height * (newScale - 1f)) / 2f
    return ZoomTransformState(
        scale = newScale,
        offset = Offset(
            if (maxX <= 0f) 0f else unclampedX.coerceIn(-maxX, maxX),
            if (maxY <= 0f) 0f else unclampedY.coerceIn(-maxY, maxY),
        ),
    )
}

@Stable
class ZoomableState internal constructor() {
    var scale by mutableFloatStateOf(1f)
        internal set
    var offset by mutableStateOf(Offset.Zero)
        internal set
    var containerSize by mutableStateOf(IntSize.Zero)
        internal set

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    fun zoomBy(zoomFactor: Float, focalPoint: Offset? = null): Boolean {
        val next = applyZoomChange(
            currentScale = scale,
            currentOffset = offset,
            zoomFactor = zoomFactor,
            containerSize = containerSize,
            focalPoint = focalPoint,
        )
        val changed = next.scale != scale
        scale = next.scale
        offset = next.offset
        return changed
    }

    fun panBy(deltaX: Float, deltaY: Float): Boolean {
        if (scale <= 1.05f) return false
        val prev = offset
        val maxX = (containerSize.width * (scale - 1f)) / 2f
        val maxY = (containerSize.height * (scale - 1f)) / 2f
        val next = Offset(
            if (maxX <= 0f) 0f else (offset.x + deltaX).coerceIn(-maxX, maxX),
            if (maxY <= 0f) 0f else (offset.y + deltaY).coerceIn(-maxY, maxY),
        )
        offset = next
        return next != prev
    }

    fun applyPinchAndPan(zoomChange: Float, panChange: Offset) {
        val newScale = (scale * zoomChange).coerceIn(1f, 5f)
        if (newScale <= 1.02f) {
            reset()
        } else {
            scale = newScale
            val maxX = (containerSize.width * (newScale - 1f)) / 2f
            val maxY = (containerSize.height * (newScale - 1f)) / 2f
            offset = Offset(
                if (maxX <= 0f) 0f else (offset.x + panChange.x).coerceIn(-maxX, maxX),
                if (maxY <= 0f) 0f else (offset.y + panChange.y).coerceIn(-maxY, maxY),
            )
        }
    }

    fun toggleDoubleTapZoom(focalPoint: Offset) {
        if (scale > 1.05f) {
            reset()
        } else {
            zoomBy(2.5f / scale.coerceAtLeast(1f), focalPoint = focalPoint)
        }
    }
}

@Composable
fun rememberZoomableState(resetKey: Any? = null): ZoomableState =
    remember(resetKey) { ZoomableState() }

@Composable
internal expect fun Modifier.platformZoomModifier(
    zoomState: ZoomableState,
    trackpadPinchEnabled: Boolean,
    allowVerticalOverflowScroll: Boolean,
    onScaleChanged: ((Float) -> Unit)?,
): Modifier

internal enum class TapClassification {
    IMMEDIATE_SINGLE_TAP,
    WAIT_FOR_DOUBLE_TAP,
    DOUBLE_TAP,
}

internal fun shouldDetectDoubleTapZoom(
    doubleTapZoomEnabled: Boolean,
    pointerType: PointerType,
): Boolean = doubleTapZoomEnabled && pointerType != PointerType.Mouse

internal fun classifyTap(
    doubleTapZoomEnabled: Boolean,
    pointerType: PointerType,
    nowMs: Long,
    lastTapTimeMs: Long,
    tapPos: Offset,
    lastTapPos: Offset,
    doubleTapTimeoutMs: Long,
    doubleTapSlopPx: Float,
): TapClassification {
    if (!shouldDetectDoubleTapZoom(doubleTapZoomEnabled, pointerType)) {
        return TapClassification.IMMEDIATE_SINGLE_TAP
    }
    val isDoubleTap = (nowMs - lastTapTimeMs < doubleTapTimeoutMs) &&
        (abs(tapPos.x - lastTapPos.x) < doubleTapSlopPx &&
            abs(tapPos.y - lastTapPos.y) < doubleTapSlopPx)
    return if (isDoubleTap) TapClassification.DOUBLE_TAP else TapClassification.WAIT_FOR_DOUBLE_TAP
}

private class TapTrackingState {
    var lastTapTime: Long = 0L
    var lastTapPos: Offset = Offset.Zero
    var pendingTapJob: Job? = null

    fun cancelPendingTap() {
        pendingTapJob?.cancel()
        pendingTapJob = null
    }
}

@Composable
fun ZoomableBox(
    modifier: Modifier = Modifier,
    resetKey: Any? = null,
    state: ZoomableState = rememberZoomableState(resetKey),
    trackpadPinchEnabled: Boolean = false,
    allowVerticalOverflowScroll: Boolean = false,
    doubleTapZoomEnabled: Boolean = true,
    contentAlignment: Alignment = Alignment.Center,
    onTap: ((Offset, IntSize) -> Unit)? = null,
    onScaleChanged: ((Float) -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnScaleChanged by rememberUpdatedState(onScaleChanged)
    val currentAllowVerticalOverflow by rememberUpdatedState(allowVerticalOverflowScroll)
    val currentDoubleTapZoomEnabled by rememberUpdatedState(doubleTapZoomEnabled)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val viewConfiguration = LocalViewConfiguration.current
    val touchSlopPx = viewConfiguration.touchSlop
    val doubleTapSlopPx = remember(density) { with(density) { 40.dp.toPx() } }
    val doubleTapTimeoutMs = remember(viewConfiguration) {
        viewConfiguration.doubleTapTimeoutMillis.coerceIn(180L, 300L)
    }
    val tapState = remember(resetKey) { TapTrackingState() }

    DisposableEffect(tapState) {
        onDispose { tapState.cancelPendingTap() }
    }

    LaunchedEffect(resetKey, state) {
        tapState.cancelPendingTap()
        state.reset()
        currentOnScaleChanged?.invoke(1f)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { state.containerSize = it }
            .platformZoomModifier(
                zoomState = state,
                trackpadPinchEnabled = trackpadPinchEnabled,
                allowVerticalOverflowScroll = allowVerticalOverflowScroll,
                onScaleChanged = onScaleChanged,
            )
            .pointerInput(resetKey, state, touchSlopPx, doubleTapSlopPx, doubleTapTimeoutMs) {
                awaitEachGesture {
                    val down = awaitFirstDown(pass = PointerEventPass.Initial, requireUnconsumed = false)
                    val isNonPrimaryMouseClick =
                        down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed
                    val downTime = System.currentTimeMillis()
                    val downPos = down.position
                    var isTap = !isNonPrimaryMouseClick
                    var isMultiTouch = false
                    var totalDragX = 0f
                    var totalDragY = 0f
                    var consumedByChild = false

                    do {
                        val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                        if (event.changes.size > 1) {
                            isMultiTouch = true
                            isTap = false
                            tapState.cancelPendingTap()
                        }

                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        totalDragX += panChange.x
                        totalDragY += panChange.y

                        if (abs(totalDragX) > touchSlopPx || abs(totalDragY) > touchSlopPx || zoomChange != 1f) {
                            isTap = false
                            tapState.cancelPendingTap()
                        }

                        val isZoomGesture = zoomChange != 1f || isMultiTouch
                        val isZoomedPan = state.scale > 1.05f && !isTap
                        if (isZoomGesture || isZoomedPan) {
                            val prevOffset = state.offset
                            state.applyPinchAndPan(zoomChange, panChange)
                            currentOnScaleChanged?.invoke(state.scale)
                            val offsetChanged = state.offset != prevOffset
                            val shouldConsume = isZoomGesture ||
                                !currentAllowVerticalOverflow ||
                                offsetChanged ||
                                abs(panChange.x) >= abs(panChange.y)
                            if (shouldConsume) {
                                event.changes.forEach { it.consume() }
                            }
                        }

                        if (event.changes.none { it.pressed }) {
                            val finalEvent = awaitPointerEvent(pass = PointerEventPass.Final)
                            consumedByChild = finalEvent.changes.any { it.isConsumed }
                        }
                    } while (event.changes.any { it.pressed })

                    val duration = System.currentTimeMillis() - downTime
                    if (isTap && !isMultiTouch && !consumedByChild && duration < 500L) {
                        val now = System.currentTimeMillis()
                        when (
                            classifyTap(
                                doubleTapZoomEnabled = currentDoubleTapZoomEnabled,
                                pointerType = down.type,
                                nowMs = now,
                                lastTapTimeMs = tapState.lastTapTime,
                                tapPos = downPos,
                                lastTapPos = tapState.lastTapPos,
                                doubleTapTimeoutMs = doubleTapTimeoutMs,
                                doubleTapSlopPx = doubleTapSlopPx,
                            )
                        ) {
                            TapClassification.IMMEDIATE_SINGLE_TAP -> {
                                tapState.cancelPendingTap()
                                tapState.lastTapTime = 0L
                                currentOnTap?.invoke(downPos, state.containerSize)
                            }
                            TapClassification.DOUBLE_TAP -> {
                                tapState.cancelPendingTap()
                                tapState.lastTapTime = 0L
                                state.toggleDoubleTapZoom(downPos)
                                currentOnScaleChanged?.invoke(state.scale)
                            }
                            TapClassification.WAIT_FOR_DOUBLE_TAP -> {
                                tapState.lastTapTime = now
                                tapState.lastTapPos = downPos
                                tapState.cancelPendingTap()
                                if (currentOnTap != null) {
                                    val tapPos = downPos
                                    val containerSz = state.containerSize
                                    tapState.pendingTapJob = scope.launch {
                                        delay(doubleTapTimeoutMs)
                                        tapState.pendingTapJob = null
                                        currentOnTap?.invoke(tapPos, containerSz)
                                    }
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = contentAlignment,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = state.scale
                    scaleY = state.scale
                    translationX = state.offset.x
                    translationY = state.offset.y
                    clip = true
                },
            contentAlignment = contentAlignment,
        ) {
            content()
        }
    }
}
