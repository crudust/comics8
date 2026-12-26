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
import com.comics8.core.model.DiscreteScrollLatch
import com.comics8.core.model.DiscreteScrollOutcome
import com.comics8.core.model.ReaderDomain
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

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

private class ScrollIdleTimer {
    var deadlineMs: Long = 0L
    var job: Job? = null
}

/**
 * Discrete Trackpad / Mouse Wheel Scroll Paging Recognizer.
 * Converts continuous scroll event streams and momentum/inertia drift from macOS trackpads
 * into discrete, single-turn page transitions with guaranteed single trigger per gesture.
 *
 * Gesture ownership contract:
 * - Scroll events are observed on [PointerEventPass.Initial] so a recognised page turn / pull-to-refresh
 *   is consumed before the inner scrollable applies it (no scroll + page turn double-apply).
 * - Dominant-axis locking, top-edge pull-to-refresh arming, idle unlatch, and cooldown live in [DiscreteScrollLatch].
 * - [enabled] is read synchronously at event time so zoom transitions never lag behind recomposition.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Modifier.desktopDiscreteScrollPaging(
    enabled: () -> Boolean = { true },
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
    val currentEnabled by rememberUpdatedState(enabled)
    val currentIsR2L by rememberUpdatedState(isR2L)
    val currentOnAdvance by rememberUpdatedState(onAdvance)
    val currentOnRetreat by rememberUpdatedState(onRetreat)
    val currentOnPullRefresh by rememberUpdatedState(onPullRefresh)
    val currentIsAtTop by rememberUpdatedState(isAtTop)
    val scope = rememberCoroutineScope()
    val latch = remember(threshold, idleThreshold, cooldownMs) {
        DiscreteScrollLatch(
            threshold = threshold,
            idleThreshold = idleThreshold,
            cooldownMs = cooldownMs,
        )
    }
    val idleTimer = remember(latch) { ScrollIdleTimer() }

    DisposableEffect(idleTimer) {
        onDispose {
            idleTimer.job?.cancel()
            idleTimer.job = null
        }
    }

    return this.onPointerEvent(PointerEventType.Scroll, PointerEventPass.Initial) { event ->
        if (event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed) {
            return@onPointerEvent
        }

        val pagingEnabled = currentEnabled()
        val pullRefreshHandler = currentOnPullRefresh
        val deltaX = event.changes.sumOf { it.scrollDelta.x.toDouble() }.toFloat()
        val deltaY = event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat()
        val now = System.currentTimeMillis()

        if (pagingEnabled || pullRefreshHandler != null) {
            idleTimer.deadlineMs = now + latch.idleResetWindowMs(now)
            if (idleTimer.job?.isActive != true) {
                idleTimer.job = scope.launch {
                    while (true) {
                        val waitMs = idleTimer.deadlineMs - System.currentTimeMillis()
                        if (waitMs <= 0L) break
                        delay(waitMs)
                    }
                    latch.resetStream()
                    idleTimer.job = null
                }
            }
        }

        when (
            latch.onScroll(
                deltaX = deltaX,
                deltaY = deltaY,
                nowMs = now,
                pagingEnabled = pagingEnabled,
                isR2L = currentIsR2L,
                allowVerticalWheel = allowVerticalWheel,
                pullRefreshEnabled = pullRefreshHandler != null,
                isAtTop = currentIsAtTop(),
            )
        ) {
            DiscreteScrollOutcome.PASS_THROUGH -> Unit
            DiscreteScrollOutcome.CONSUME_LATCHED -> {
                event.changes.forEach { it.consume() }
            }
            DiscreteScrollOutcome.PULL_REFRESH -> {
                event.changes.forEach { it.consume() }
                pullRefreshHandler?.invoke()
            }
            DiscreteScrollOutcome.ADVANCE -> {
                event.changes.forEach { it.consume() }
                currentOnAdvance()
            }
            DiscreteScrollOutcome.RETREAT -> {
                event.changes.forEach { it.consume() }
                currentOnRetreat()
            }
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
