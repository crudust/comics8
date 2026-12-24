package com.comics8.core.model

/** Pure reader decisions shared by the Android and desktop presentation layers. */
object ReaderDomain {
    private const val DEFAULT_EPISODE_PAGE_SIZE = 100
    private const val DEFAULT_DUAL_MIN_WIDTH_DP = 600

    data class EpisodePosition(
        val total: EpisodeListingTotal?,
        val readOrder: Int?,
        val nextEpisodeIndex: Int?,
    )

    enum class PageEdge {
        FIRST,
        LAST,
    }

    enum class BoundaryDirection {
        ADVANCE,
        RETREAT,
    }

    sealed interface BoundaryDecision {
        data class PageTurn(val targetPage: Int) : BoundaryDecision
        data class ShowPrompt(val edge: PageEdge) : BoundaryDecision
        data class ConfirmNavigate(val edge: PageEdge) : BoundaryDecision
    }

    fun resolveBoundaryDecision(
        currentPage: Int,
        totalPages: Int,
        direction: BoundaryDirection,
        isPromptActive: Boolean,
    ): BoundaryDecision {
        val safeTotal = totalPages.coerceAtLeast(1)
        val safeCurrent = currentPage.coerceIn(0, safeTotal - 1)

        return when (direction) {
            BoundaryDirection.ADVANCE -> {
                if (safeCurrent < safeTotal - 1) {
                    BoundaryDecision.PageTurn(safeCurrent + 1)
                } else {
                    if (isPromptActive) {
                        BoundaryDecision.ConfirmNavigate(PageEdge.LAST)
                    } else {
                        BoundaryDecision.ShowPrompt(PageEdge.LAST)
                    }
                }
            }
            BoundaryDirection.RETREAT -> {
                if (safeCurrent > 0) {
                    BoundaryDecision.PageTurn(safeCurrent - 1)
                } else {
                    if (isPromptActive) {
                        BoundaryDecision.ConfirmNavigate(PageEdge.FIRST)
                    } else {
                        BoundaryDecision.ShowPrompt(PageEdge.FIRST)
                    }
                }
            }
        }
    }

    const val SCROLL_PAGE_THRESHOLD = 1.0f
    const val SCROLL_IDLE_THRESHOLD = 0.2f
    const val SCROLL_LATCH_COOLDOWN_MS = 350L

    /** Dominant axis of a single physical scroll/trackpad gesture stream. */
    enum class ScrollGestureAxis {
        HORIZONTAL,
        VERTICAL,
        UNDECIDED,
    }

    fun isScrollIdle(deltaX: Float, deltaY: Float, threshold: Float = SCROLL_IDLE_THRESHOLD): Boolean =
        kotlin.math.abs(deltaX) < threshold && kotlin.math.abs(deltaY) < threshold

    /**
     * Locks the axis of a gesture stream once one delta clearly dominates the other.
     * Ambiguous (diagonal) deltas stay [ScrollGestureAxis.UNDECIDED] so a single noisy event
     * cannot misclassify the whole gesture.
     */
    fun resolveScrollGestureAxis(
        deltaX: Float,
        deltaY: Float,
        threshold: Float = SCROLL_IDLE_THRESHOLD,
    ): ScrollGestureAxis {
        val absX = kotlin.math.abs(deltaX)
        val absY = kotlin.math.abs(deltaY)
        if (maxOf(absX, absY) < threshold) return ScrollGestureAxis.UNDECIDED
        return when {
            absY - absX > threshold -> ScrollGestureAxis.VERTICAL
            absX - absY > threshold -> ScrollGestureAxis.HORIZONTAL
            else -> ScrollGestureAxis.UNDECIDED
        }
    }

    /**
     * Pull-to-refresh is only an upward drag (negative deltaY) that starts while already at the
     * top edge. Scroll-down at the top edge must scroll the list, never navigate or refresh.
     */
    fun isPullRefreshGesture(
        deltaX: Float,
        deltaY: Float,
        isStreamArmedAtTop: Boolean,
        isAtTop: Boolean,
    ): Boolean = isStreamArmedAtTop && isAtTop && deltaY < 0f && kotlin.math.abs(deltaY) > kotlin.math.abs(deltaX)

    fun resolveScrollDirection(
        deltaX: Float,
        deltaY: Float,
        isR2L: Boolean,
        threshold: Float = SCROLL_PAGE_THRESHOLD,
    ): BoundaryDirection? {
        val absX = kotlin.math.abs(deltaX)
        val absY = kotlin.math.abs(deltaY)
        if (absX < threshold && absY < threshold) return null

        return if (absX >= absY) {
            val isForward = if (isR2L) deltaX < 0f else deltaX > 0f
            if (isForward) BoundaryDirection.ADVANCE else BoundaryDirection.RETREAT
        } else {
            if (deltaY > 0f) BoundaryDirection.ADVANCE else BoundaryDirection.RETREAT
        }
    }

    sealed interface EpisodeNavigation {
        data class InCurrentPage(val index: Int) : EpisodeNavigation
        data class LoadPage(val page: Int, val edge: PageEdge) : EpisodeNavigation
        data object None : EpisodeNavigation
    }

    fun clampPage(page: Int, lastPage: Int): Int =
        page.coerceIn(1, lastPage.coerceAtLeast(1))

    fun initialImagePage(lastReadPage: Int, totalImages: Int): Int? =
        if (totalImages <= 0) null else ReaderProgress.startPageOnOpen(lastReadPage).coerceIn(0, totalImages - 1)

    fun predictedEpisodePage(
        totalEpisodes: Int,
        targetReadOrder: Int,
        pageSize: Int = DEFAULT_EPISODE_PAGE_SIZE,
    ): Int = if (totalEpisodes > targetReadOrder && totalEpisodes > pageSize) {
        ((totalEpisodes - targetReadOrder) / pageSize + 1).coerceAtLeast(1)
    } else {
        1
    }

    fun resolveViewMode(
        singlePagePreference: ViewMode,
        widthDp: Int,
        heightDp: Int,
        dualMinWidthDp: Int = DEFAULT_DUAL_MIN_WIDTH_DP,
    ): ViewMode =
        if (widthDp >= dualMinWidthDp && widthDp > heightDp) ViewMode.DUAL else singlePagePreference

    const val WIDE_SPREAD_RATIO_THRESHOLD = 1.15f
    const val LANDSCAPE_DUAL_MIN_WIDTH_DP = 520
    const val LANDSCAPE_MIN_ASPECT_RATIO = 1.05f

    enum class ReaderContentFormat {
        WEBTOON,
        WIDE_SPREAD_SERIES,
        STANDARD_COMIC,
    }

    fun isWideSpreadRatio(aspectRatio: Float?): Boolean =
        aspectRatio != null && aspectRatio >= WIDE_SPREAD_RATIO_THRESHOLD

    fun isLandscapeViewport(
        widthDp: Int,
        heightDp: Int,
        minWidthDp: Int = LANDSCAPE_DUAL_MIN_WIDTH_DP,
        minAspectRatio: Float = LANDSCAPE_MIN_ASPECT_RATIO,
    ): Boolean = widthDp >= minWidthDp && heightDp > 0 && (widthDp.toFloat() / heightDp.toFloat()) >= minAspectRatio

    fun isWideSpreadSeries(
        imageAspectRatios: Map<Int, Float>,
        totalImages: Int = 0,
    ): Boolean {
        if (imageAspectRatios.isEmpty()) return false
        val wideCount = imageAspectRatios.values.count { isWideSpreadRatio(it) }
        if (wideCount == 0) return false
        if (totalImages in 1..2) return true
        return wideCount >= 2 && wideCount * 2 >= imageAspectRatios.size
    }

    fun detectContentFormat(
        imageAspectRatios: Map<Int, Float>,
        totalImages: Int = 0,
    ): ReaderContentFormat = when {
        hasWebtoonStrip(imageAspectRatios, totalImages) -> ReaderContentFormat.WEBTOON
        isWideSpreadSeries(imageAspectRatios, totalImages) -> ReaderContentFormat.WIDE_SPREAD_SERIES
        else -> ReaderContentFormat.STANDARD_COMIC
    }

    /**
     * Resolves the mode that actually renders the reader. [ViewMode.AUTO] selects the layout from
     * the detected content format and viewport orientation:
     * - [ReaderContentFormat.WEBTOON] -> [ViewMode.SCROLL]
     * - [ReaderContentFormat.WIDE_SPREAD_SERIES] -> [ViewMode.PAGE] (landscape) / [ViewMode.SPLIT] (portrait)
     * - [ReaderContentFormat.STANDARD_COMIC] -> [ViewMode.DUAL] (landscape) / [ViewMode.PAGE] (portrait)
     * Any explicit mode is returned untouched, so a user's own choice is never overridden.
     */
    fun resolveEffectiveViewMode(
        viewMode: ViewMode,
        widthDp: Int,
        heightDp: Int,
        imageAspectRatios: Map<Int, Float> = emptyMap(),
        totalImages: Int = 0,
        dualMinWidthDp: Int = LANDSCAPE_DUAL_MIN_WIDTH_DP,
    ): ViewMode {
        if (viewMode != ViewMode.AUTO) return viewMode
        val isLandscape = isLandscapeViewport(widthDp, heightDp, minWidthDp = dualMinWidthDp)
        return when (detectContentFormat(imageAspectRatios, totalImages)) {
            ReaderContentFormat.WEBTOON -> ViewMode.SCROLL
            ReaderContentFormat.WIDE_SPREAD_SERIES -> if (isLandscape) ViewMode.PAGE else ViewMode.SPLIT
            ReaderContentFormat.STANDARD_COMIC -> if (isLandscape) ViewMode.DUAL else ViewMode.PAGE
        }
    }

    fun isWebtoonStripRatio(
        aspectRatio: Float?,
        threshold: Float = AUTO_SCROLL_HEIGHT_RATIO_THRESHOLD,
    ): Boolean = aspectRatio != null && aspectRatio > 0f && (1f / aspectRatio) >= threshold

    /**
     * Detects vertical-scroll (webtoon or vertically stitched) episodes across all observed pages,
     * mirroring [isWideSpreadSeries] so leading covers/notices or mid-episode resumes still resolve.
     */
    fun hasWebtoonStrip(
        imageAspectRatios: Map<Int, Float>,
        totalImages: Int = 0,
        threshold: Float = AUTO_SCROLL_HEIGHT_RATIO_THRESHOLD,
    ): Boolean {
        if (imageAspectRatios.isEmpty()) return false
        val stripCount = imageAspectRatios.values.count { isWebtoonStripRatio(it, threshold) }
        if (stripCount == 0) return false
        if (totalImages in 1..2) return true
        return stripCount >= 2 && stripCount * 2 >= imageAspectRatios.size
    }

    fun imageAspectRatio(width: Int, height: Int): Float? =
        if (width <= 0 || height <= 0) null else width.toFloat() / height.toFloat()

    const val AUTO_SCROLL_HEIGHT_RATIO_THRESHOLD = 2.0f

    fun isWebtoonStrip(
        width: Int,
        height: Int,
        threshold: Float = AUTO_SCROLL_HEIGHT_RATIO_THRESHOLD,
    ): Boolean = width > 0 && height > 0 && (height.toFloat() / width.toFloat()) >= threshold

    /**
     * Resolves the read order for an episode list ordered newest-to-oldest, as returned by sources.
     */
    fun episodePosition(
        episodeIds: List<String>,
        currentEpisodeId: String,
        currentPage: Int,
        lastPage: Int,
        knownTotal: EpisodeListingTotal? = null,
        pageSize: Int = DEFAULT_EPISODE_PAGE_SIZE,
    ): EpisodePosition {
        val safeLastPage = lastPage.coerceAtLeast(1)
        val safeCurrentPage = clampPage(currentPage, safeLastPage)
        val itemCount = episodeIds.size
        val currentIndex = episodeIds.indexOf(currentEpisodeId)
        val safePageSize = pageSize.coerceAtLeast(1)

        // Only a counted total may bound the order: clamping against a guess truncates how far the
        // user actually read.
        val total = knownTotal?.takeIf { it.isValid }

        val readOrder = if (currentIndex >= 0 && itemCount > 0) {
            when {
                safeCurrentPage == safeLastPage -> (itemCount - currentIndex).coerceAtLeast(1)
                total != null -> {
                    val newerEpisodes = (safeCurrentPage - 1) * safePageSize + currentIndex
                    (total.count - newerEpisodes).coerceIn(1, total.count)
                }
                else -> null
            }
        } else {
            null
        }

        return EpisodePosition(
            total = total,
            readOrder = readOrder,
            nextEpisodeIndex = (currentIndex - 1).takeIf { currentIndex in 1 until itemCount },
        )
    }

    fun nextEpisode(
        currentIndex: Int,
        itemCount: Int,
        currentPage: Int,
        sortOrder: EpisodeSortOrder = EpisodeSortOrder.DEFAULT,
    ): EpisodeNavigation {
        if (currentIndex < 0 || itemCount <= 0) return EpisodeNavigation.None
        return if (sortOrder.isAscending) {
            when {
                currentIndex in 0 until (itemCount - 1) -> EpisodeNavigation.InCurrentPage(currentIndex + 1)
                else -> EpisodeNavigation.None
            }
        } else {
            when {
                currentIndex in 1 until itemCount -> EpisodeNavigation.InCurrentPage(currentIndex - 1)
                currentIndex == 0 && currentPage > 1 ->
                    EpisodeNavigation.LoadPage(currentPage - 1, PageEdge.LAST)
                else -> EpisodeNavigation.None
            }
        }
    }

    fun prevEpisode(
        currentIndex: Int,
        itemCount: Int,
        currentPage: Int,
        lastPage: Int,
        sortOrder: EpisodeSortOrder = EpisodeSortOrder.DEFAULT,
    ): EpisodeNavigation {
        if (currentIndex < 0 || itemCount <= 0) return EpisodeNavigation.None
        return if (sortOrder.isAscending) {
            when {
                currentIndex in 1 until itemCount -> EpisodeNavigation.InCurrentPage(currentIndex - 1)
                else -> EpisodeNavigation.None
            }
        } else {
            when {
                currentIndex in 0 until (itemCount - 1) -> EpisodeNavigation.InCurrentPage(currentIndex + 1)
                currentIndex == itemCount - 1 && currentPage < lastPage ->
                    EpisodeNavigation.LoadPage(currentPage + 1, PageEdge.FIRST)
                else -> EpisodeNavigation.None
            }
        }
    }
}
