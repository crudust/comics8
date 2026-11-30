package com.comics8.desktop.ui.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.unit.IntSize
import com.comics8.shared.ui.components.ZoomableBox as SharedZoomableBox
import com.comics8.shared.ui.components.rememberZoomableState

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ZoomableBox(
    modifier: Modifier = Modifier,
    resetKey: Any? = null,
    trackpadPinchEnabled: Boolean = false,
    contentAlignment: Alignment = Alignment.Center,
    onTap: ((Offset, IntSize) -> Unit)? = null,
    onScaleChanged: ((Float) -> Unit)? = null,
    content: @Composable BoxScope.(scale: Float) -> Unit,
) {
    val zoomState = rememberZoomableState(resetKey)
    var lastPointerPos by remember { mutableStateOf<Offset?>(null) }
    val currentOnScaleChanged by rememberUpdatedState(onScaleChanged)
    val pinchDispatcher = LocalTrackpadPinchDispatcher.current

    val pinchHandler = rememberUpdatedState<(Double) -> Boolean> { magnificationDelta ->
        val zoomFactor = (1.0 + magnificationDelta).toFloat().coerceIn(0.5f, 2.0f)
        if (zoomState.zoomBy(zoomFactor, focalPoint = lastPointerPos)) {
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

    val desktopPointerModifier = Modifier
        .onPointerEvent(PointerEventType.Enter, PointerEventPass.Initial) { event ->
            lastPointerPos = event.changes.firstOrNull()?.position
        }
        .onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) { event ->
            lastPointerPos = event.changes.firstOrNull()?.position
        }
        .onPointerEvent(PointerEventType.Exit, PointerEventPass.Initial) {
            lastPointerPos = null
        }
        .onPointerEvent(PointerEventType.Scroll) { event ->
            val isZoomModifier = event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed
            if (isZoomModifier) {
                val scrollDelta = event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat()
                if (scrollDelta != 0f) {
                    val zoomFactor = if (scrollDelta < 0) 1.15f else 0.85f
                    zoomState.zoomBy(
                        zoomFactor = zoomFactor,
                        focalPoint = event.changes.firstOrNull()?.position ?: lastPointerPos,
                    )
                    currentOnScaleChanged?.invoke(zoomState.scale)
                    event.changes.forEach { it.consume() }
                }
            } else if (zoomState.scale > 1.05f) {
                val deltaX = event.changes.sumOf { it.scrollDelta.x.toDouble() }.toFloat() * -24f
                val deltaY = event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat() * -24f
                zoomState.panBy(deltaX, deltaY)
                event.changes.forEach { it.consume() }
            }
        }

    SharedZoomableBox(
        modifier = modifier.then(desktopPointerModifier),
        resetKey = resetKey,
        state = zoomState,
        contentAlignment = contentAlignment,
        onTap = onTap,
        onScaleChanged = onScaleChanged,
        content = content,
    )
}
