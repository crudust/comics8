package com.comics8.shared.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal actual fun Modifier.platformZoomModifier(
    zoomState: ZoomableState,
    trackpadPinchEnabled: Boolean,
    allowVerticalOverflowScroll: Boolean,
    onScaleChanged: ((Float) -> Unit)?,
): Modifier = this
