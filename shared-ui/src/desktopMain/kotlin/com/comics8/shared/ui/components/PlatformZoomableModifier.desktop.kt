package com.comics8.shared.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import kotlin.math.abs

private class PointerPosHolder {
    var value: Offset? = null
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun Modifier.platformZoomModifier(
    zoomState: ZoomableState,
    trackpadPinchEnabled: Boolean,
    allowVerticalOverflowScroll: Boolean,
    onScaleChanged: ((Float) -> Unit)?,
): Modifier {
    val lastPointerPos = remember { PointerPosHolder() }
    val currentOnScaleChanged by rememberUpdatedState(onScaleChanged)
    val currentAllowVerticalOverflow by rememberUpdatedState(allowVerticalOverflowScroll)
    val pinchDispatcher = LocalTrackpadPinchDispatcher.current

    val pinchHandler = rememberUpdatedState<(Double) -> Boolean> { magnificationDelta ->
        val zoomFactor = (1.0 + magnificationDelta).toFloat().coerceIn(0.5f, 2.0f)
        if (zoomState.zoomBy(zoomFactor, focalPoint = lastPointerPos.value)) {
            currentOnScaleChanged?.invoke(zoomState.scale)
        }
        true
    }
    val stablePinchRegistration = remember {
        { delta: Double -> pinchHandler.value(delta) }
    }

    DisposableEffect(pinchDispatcher, trackpadPinchEnabled) {
        if (pinchDispatcher != null && trackpadPinchEnabled) {
            pinchDispatcher.register(stablePinchRegistration)
            onDispose { pinchDispatcher.unregister(stablePinchRegistration) }
        } else {
            onDispose {}
        }
    }

    return this
        .onPointerEvent(PointerEventType.Enter, PointerEventPass.Initial) { event ->
            lastPointerPos.value = event.changes.firstOrNull()?.position
        }
        .onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) { event ->
            lastPointerPos.value = event.changes.firstOrNull()?.position
        }
        .onPointerEvent(PointerEventType.Exit, PointerEventPass.Initial) {
            lastPointerPos.value = null
        }
        // Intercept zoom and zoomed pan on Initial pass so inner scrollables (e.g. webtoon LazyColumn)
        // never double-scroll while Ctrl/Meta+scrolling or panning a zoomed viewport.
        .onPointerEvent(PointerEventType.Scroll, PointerEventPass.Initial) { event ->
            val isZoomModifier = event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed
            if (isZoomModifier) {
                val scrollDelta = event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat()
                if (scrollDelta != 0f) {
                    val zoomFactor = if (scrollDelta < 0f) 1.15f else 0.85f
                    zoomState.zoomBy(
                        zoomFactor = zoomFactor,
                        focalPoint = event.changes.firstOrNull()?.position ?: lastPointerPos.value,
                    )
                    currentOnScaleChanged?.invoke(zoomState.scale)
                    event.changes.forEach { it.consume() }
                }
            } else if (zoomState.scale > 1.05f) {
                val deltaX = event.changes.sumOf { it.scrollDelta.x.toDouble() }.toFloat() * -24f
                val deltaY = event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat() * -24f
                val moved = zoomState.panBy(deltaX, deltaY)
                val shouldConsume = !currentAllowVerticalOverflow || moved || abs(deltaX) >= abs(deltaY)
                if (shouldConsume) {
                    event.changes.forEach { it.consume() }
                }
            }
        }
}
