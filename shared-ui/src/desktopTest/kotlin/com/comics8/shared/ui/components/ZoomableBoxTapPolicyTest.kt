package com.comics8.shared.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ZoomableBoxTapPolicyTest {
    @Test
    fun disablesDoubleTapWhenConfigIsOffForAllPointerTypes() {
        assertThat(shouldDetectDoubleTapZoom(false, PointerType.Mouse)).isFalse()
        assertThat(shouldDetectDoubleTapZoom(false, PointerType.Touch)).isFalse()
        assertThat(shouldDetectDoubleTapZoom(false, PointerType.Stylus)).isFalse()
        assertThat(shouldDetectDoubleTapZoom(false, PointerType.Unknown)).isFalse()
    }

    @Test
    fun disablesDoubleTapForMouseEvenWhenConfigIsOn() {
        assertThat(shouldDetectDoubleTapZoom(true, PointerType.Mouse)).isFalse()
    }

    @Test
    fun enablesDoubleTapForTouchAndStylusWhenConfigIsOn() {
        assertThat(shouldDetectDoubleTapZoom(true, PointerType.Touch)).isTrue()
        assertThat(shouldDetectDoubleTapZoom(true, PointerType.Stylus)).isTrue()
    }

    @Test
    fun classifyTapReturnsImmediateForDesktopAndMouse() {
        assertThat(
            classifyTap(
                doubleTapZoomEnabled = false,
                pointerType = PointerType.Touch,
                nowMs = 1100L,
                lastTapTimeMs = 1000L,
                tapPos = Offset(100f, 100f),
                lastTapPos = Offset(100f, 100f),
                doubleTapTimeoutMs = 250L,
                doubleTapSlopPx = 40f,
            ),
        ).isEqualTo(TapClassification.IMMEDIATE_SINGLE_TAP)

        assertThat(
            classifyTap(
                doubleTapZoomEnabled = true,
                pointerType = PointerType.Mouse,
                nowMs = 1100L,
                lastTapTimeMs = 1000L,
                tapPos = Offset(100f, 100f),
                lastTapPos = Offset(100f, 100f),
                doubleTapTimeoutMs = 250L,
                doubleTapSlopPx = 40f,
            ),
        ).isEqualTo(TapClassification.IMMEDIATE_SINGLE_TAP)
    }

    @Test
    fun classifyTapDistinguishesDoubleTapFromTimeoutAndSlopMisses() {
        assertThat(
            classifyTap(
                doubleTapZoomEnabled = true,
                pointerType = PointerType.Touch,
                nowMs = 1100L,
                lastTapTimeMs = 1000L,
                tapPos = Offset(110f, 90f),
                lastTapPos = Offset(100f, 100f),
                doubleTapTimeoutMs = 250L,
                doubleTapSlopPx = 40f,
            ),
        ).isEqualTo(TapClassification.DOUBLE_TAP)

        // Past timeout -> wait for potential next double tap
        assertThat(
            classifyTap(
                doubleTapZoomEnabled = true,
                pointerType = PointerType.Touch,
                nowMs = 1300L,
                lastTapTimeMs = 1000L,
                tapPos = Offset(100f, 100f),
                lastTapPos = Offset(100f, 100f),
                doubleTapTimeoutMs = 250L,
                doubleTapSlopPx = 40f,
            ),
        ).isEqualTo(TapClassification.WAIT_FOR_DOUBLE_TAP)

        // Outside slop -> wait for potential next double tap
        assertThat(
            classifyTap(
                doubleTapZoomEnabled = true,
                pointerType = PointerType.Touch,
                nowMs = 1100L,
                lastTapTimeMs = 1000L,
                tapPos = Offset(150f, 100f),
                lastTapPos = Offset(100f, 100f),
                doubleTapTimeoutMs = 250L,
                doubleTapSlopPx = 40f,
            ),
        ).isEqualTo(TapClassification.WAIT_FOR_DOUBLE_TAP)
    }
}
