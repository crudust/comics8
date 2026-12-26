package com.comics8.core.model

import kotlin.math.abs

const val READER_TAP_EDGE_FRACTION = 0.35f

enum class ReaderTapAction {
    ADVANCE,
    RETREAT,
    TOGGLE_CONTROLS,
}

fun resolveReaderTapAction(
    tapX: Float,
    viewportWidth: Float,
    isR2L: Boolean,
    pageTapZone: PageTapZone,
    respectTapZonePreference: Boolean,
    edgeFraction: Float = READER_TAP_EDGE_FRACTION,
): ReaderTapAction {
    if (viewportWidth <= 0f) return ReaderTapAction.TOGGLE_CONTROLS
    val isNextOnLeft = if (respectTapZonePreference) {
        when (pageTapZone) {
            PageTapZone.FOLLOW_DIRECTION -> isR2L
            PageTapZone.LEFT_NEXT -> true
            PageTapZone.RIGHT_NEXT -> false
        }
    } else {
        isR2L
    }
    return when {
        tapX < viewportWidth * edgeFraction -> if (isNextOnLeft) ReaderTapAction.ADVANCE else ReaderTapAction.RETREAT
        tapX > viewportWidth * (1f - edgeFraction) -> if (isNextOnLeft) ReaderTapAction.RETREAT else ReaderTapAction.ADVANCE
        else -> ReaderTapAction.TOGGLE_CONTROLS
    }
}

fun resolveEdgeSwipeDirection(
    netDragX: Float,
    netDragY: Float,
    velocityX: Float,
    isR2L: Boolean,
    isAtStart: Boolean,
    isAtEnd: Boolean,
    dragThresholdPx: Float,
    minDragForFlingPx: Float,
    velocityThresholdPx: Float,
): ReaderDomain.BoundaryDirection? {
    if (abs(netDragY) > abs(netDragX)) return null

    val forwardDrag = if (isR2L) netDragX else -netDragX
    val backwardDrag = -forwardDrag
    val forwardVelocity = if (isR2L) velocityX else -velocityX
    val backwardVelocity = -forwardVelocity

    val isForwardTriggered = forwardDrag >= dragThresholdPx ||
        (forwardDrag >= minDragForFlingPx && forwardVelocity >= velocityThresholdPx)
    val isBackwardTriggered = backwardDrag >= dragThresholdPx ||
        (backwardDrag >= minDragForFlingPx && backwardVelocity >= velocityThresholdPx)

    return when {
        isAtEnd && isForwardTriggered -> ReaderDomain.BoundaryDirection.ADVANCE
        isAtStart && isBackwardTriggered -> ReaderDomain.BoundaryDirection.RETREAT
        else -> null
    }
}

enum class DiscreteScrollOutcome {
    PASS_THROUGH,
    CONSUME_LATCHED,
    ADVANCE,
    RETREAT,
    PULL_REFRESH,
}

/**
 * Stateful discrete recognizer for trackpad and mouse-wheel scroll streams.
 * Guarantees at most one page turn or pull-to-refresh action per physical gesture stream.
 */
class DiscreteScrollLatch(
    private val threshold: Float = ReaderDomain.SCROLL_PAGE_THRESHOLD,
    private val idleThreshold: Float = ReaderDomain.SCROLL_IDLE_THRESHOLD,
    private val cooldownMs: Long = ReaderDomain.SCROLL_LATCH_COOLDOWN_MS,
) {
    var isLatched: Boolean = false
        private set
    var lastTriggerEpochMs: Long = 0L
        private set
    var streamStartedAtTop: Boolean = false
        private set
    var streamAxis: ReaderDomain.ScrollGestureAxis = ReaderDomain.ScrollGestureAxis.UNDECIDED
        private set

    fun resetStream() {
        isLatched = false
        streamStartedAtTop = false
        streamAxis = ReaderDomain.ScrollGestureAxis.UNDECIDED
    }

    fun idleResetWindowMs(nowMs: Long): Long {
        val remainingCooldown = (cooldownMs - (nowMs - lastTriggerEpochMs)).coerceAtLeast(0L)
        return maxOf(150L, remainingCooldown)
    }

    fun onScroll(
        deltaX: Float,
        deltaY: Float,
        nowMs: Long,
        pagingEnabled: Boolean,
        isR2L: Boolean,
        allowVerticalWheel: Boolean,
        pullRefreshEnabled: Boolean,
        isAtTop: Boolean,
    ): DiscreteScrollOutcome {
        if (!pagingEnabled && !pullRefreshEnabled) {
            resetStream()
            return DiscreteScrollOutcome.PASS_THROUGH
        }

        if (streamAxis == ReaderDomain.ScrollGestureAxis.UNDECIDED) {
            streamAxis = ReaderDomain.resolveScrollGestureAxis(deltaX, deltaY, idleThreshold)
        }

        if (!streamStartedAtTop && isAtTop) {
            streamStartedAtTop = true
        }

        val absX = abs(deltaX)
        val absY = abs(deltaY)
        val isVerticalPull = pullRefreshEnabled && ReaderDomain.isPullRefreshGesture(
            deltaX = deltaX,
            deltaY = deltaY,
            isStreamArmedAtTop = streamStartedAtTop,
            isAtTop = isAtTop,
        )
        val isHorizontalPageTurnStream =
            streamAxis == ReaderDomain.ScrollGestureAxis.HORIZONTAL && absX > absY

        if (!isVerticalPull) {
            if (!pagingEnabled) {
                if (isLatched && streamAxis != ReaderDomain.ScrollGestureAxis.VERTICAL) {
                    isLatched = false
                }
                return DiscreteScrollOutcome.PASS_THROUGH
            }
            if (!allowVerticalWheel && !isHorizontalPageTurnStream) {
                return DiscreteScrollOutcome.PASS_THROUGH
            }
        }

        if (ReaderDomain.isScrollIdle(deltaX, deltaY, idleThreshold)) {
            if (nowMs - lastTriggerEpochMs >= cooldownMs) {
                isLatched = false
            }
            return DiscreteScrollOutcome.PASS_THROUGH
        }

        if (isLatched) {
            return DiscreteScrollOutcome.CONSUME_LATCHED
        }

        if (nowMs - lastTriggerEpochMs < cooldownMs) {
            return DiscreteScrollOutcome.PASS_THROUGH
        }

        if (isVerticalPull) {
            isLatched = true
            lastTriggerEpochMs = nowMs
            return DiscreteScrollOutcome.PULL_REFRESH
        }

        if (!pagingEnabled) {
            return DiscreteScrollOutcome.PASS_THROUGH
        }

        val direction = ReaderDomain.resolveScrollDirection(
            deltaX = deltaX,
            deltaY = deltaY,
            isR2L = isR2L,
            threshold = threshold,
        ) ?: return DiscreteScrollOutcome.PASS_THROUGH

        isLatched = true
        lastTriggerEpochMs = nowMs
        return if (direction == ReaderDomain.BoundaryDirection.ADVANCE) {
            DiscreteScrollOutcome.ADVANCE
        } else {
            DiscreteScrollOutcome.RETREAT
        }
    }
}
