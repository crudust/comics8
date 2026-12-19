package com.comics8.desktop.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.unit.dp
import com.comics8.core.model.ReaderDomain
import com.comics8.core.model.ReaderDomain.BoundaryDirection
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import kotlin.math.abs

const val IMPORT_JS_LABEL = "Import JS File"

fun pickJsFile(dialogTitle: String = IMPORT_JS_LABEL): File? {
    val dialog = FileDialog(null as Frame?, dialogTitle, FileDialog.LOAD)
    dialog.setFilenameFilter { _, name -> name.lowercase().endsWith(".js") }
    dialog.file = "*.js"
    dialog.isVisible = true
    val dir = dialog.directory ?: return null
    val name = dialog.file ?: return null
    val file = File(dir, name)
    return file.takeIf { it.isFile }
}

private class DiscreteScrollState {
    var isLatched: Boolean = false
    var lastTriggerEpoch: Long = 0L
    var idleDeadlineMs: Long = 0L
    var idleJob: Job? = null
    var streamStartedAtTop: Boolean = false
    var streamAxis: ReaderDomain.ScrollGestureAxis = ReaderDomain.ScrollGestureAxis.UNDECIDED

    fun resetStream() {
        isLatched = false
        streamStartedAtTop = false
        streamAxis = ReaderDomain.ScrollGestureAxis.UNDECIDED
    }
}

/**
 * Discrete Trackpad / Mouse Wheel Scroll Paging Recognizer.
 * Converts continuous scroll event streams and momentum/inertia drift from macOS trackpads
 * into discrete, single-turn page transitions with guaranteed single trigger per gesture.
 *
 * Gesture ownership contract:
 * - Scroll events are observed on [PointerEventPass.Initial] so a recognised page turn / pull-to-refresh
 *   is consumed before the inner scrollable applies it (no scroll + page turn double-apply).
 * - A stream locks its dominant axis once; a vertical list stream never turns pages.
 * - Pull-to-refresh requires an upward drag that started at the top edge and works independently
 *   of whether horizontal paging [enabled] is active.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Modifier.desktopDiscreteScrollPaging(
    enabled: Boolean = true,
    isR2L: Boolean = false,
    allowVerticalWheel: Boolean = false,
    threshold: Float = ReaderDomain.SCROLL_PAGE_THRESHOLD,
    idleThreshold: Float = ReaderDomain.SCROLL_IDLE_THRESHOLD,
    cooldownMs: Long = ReaderDomain.SCROLL_LATCH_COOLDOWN_MS,
    onAdvance: () -> Unit = {},
    onRetreat: () -> Unit = {},
    onPullRefresh: (() -> Unit)? = null,
    isAtTop: () -> Boolean = { false },
): Modifier {
    val isEnabled by rememberUpdatedState(enabled)
    val currentIsR2L by rememberUpdatedState(isR2L)
    val currentOnAdvance by rememberUpdatedState(onAdvance)
    val currentOnRetreat by rememberUpdatedState(onRetreat)
    val currentOnPullRefresh by rememberUpdatedState(onPullRefresh)
    val currentIsAtTop by rememberUpdatedState(isAtTop)
    val scope = rememberCoroutineScope()
    val scrollState = remember { DiscreteScrollState() }

    DisposableEffect(scrollState) {
        onDispose {
            scrollState.idleJob?.cancel()
            scrollState.idleJob = null
        }
    }

    return this.onPointerEvent(PointerEventType.Scroll, PointerEventPass.Initial) { event ->
        if (event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed) {
            return@onPointerEvent
        }
        val pullRefreshHandler = currentOnPullRefresh
        if (!isEnabled && pullRefreshHandler == null) {
            scrollState.resetStream()
            return@onPointerEvent
        }

        val deltaX = event.changes.sumOf { it.scrollDelta.x.toDouble() }.toFloat()
        val deltaY = event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat()
        val absX = abs(deltaX)
        val absY = abs(deltaY)

        val now = System.currentTimeMillis()
        val remainingCooldown = (cooldownMs - (now - scrollState.lastTriggerEpoch)).coerceAtLeast(0L)
        scrollState.idleDeadlineMs = now + maxOf(150L, remainingCooldown)
        if (scrollState.idleJob?.isActive != true) {
            scrollState.idleJob = scope.launch {
                while (true) {
                    val waitMs = scrollState.idleDeadlineMs - System.currentTimeMillis()
                    if (waitMs <= 0L) break
                    delay(waitMs)
                }
                scrollState.resetStream()
                scrollState.idleJob = null
            }
        }

        if (scrollState.streamAxis == ReaderDomain.ScrollGestureAxis.UNDECIDED) {
            scrollState.streamAxis = ReaderDomain.resolveScrollGestureAxis(deltaX, deltaY, idleThreshold)
        }

        val isAtTopNow = currentIsAtTop()
        if (!scrollState.streamStartedAtTop && isAtTopNow) {
            scrollState.streamStartedAtTop = true
        }

        val isVerticalPull = pullRefreshHandler != null && ReaderDomain.isPullRefreshGesture(
            deltaX = deltaX,
            deltaY = deltaY,
            isStreamArmedAtTop = scrollState.streamStartedAtTop,
            isAtTop = isAtTopNow,
        )
        val isHorizontalPageTurnStream =
            scrollState.streamAxis == ReaderDomain.ScrollGestureAxis.HORIZONTAL && absX > absY

        if (!isVerticalPull) {
            if (!isEnabled) {
                if (scrollState.isLatched && scrollState.streamAxis != ReaderDomain.ScrollGestureAxis.VERTICAL) {
                    scrollState.isLatched = false
                }
                return@onPointerEvent
            }
            if (!allowVerticalWheel && !isHorizontalPageTurnStream) {
                return@onPointerEvent
            }
        }

        if (ReaderDomain.isScrollIdle(deltaX, deltaY, idleThreshold)) {
            if (now - scrollState.lastTriggerEpoch >= cooldownMs) {
                scrollState.isLatched = false
            }
            return@onPointerEvent
        }

        if (scrollState.isLatched) {
            event.changes.forEach { it.consume() }
            return@onPointerEvent
        }

        if (now - scrollState.lastTriggerEpoch < cooldownMs) {
            return@onPointerEvent
        }

        if (isVerticalPull) {
            scrollState.isLatched = true
            scrollState.lastTriggerEpoch = now
            event.changes.forEach { it.consume() }
            pullRefreshHandler.invoke()
            return@onPointerEvent
        }

        if (!isEnabled) {
            return@onPointerEvent
        }

        val direction = ReaderDomain.resolveScrollDirection(
            deltaX = deltaX,
            deltaY = deltaY,
            isR2L = currentIsR2L,
            threshold = threshold,
        ) ?: return@onPointerEvent

        scrollState.isLatched = true
        scrollState.lastTriggerEpoch = now
        event.changes.forEach { it.consume() }

        if (direction == BoundaryDirection.ADVANCE) {
            currentOnAdvance()
        } else {
            currentOnRetreat()
        }
    }
}

/**
 * Clean floating pull-to-refresh spinner for desktop lists/grids.
 */
@Composable
fun DesktopPullToRefreshIndicator(
    refreshing: Boolean,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = refreshing,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            shadowElevation = 4.dp,
            modifier = Modifier.padding(top = 12.dp).size(36.dp),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
