package com.comics8.shared.ui.reader

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.comics8.core.model.PageTapZone
import com.comics8.core.model.ReaderDomain
import com.comics8.core.model.ReaderTapAction
import com.comics8.core.model.resolveReaderTapAction
import com.comics8.shared.ui.components.StackEventDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Stack-ordered command hub that routes external viewer navigation commands
 * (desktop keyboard shortcuts, Android volume keys) to the currently active reader pane.
 */
class ReaderNavController : StackEventDispatcher<ReaderDomain.BoundaryDirection>() {
    fun advance(): Boolean = dispatch(ReaderDomain.BoundaryDirection.ADVANCE)

    fun retreat(): Boolean = dispatch(ReaderDomain.BoundaryDirection.RETREAT)

    fun navigate(direction: ReaderDomain.BoundaryDirection): Boolean = dispatch(direction)
}

/**
 * Gesture-facing contract exposed by the paged reader layout to platform modifiers
 * (desktop wheel latch, Android edge swipe). [isZoomed] is read synchronously at event time.
 */
class ReaderPagedGestureContext(
    val pagerState: PagerState,
    val isR2L: Boolean,
    val isZoomed: () -> Boolean,
    val onAdvance: () -> Unit,
    val onRetreat: () -> Unit,
)

/**
 * Owns paged-reader transient navigation UI state (overlay visibility, episode-boundary prompts,
 * zoom state, and boundary navigation transitions) independently of Compose layout rendering.
 */
@Stable
class PagedReaderNavigator(
    private val scope: CoroutineScope,
    private val promptDurationMs: Long = 3000L,
) {
    var controlsVisible by mutableStateOf(false)
        private set
    var nextPromptVisible by mutableStateOf(false)
        private set
    var prevPromptVisible by mutableStateOf(false)
        private set
    var isCurrentPageZoomed by mutableStateOf(false)
        private set

    private var promptJob: Job? = null

    fun onPageChanged() {
        dismissPrompts()
        isCurrentPageZoomed = false
    }

    fun onScrollStarted() {
        controlsVisible = false
    }

    fun onScaleChanged(isActivePage: Boolean, scale: Float) {
        if (isActivePage) {
            isCurrentPageZoomed = scale > 1.05f
        }
    }

    fun dismissPrompts() {
        promptJob?.cancel()
        promptJob = null
        nextPromptVisible = false
        prevPromptVisible = false
    }

    fun toggleControls() {
        controlsVisible = !controlsVisible
        dismissPrompts()
    }

    fun navigate(
        direction: ReaderDomain.BoundaryDirection,
        currentPage: Int,
        totalPages: Int,
        isScrollInProgress: Boolean,
        hasNextEpisode: Boolean,
        hasPrevEpisode: Boolean,
        onAnimateToPage: suspend (Int) -> Unit,
        onOpenNextEpisode: () -> Unit,
        onOpenPrevEpisode: () -> Unit,
        onCloseReader: () -> Unit,
    ) {
        controlsVisible = false
        val isPromptActive = when (direction) {
            ReaderDomain.BoundaryDirection.ADVANCE -> nextPromptVisible
            ReaderDomain.BoundaryDirection.RETREAT -> prevPromptVisible
        }
        when (
            val decision = ReaderDomain.resolveBoundaryDecision(
                currentPage = currentPage,
                totalPages = totalPages,
                direction = direction,
                isPromptActive = isPromptActive,
            )
        ) {
            is ReaderDomain.BoundaryDecision.PageTurn -> {
                if (!isScrollInProgress) {
                    dismissPrompts()
                    scope.launch { onAnimateToPage(decision.targetPage) }
                }
            }
            is ReaderDomain.BoundaryDecision.ShowPrompt -> {
                val isAdvance = direction == ReaderDomain.BoundaryDirection.ADVANCE
                promptJob?.cancel()
                nextPromptVisible = isAdvance
                prevPromptVisible = !isAdvance
                promptJob = scope.launch {
                    delay(promptDurationMs)
                    if (isAdvance) nextPromptVisible = false else prevPromptVisible = false
                    promptJob = null
                }
            }
            is ReaderDomain.BoundaryDecision.ConfirmNavigate -> {
                dismissPrompts()
                when (direction) {
                    ReaderDomain.BoundaryDirection.ADVANCE -> {
                        if (hasNextEpisode) onOpenNextEpisode() else onCloseReader()
                    }
                    ReaderDomain.BoundaryDirection.RETREAT -> {
                        if (hasPrevEpisode) onOpenPrevEpisode() else onCloseReader()
                    }
                }
            }
        }
    }

    fun handleTap(
        tapX: Float,
        viewportWidth: Float,
        isR2L: Boolean,
        pageTapZone: PageTapZone,
        respectTapZonePreference: Boolean,
        onAdvance: () -> Unit,
        onRetreat: () -> Unit,
    ) {
        when (
            resolveReaderTapAction(
                tapX = tapX,
                viewportWidth = viewportWidth,
                isR2L = isR2L,
                pageTapZone = pageTapZone,
                respectTapZonePreference = respectTapZonePreference,
            )
        ) {
            ReaderTapAction.ADVANCE -> onAdvance()
            ReaderTapAction.RETREAT -> onRetreat()
            ReaderTapAction.TOGGLE_CONTROLS -> toggleControls()
        }
    }

    fun dispose() {
        promptJob?.cancel()
        promptJob = null
    }
}
