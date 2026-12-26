package com.comics8.shared.ui.reader

import com.comics8.core.model.PageTapZone
import com.comics8.core.model.ReaderDomain
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Test

class ReaderNavigationControllerTest {
    @Test
    fun navControllerUsesStackPrecedenceAndKeepsNewerHandlerWhenOlderUnregisters() {
        val controller = ReaderNavController()
        val calls = mutableListOf<String>()

        val firstHandler: (ReaderDomain.BoundaryDirection) -> Boolean = { dir ->
            calls.add("first:$dir")
            true
        }
        val secondHandler: (ReaderDomain.BoundaryDirection) -> Boolean = { dir ->
            calls.add("second:$dir")
            true
        }

        assertThat(controller.advance()).isFalse()

        controller.register(firstHandler)
        assertThat(controller.advance()).isTrue()

        controller.register(secondHandler)
        assertThat(controller.retreat()).isTrue()

        // Simulates old mode disposing after new mode already registered
        controller.unregister(firstHandler)
        assertThat(controller.advance()).isTrue()

        controller.unregister(secondHandler)
        assertThat(controller.retreat()).isFalse()

        assertThat(calls).containsExactly(
            "first:ADVANCE",
            "second:RETREAT",
            "second:ADVANCE",
        ).inOrder()
    }

    @Test
    fun tapRoutingAndControlsToggleWorkAsExpected() = runBlocking {
        val navigator = PagedReaderNavigator(scope = this, promptDurationMs = 40L)
        var advanced = 0
        var retreated = 0

        navigator.handleTap(
            tapX = 500f,
            viewportWidth = 1000f,
            isR2L = false,
            pageTapZone = PageTapZone.FOLLOW_DIRECTION,
            respectTapZonePreference = true,
            onAdvance = { advanced++ },
            onRetreat = { retreated++ },
        )
        assertThat(navigator.controlsVisible).isTrue()

        navigator.handleTap(
            tapX = 900f,
            viewportWidth = 1000f,
            isR2L = false,
            pageTapZone = PageTapZone.FOLLOW_DIRECTION,
            respectTapZonePreference = true,
            onAdvance = { advanced++ },
            onRetreat = { retreated++ },
        )
        assertThat(advanced).isEqualTo(1)
        assertThat(retreated).isEqualTo(0)

        navigator.handleTap(
            tapX = 100f,
            viewportWidth = 1000f,
            isR2L = true,
            pageTapZone = PageTapZone.FOLLOW_DIRECTION,
            respectTapZonePreference = true,
            onAdvance = { advanced++ },
            onRetreat = { retreated++ },
        )
        assertThat(advanced).isEqualTo(2)
        navigator.dispose()
    }

    @Test
    fun pageTurnHidesControlsAndIgnoresTurnsWhileScrolling() = runBlocking {
        val navigator = PagedReaderNavigator(scope = this, promptDurationMs = 40L)
        val animatedPages = mutableListOf<Int>()

        navigator.toggleControls()
        assertThat(navigator.controlsVisible).isTrue()

        // While scrolling, page turn hides controls and skips animateScrollToPage
        navigator.navigate(
            direction = ReaderDomain.BoundaryDirection.ADVANCE,
            currentPage = 1,
            totalPages = 5,
            isScrollInProgress = true,
            hasNextEpisode = true,
            hasPrevEpisode = true,
            onAnimateToPage = { animatedPages.add(it) },
            onOpenNextEpisode = {},
            onOpenPrevEpisode = {},
            onCloseReader = {},
        )
        assertThat(navigator.controlsVisible).isFalse()

        navigator.navigate(
            direction = ReaderDomain.BoundaryDirection.ADVANCE,
            currentPage = 1,
            totalPages = 5,
            isScrollInProgress = false,
            hasNextEpisode = true,
            hasPrevEpisode = true,
            onAnimateToPage = { animatedPages.add(it) },
            onOpenNextEpisode = {},
            onOpenPrevEpisode = {},
            onCloseReader = {},
        )
        delay(20L)
        assertThat(animatedPages).containsExactly(2)
        navigator.dispose()
    }

    @Test
    fun boundaryPromptShowsAutoDismissesAndConfirmsNavigation() = runBlocking {
        val navigator = PagedReaderNavigator(scope = this, promptDurationMs = 40L)
        var nextOpened = 0
        var prevOpened = 0
        var closed = 0

        // First advance on last page shows prompt and auto-dismisses
        navigator.navigate(
            direction = ReaderDomain.BoundaryDirection.ADVANCE,
            currentPage = 2,
            totalPages = 3,
            isScrollInProgress = false,
            hasNextEpisode = true,
            hasPrevEpisode = false,
            onAnimateToPage = {},
            onOpenNextEpisode = { nextOpened++ },
            onOpenPrevEpisode = { prevOpened++ },
            onCloseReader = { closed++ },
        )
        assertThat(navigator.nextPromptVisible).isTrue()
        assertThat(navigator.prevPromptVisible).isFalse()
        assertThat(nextOpened).isEqualTo(0)

        delay(80L)
        assertThat(navigator.nextPromptVisible).isFalse()

        // Showing prompt again and confirming opens next episode
        navigator.navigate(
            direction = ReaderDomain.BoundaryDirection.ADVANCE,
            currentPage = 2,
            totalPages = 3,
            isScrollInProgress = false,
            hasNextEpisode = true,
            hasPrevEpisode = false,
            onAnimateToPage = {},
            onOpenNextEpisode = { nextOpened++ },
            onOpenPrevEpisode = { prevOpened++ },
            onCloseReader = { closed++ },
        )
        assertThat(navigator.nextPromptVisible).isTrue()
        navigator.navigate(
            direction = ReaderDomain.BoundaryDirection.ADVANCE,
            currentPage = 2,
            totalPages = 3,
            isScrollInProgress = false,
            hasNextEpisode = true,
            hasPrevEpisode = false,
            onAnimateToPage = {},
            onOpenNextEpisode = { nextOpened++ },
            onOpenPrevEpisode = { prevOpened++ },
            onCloseReader = { closed++ },
        )
        assertThat(nextOpened).isEqualTo(1)
        assertThat(navigator.nextPromptVisible).isFalse()

        // Retreat on first page without previous episode closes reader on confirmation
        navigator.navigate(
            direction = ReaderDomain.BoundaryDirection.RETREAT,
            currentPage = 0,
            totalPages = 3,
            isScrollInProgress = false,
            hasNextEpisode = true,
            hasPrevEpisode = false,
            onAnimateToPage = {},
            onOpenNextEpisode = { nextOpened++ },
            onOpenPrevEpisode = { prevOpened++ },
            onCloseReader = { closed++ },
        )
        assertThat(navigator.prevPromptVisible).isTrue()
        navigator.navigate(
            direction = ReaderDomain.BoundaryDirection.RETREAT,
            currentPage = 0,
            totalPages = 3,
            isScrollInProgress = false,
            hasNextEpisode = true,
            hasPrevEpisode = false,
            onAnimateToPage = {},
            onOpenNextEpisode = { nextOpened++ },
            onOpenPrevEpisode = { prevOpened++ },
            onCloseReader = { closed++ },
        )
        assertThat(closed).isEqualTo(1)
        assertThat(prevOpened).isEqualTo(0)
        navigator.dispose()
    }

    @Test
    fun pageChangedAndScaleChangedRespectActivePageAndThreshold() = runBlocking {
        val navigator = PagedReaderNavigator(scope = this, promptDurationMs = 100L)

        navigator.onScaleChanged(isActivePage = false, scale = 2.0f)
        assertThat(navigator.isCurrentPageZoomed).isFalse()

        navigator.onScaleChanged(isActivePage = true, scale = 1.05f)
        assertThat(navigator.isCurrentPageZoomed).isFalse()

        navigator.onScaleChanged(isActivePage = true, scale = 1.06f)
        assertThat(navigator.isCurrentPageZoomed).isTrue()

        navigator.navigate(
            direction = ReaderDomain.BoundaryDirection.ADVANCE,
            currentPage = 0,
            totalPages = 1,
            isScrollInProgress = false,
            hasNextEpisode = true,
            hasPrevEpisode = false,
            onAnimateToPage = {},
            onOpenNextEpisode = {},
            onOpenPrevEpisode = {},
            onCloseReader = {},
        )
        assertThat(navigator.nextPromptVisible).isTrue()

        navigator.onPageChanged()
        assertThat(navigator.nextPromptVisible).isFalse()
        assertThat(navigator.prevPromptVisible).isFalse()
        assertThat(navigator.isCurrentPageZoomed).isFalse()
        navigator.dispose()
    }
}
