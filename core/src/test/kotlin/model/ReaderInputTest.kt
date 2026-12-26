package com.comics8.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ReaderInputTest {
    @Test
    fun resolveReaderTapActionRespectsDirectionTapZoneAndViewport() {
        assertThat(
            resolveReaderTapAction(
                tapX = 100f,
                viewportWidth = 1000f,
                isR2L = false,
                pageTapZone = PageTapZone.FOLLOW_DIRECTION,
                respectTapZonePreference = true,
            ),
        ).isEqualTo(ReaderTapAction.RETREAT)
        assertThat(
            resolveReaderTapAction(
                tapX = 900f,
                viewportWidth = 1000f,
                isR2L = false,
                pageTapZone = PageTapZone.FOLLOW_DIRECTION,
                respectTapZonePreference = true,
            ),
        ).isEqualTo(ReaderTapAction.ADVANCE)
        assertThat(
            resolveReaderTapAction(
                tapX = 500f,
                viewportWidth = 1000f,
                isR2L = false,
                pageTapZone = PageTapZone.FOLLOW_DIRECTION,
                respectTapZonePreference = true,
            ),
        ).isEqualTo(ReaderTapAction.TOGGLE_CONTROLS)

        // R2L flips left/right when following direction
        assertThat(
            resolveReaderTapAction(
                tapX = 100f,
                viewportWidth = 1000f,
                isR2L = true,
                pageTapZone = PageTapZone.FOLLOW_DIRECTION,
                respectTapZonePreference = true,
            ),
        ).isEqualTo(ReaderTapAction.ADVANCE)
        assertThat(
            resolveReaderTapAction(
                tapX = 900f,
                viewportWidth = 1000f,
                isR2L = true,
                pageTapZone = PageTapZone.FOLLOW_DIRECTION,
                respectTapZonePreference = true,
            ),
        ).isEqualTo(ReaderTapAction.RETREAT)

        // Explicit LEFT_NEXT / RIGHT_NEXT overrides reading direction when respected
        assertThat(
            resolveReaderTapAction(
                tapX = 100f,
                viewportWidth = 1000f,
                isR2L = false,
                pageTapZone = PageTapZone.LEFT_NEXT,
                respectTapZonePreference = true,
            ),
        ).isEqualTo(ReaderTapAction.ADVANCE)
        assertThat(
            resolveReaderTapAction(
                tapX = 100f,
                viewportWidth = 1000f,
                isR2L = true,
                pageTapZone = PageTapZone.RIGHT_NEXT,
                respectTapZonePreference = true,
            ),
        ).isEqualTo(ReaderTapAction.RETREAT)

        // When preference is ignored, reading direction always wins
        assertThat(
            resolveReaderTapAction(
                tapX = 100f,
                viewportWidth = 1000f,
                isR2L = false,
                pageTapZone = PageTapZone.LEFT_NEXT,
                respectTapZonePreference = false,
            ),
        ).isEqualTo(ReaderTapAction.RETREAT)
        assertThat(
            resolveReaderTapAction(
                tapX = 100f,
                viewportWidth = 1000f,
                isR2L = true,
                pageTapZone = PageTapZone.RIGHT_NEXT,
                respectTapZonePreference = false,
            ),
        ).isEqualTo(ReaderTapAction.ADVANCE)

        // Zero or negative viewport width falls back safely to toggling controls
        assertThat(
            resolveReaderTapAction(
                tapX = 0f,
                viewportWidth = 0f,
                isR2L = false,
                pageTapZone = PageTapZone.FOLLOW_DIRECTION,
                respectTapZonePreference = true,
            ),
        ).isEqualTo(ReaderTapAction.TOGGLE_CONTROLS)
    }

    @Test
    fun resolveEdgeSwipeDirectionHandlesDirectionEdgesDragAndFling() {
        // LTR: dragging left (negative X) is forward; dragging right (positive X) is backward
        assertThat(
            resolveEdgeSwipeDirection(
                netDragX = -50f,
                netDragY = 5f,
                velocityX = 0f,
                isR2L = false,
                isAtStart = false,
                isAtEnd = true,
                dragThresholdPx = 40f,
                minDragForFlingPx = 16f,
                velocityThresholdPx = 350f,
            ),
        ).isEqualTo(ReaderDomain.BoundaryDirection.ADVANCE)

        assertThat(
            resolveEdgeSwipeDirection(
                netDragX = 50f,
                netDragY = 5f,
                velocityX = 0f,
                isR2L = false,
                isAtStart = true,
                isAtEnd = false,
                dragThresholdPx = 40f,
                minDragForFlingPx = 16f,
                velocityThresholdPx = 350f,
            ),
        ).isEqualTo(ReaderDomain.BoundaryDirection.RETREAT)

        // R2L: dragging right (positive X) is forward; short drag with high fling velocity triggers
        assertThat(
            resolveEdgeSwipeDirection(
                netDragX = 20f,
                netDragY = 2f,
                velocityX = 400f,
                isR2L = true,
                isAtStart = false,
                isAtEnd = true,
                dragThresholdPx = 40f,
                minDragForFlingPx = 16f,
                velocityThresholdPx = 350f,
            ),
        ).isEqualTo(ReaderDomain.BoundaryDirection.ADVANCE)

        // Middle page never triggers edge swipe
        assertThat(
            resolveEdgeSwipeDirection(
                netDragX = -80f,
                netDragY = 0f,
                velocityX = -500f,
                isR2L = false,
                isAtStart = false,
                isAtEnd = false,
                dragThresholdPx = 40f,
                minDragForFlingPx = 16f,
                velocityThresholdPx = 350f,
            ),
        ).isNull()

        // Vertical-dominant drag is rejected
        assertThat(
            resolveEdgeSwipeDirection(
                netDragX = -50f,
                netDragY = 60f,
                velocityX = -500f,
                isR2L = false,
                isAtStart = true,
                isAtEnd = true,
                dragThresholdPx = 40f,
                minDragForFlingPx = 16f,
                velocityThresholdPx = 350f,
            ),
        ).isNull()
    }

    @Test
    fun discreteScrollLatchLocksAxisLatchesSingleTurnAndConsumesInertia() {
        val latch = DiscreteScrollLatch(threshold = 1.0f, idleThreshold = 0.2f, cooldownMs = 350L)

        // First horizontal scroll advances once and latches
        assertThat(
            latch.onScroll(
                deltaX = 2.0f,
                deltaY = 0.0f,
                nowMs = 1000L,
                pagingEnabled = true,
                isR2L = false,
                allowVerticalWheel = false,
                pullRefreshEnabled = false,
                isAtTop = false,
            ),
        ).isEqualTo(DiscreteScrollOutcome.ADVANCE)
        assertThat(latch.isLatched).isTrue()
        assertThat(latch.streamAxis).isEqualTo(ReaderDomain.ScrollGestureAxis.HORIZONTAL)

        // Momentum/inertia events during the same gesture are consumed without turning again
        assertThat(
            latch.onScroll(
                deltaX = 1.5f,
                deltaY = 0.0f,
                nowMs = 1100L,
                pagingEnabled = true,
                isR2L = false,
                allowVerticalWheel = false,
                pullRefreshEnabled = false,
                isAtTop = false,
            ),
        ).isEqualTo(DiscreteScrollOutcome.CONSUME_LATCHED)

        // Idle event before cooldown expires does not unlatch
        assertThat(
            latch.onScroll(
                deltaX = 0.05f,
                deltaY = 0.0f,
                nowMs = 1200L,
                pagingEnabled = true,
                isR2L = false,
                allowVerticalWheel = false,
                pullRefreshEnabled = false,
                isAtTop = false,
            ),
        ).isEqualTo(DiscreteScrollOutcome.PASS_THROUGH)
        assertThat(latch.isLatched).isTrue()

        // Idle event after cooldown unlatches and allows the next gesture
        assertThat(
            latch.onScroll(
                deltaX = 0.05f,
                deltaY = 0.0f,
                nowMs = 1400L,
                pagingEnabled = true,
                isR2L = false,
                allowVerticalWheel = false,
                pullRefreshEnabled = false,
                isAtTop = false,
            ),
        ).isEqualTo(DiscreteScrollOutcome.PASS_THROUGH)
        assertThat(latch.isLatched).isFalse()

        // Next reverse scroll retreats once
        assertThat(
            latch.onScroll(
                deltaX = -2.0f,
                deltaY = 0.0f,
                nowMs = 1450L,
                pagingEnabled = true,
                isR2L = false,
                allowVerticalWheel = false,
                pullRefreshEnabled = false,
                isAtTop = false,
            ),
        ).isEqualTo(DiscreteScrollOutcome.RETREAT)
    }

    @Test
    fun discreteScrollLatchEnforcesVerticalAxisLockAndAllowVerticalWheel() {
        val latch = DiscreteScrollLatch()

        // Vertical stream with allowVerticalWheel = false passes through and locks VERTICAL
        assertThat(
            latch.onScroll(
                deltaX = 0.0f,
                deltaY = 3.0f,
                nowMs = 1000L,
                pagingEnabled = true,
                isR2L = false,
                allowVerticalWheel = false,
                pullRefreshEnabled = false,
                isAtTop = false,
            ),
        ).isEqualTo(DiscreteScrollOutcome.PASS_THROUGH)
        assertThat(latch.streamAxis).isEqualTo(ReaderDomain.ScrollGestureAxis.VERTICAL)

        // Even if a subsequent event in the same stream leans horizontal, axis stays locked VERTICAL
        assertThat(
            latch.onScroll(
                deltaX = 3.0f,
                deltaY = 1.0f,
                nowMs = 1050L,
                pagingEnabled = true,
                isR2L = false,
                allowVerticalWheel = false,
                pullRefreshEnabled = false,
                isAtTop = false,
            ),
        ).isEqualTo(DiscreteScrollOutcome.PASS_THROUGH)

        // Fresh stream with allowVerticalWheel = true turns page on vertical wheel
        latch.resetStream()
        assertThat(
            latch.onScroll(
                deltaX = 0.0f,
                deltaY = 2.0f,
                nowMs = 2000L,
                pagingEnabled = true,
                isR2L = false,
                allowVerticalWheel = true,
                pullRefreshEnabled = false,
                isAtTop = false,
            ),
        ).isEqualTo(DiscreteScrollOutcome.ADVANCE)
    }

    @Test
    fun discreteScrollLatchHandlesPullRefreshAndDisabledZoomPassThrough() {
        val latch = DiscreteScrollLatch()

        // Downward scroll at top edge is normal list scroll, never pull-to-refresh
        assertThat(
            latch.onScroll(
                deltaX = 0.0f,
                deltaY = 2.0f,
                nowMs = 1000L,
                pagingEnabled = false,
                isR2L = false,
                allowVerticalWheel = false,
                pullRefreshEnabled = true,
                isAtTop = true,
            ),
        ).isEqualTo(DiscreteScrollOutcome.PASS_THROUGH)
        assertThat(latch.streamStartedAtTop).isTrue()

        // Upward drag armed at top edge triggers PULL_REFRESH once
        assertThat(
            latch.onScroll(
                deltaX = 0.0f,
                deltaY = -2.0f,
                nowMs = 1050L,
                pagingEnabled = false,
                isR2L = false,
                allowVerticalWheel = false,
                pullRefreshEnabled = true,
                isAtTop = true,
            ),
        ).isEqualTo(DiscreteScrollOutcome.PULL_REFRESH)

        // When paging is disabled (e.g., zoomed page), horizontal latch clears and events pass through
        latch.resetStream()
        assertThat(
            latch.onScroll(
                deltaX = 2.0f,
                deltaY = 0.0f,
                nowMs = 2000L,
                pagingEnabled = true,
                isR2L = false,
                allowVerticalWheel = true,
                pullRefreshEnabled = false,
                isAtTop = false,
            ),
        ).isEqualTo(DiscreteScrollOutcome.ADVANCE)
        assertThat(latch.isLatched).isTrue()

        assertThat(
            latch.onScroll(
                deltaX = 2.0f,
                deltaY = 0.0f,
                nowMs = 2050L,
                pagingEnabled = false,
                isR2L = false,
                allowVerticalWheel = true,
                pullRefreshEnabled = false,
                isAtTop = false,
            ),
        ).isEqualTo(DiscreteScrollOutcome.PASS_THROUGH)
        assertThat(latch.isLatched).isFalse()

        // Both paging and pull-refresh disabled resets the entire stream
        assertThat(latch.streamAxis).isEqualTo(ReaderDomain.ScrollGestureAxis.UNDECIDED)
        assertThat(latch.idleResetWindowMs(2050L)).isAtLeast(150L)
    }
}
