package com.comics8.core.app

import com.comics8.core.i18n.I18n
import com.comics8.core.model.EpisodeItem
import com.comics8.core.model.ReadDirection
import com.comics8.core.model.ReaderDomain
import com.comics8.core.model.ReaderProgress
import com.comics8.core.model.RepositoryTransforms
import com.comics8.core.model.SplitMode
import com.comics8.core.model.ToonItem
import com.comics8.core.model.ViewMode
import com.comics8.core.model.sortedWithOrder
import com.comics8.core.source.network.NetworkSourceRuntime
import com.comics8.core.source.WorkId
import com.comics8.core.storage.ReadHistoryRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private data class ExternalReaderSession(
    val returnScreen: AppScreen,
    val viewMode: ViewMode,
    val readDirection: ReadDirection,
    val splitMode: SplitMode,
)

internal class ReaderSessionCoordinator(
    private val controller: SharedAppController,
    private val pageSaveDebounceMs: Long = DEFAULT_PAGE_SAVE_DEBOUNCE_MS,
    private val pageDwellSyncDelayMs: Long = DEFAULT_PAGE_DWELL_SYNC_DELAY_MS,
    private val pageDwellSyncCooldownMs: Long = DEFAULT_PAGE_DWELL_SYNC_COOLDOWN_MS,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val state get() = controller._state
    private val repository get() = controller.repository
    private val platform get() = controller.platform
    private val scope get() = controller.scope

    private var readerJob: Job? = null
    private var readerSettingSaveJob: Job? = null
    private var pageSaveJob: Job? = null
    private var pageDwellSyncJob: Job? = null
    private var pendingPageSave: Triple<WorkId, String, Int>? = null
    private var lastSavedPage: Triple<WorkId, String, Int>? = null
    private var lastDwellSyncAtMs: Long = 0L
    private var lastSyncedPage: Triple<WorkId, String, Int>? = null
    private var externalReaderSession: ExternalReaderSession? = null
    private var autoSwitchedEpisodeId: String? = null
    private var readerToastJob: Job? = null

    var lastViewedEpisode: EpisodeItem? = null
    val hasExternalSession: Boolean get() = externalReaderSession != null

    fun cancelReaderJob() {
        readerJob?.cancel()
    }

    fun close() {
        readerJob?.cancel()
        readerSettingSaveJob?.cancel()
        readerToastJob?.cancel()
        pageDwellSyncJob?.cancel()
        pageDwellSyncJob = null
        pageSaveJob?.cancel()
        pageSaveJob = null
        val pending = pendingPageSave
        pendingPageSave = null
        if (pending != null) {
            runBlocking(Dispatchers.IO) {
                repository.saveEpisodePage(pending.first, pending.second, pending.third)
            }
        }
    }

    fun openEpisode(episode: EpisodeItem) {
        pageDwellSyncJob?.cancel()
        pageDwellSyncJob = null
        pageSaveJob?.cancel()
        pageSaveJob = null
        val stalePending = pendingPageSave
        pendingPageSave = null
        if (stalePending != null && stalePending.second != episode.wrId) {
            scope.launch {
                repository.saveEpisodePage(stalePending.first, stalePending.second, stalePending.third)
            }
        }
        controller.browseSearch.cancelEpisodeJob()
        controller.browseSearch.cancelEpisodeCountSync()
        val current = state.value
        if (current.screen == AppScreen.Reader && current.currentEpisode?.wrId != episode.wrId) {
            platform.trimImageMemory()
        }
        val series = current.series
        if (series != null) {
            controller.browseSearch.lastViewedSeries = series
            controller.browseSearch.lastViewedEpisodePage = current.episodePage
        }
        lastViewedEpisode = episode
        val openedAtMs = nowMs()
        val rawEpisodes = current.rawEpisodes.ifEmpty { current.episodes }
        val seriesKey = series?.workId()?.storageKey().orEmpty()
        val position = ReaderDomain.episodePosition(
            episodeIds = rawEpisodes.map(EpisodeItem::wrId),
            currentEpisodeId = episode.wrId,
            currentPage = current.episodePage,
            lastPage = current.episodeLastPage,
            knownTotal = current.catalogTotals[seriesKey],
            pageSize = series?.let { repository.sourceOrNull(it.sourceId)?.episodePageSize } ?: 100,
        )
        val nextEp = position.nextEpisodeIndex?.let(rawEpisodes::get)
        resetAutoScrollToast()

        val startPage = ReaderProgress.startPageOnOpen(episode.lastReadPage)
        if (series != null) {
            lastDwellSyncAtMs = openedAtMs
            val openedPageKey = Triple(series.workId(), episode.wrId, episode.lastReadPage)
            lastSyncedPage = openedPageKey
            lastSavedPage = openedPageKey
        } else {
            lastSyncedPage = null
            lastSavedPage = null
        }
        state.update { curr ->
            val updatedRaw = curr.rawEpisodes.map {
                if (it.wrId == episode.wrId) it.copy(isRead = true, readAt = openedAtMs) else it
            }
            val updatedEpisodes = curr.episodes.map {
                if (it.wrId == episode.wrId) it.copy(isRead = true, readAt = openedAtMs) else it
            }
            curr.copy(
                screen = AppScreen.Reader,
                currentEpisode = episode.copy(isRead = true, readAt = openedAtMs, lastReadPage = startPage),
                rawEpisodes = updatedRaw,
                episodes = updatedEpisodes,
                readerImages = emptyList(),
                imageAspectRatios = emptyMap(),
                readerLoading = true,
                readerError = null,
                readerToastMessage = null,
            )
        }
        loadReaderImages(episode)
        if (series != null) {
            controller.browseSearch.refreshSeriesFavorited(series)
            scope.launch {
                val savedSetting = repository.getReaderSetting(series.workId())
                if (savedSetting != null) {
                    state.update {
                        it.copy(
                            viewMode = savedSetting.viewMode,
                            readDirection = savedSetting.readDirection,
                            splitMode = savedSetting.splitMode,
                        )
                    }
                }
                repository.markEpisodeRead(series.workId(), episode.wrId, episode.lastReadPage)
                val existingHistory = repository.getHistoryRecord(series.workId())

                val counted = state.value.catalogTotals[seriesKey]
                val progress = RepositoryTransforms.historyProgress(
                    position.readOrder ?: existingHistory?.lastReadOrder ?: 1,
                    counted,
                )
                val finalOrder = progress.lastReadOrder
                val finalTotal = counted?.count ?: 0

                val (progressText, readCount) = controller.listingProgress(
                    series.sourceId,
                    finalOrder,
                    counted,
                    series.workId(),
                )
                val savedHistory = ReadHistoryRecord(
                    sourceId = series.sourceId,
                    toonId = series.id,
                    toonTitle = series.title,
                    toonThumbUrl = series.thumbUrl,
                    toonHref = series.href,
                    lastWrId = episode.wrId,
                    lastEpisodeTitle = episode.title,
                    lastEpisodeHref = episode.href,
                    lastReadOrder = finalOrder,
                    totalEpisodes = finalTotal,
                    lastReadAt = openedAtMs,
                    nextWrId = nextEp?.wrId ?: existingHistory?.nextWrId,
                    nextEpisodeTitle = nextEp?.title ?: existingHistory?.nextEpisodeTitle,
                    nextEpisodeHref = nextEp?.href ?: existingHistory?.nextEpisodeHref,
                    hasNew = progress.hasNew,
                )
                repository.saveHistoryRecord(savedHistory)
                state.update { curr ->
                    val updatedItems = curr.items.map { item ->
                        if (item.workId() == series.workId()) item.copy(readProgress = progressText) else item
                    }
                    curr.copy(
                        items = updatedItems,
                        seriesHistory = if (curr.series?.workId() == series.workId()) savedHistory else curr.seriesHistory,
                        readCounts = curr.readCounts.withCount(series.workId(), readCount),
                    )
                }
            }
        }
    }

    fun openExternalReaderSession(
        episode: EpisodeItem,
        resolveImages: suspend () -> List<String>,
    ) {
        val current = state.value
        controller.browseSearch.cancelEpisodeCountSync()
        if (current.screen == AppScreen.Reader && current.currentEpisode?.wrId != episode.wrId) {
            platform.trimImageMemory()
        }
        if (externalReaderSession == null) {
            if (current.screen == AppScreen.Reader) {
                flushPendingPageSave(triggerPushAfterSave = true)
            }
            externalReaderSession = ExternalReaderSession(
                returnScreen = if (current.screen == AppScreen.Reader) AppScreen.Series else current.screen,
                viewMode = current.viewMode,
                readDirection = current.readDirection,
                splitMode = current.splitMode,
            )
        } else if (current.screen == AppScreen.Reader) {
            flushPendingPageSave()
        }
        state.update {
            it.copy(
                screen = AppScreen.Reader,
                currentEpisode = episode,
                readerImages = emptyList(),
                imageAspectRatios = emptyMap(),
                readerLoading = true,
                readerError = null,
                sourceError = null,
            )
        }
        loadReaderImages(episode, asRefresh = false, resolveImages = resolveImages)
    }

    fun savePage(page: Int, seenThroughPage: Int = page) {
        val current = state.value
        if (externalReaderSession != null) {
            if (current.currentEpisode?.lastReadPage == page) return
            state.update { curr ->
                curr.copy(currentEpisode = curr.currentEpisode?.copy(lastReadPage = page))
            }
            return
        }
        val series = current.series ?: return
        val episode = current.currentEpisode ?: return
        val totalImages = current.readerImages.size
        val targetPage = ReaderProgress.persistPage(
            page = page,
            totalImages = totalImages,
            seenThroughPage = seenThroughPage,
        )
        val workId = series.workId()
        val wrId = episode.wrId
        val key = Triple(workId, wrId, targetPage)
        if (episode.lastReadPage == page && (pendingPageSave == key || lastSavedPage == key)) return

        state.update { curr ->
            updateEpisodePageState(curr, wrId, currentPage = page, persistedPage = targetPage)
        }
        pendingPageSave = key
        pageSaveJob?.cancel()
        pageSaveJob = scope.launch {
            delay(pageSaveDebounceMs)
            repository.saveEpisodePage(workId, wrId, targetPage)
            lastSavedPage = key
            if (pendingPageSave == key) {
                pendingPageSave = null
            }
        }
        schedulePageDwellSync(key)
    }

    private fun schedulePageDwellSync(target: Triple<WorkId, String, Int>) {
        pageDwellSyncJob?.cancel()
        if (repository.syncManager == null || lastSyncedPage == target) {
            pageDwellSyncJob = null
            return
        }
        pageDwellSyncJob = scope.launch {
            val elapsedSinceLastSync = (nowMs() - lastDwellSyncAtMs).coerceAtLeast(0L)
            val cooldownRemaining = (pageDwellSyncCooldownMs - elapsedSinceLastSync).coerceAtLeast(0L)
            val waitMs = maxOf(pageDwellSyncDelayMs, cooldownRemaining)
            delay(waitMs)
            pageSaveJob?.join()
            flushPendingPageSaveNow()
            val sm = repository.syncManager ?: return@launch
            val res = sm.syncDeltaIfAutoEnabled()
            if (res?.success == true) {
                lastDwellSyncAtMs = nowMs()
                lastSyncedPage = target
            }
        }
    }

    private suspend fun flushPendingPageSaveNow(): Triple<WorkId, String, Int>? {
        pageSaveJob?.cancel()
        pageSaveJob = null
        val pending = pendingPageSave
        pendingPageSave = null
        if (pending != null) {
            repository.saveEpisodePage(pending.first, pending.second, pending.third)
            lastSavedPage = pending
        }
        return pending
    }

    fun flushPendingPageSave(triggerPushAfterSave: Boolean = false) {
        pageDwellSyncJob?.cancel()
        pageDwellSyncJob = null
        pageSaveJob?.cancel()
        pageSaveJob = null
        val pending = pendingPageSave
        pendingPageSave = null
        if (pending != null) {
            scope.launch {
                repository.saveEpisodePage(pending.first, pending.second, pending.third)
                lastSavedPage = pending
                if (triggerPushAfterSave) {
                    lastSyncedPage = pending
                    repository.syncManager?.triggerDebouncedPush()
                }
            }
        } else if (triggerPushAfterSave) {
            repository.syncManager?.triggerDebouncedPush()
        }
    }

    fun flushAndSyncOnBackground(): Job {
        pageDwellSyncJob?.cancel()
        pageDwellSyncJob = null
        pageSaveJob?.cancel()
        pageSaveJob = null
        val pending = pendingPageSave
        pendingPageSave = null
        return scope.launch {
            if (pending != null) {
                repository.saveEpisodePage(pending.first, pending.second, pending.third)
                lastSavedPage = pending
            }
            val res = repository.syncManager?.syncDeltaIfAutoEnabled()
            if (res?.success == true) {
                lastDwellSyncAtMs = nowMs()
                if (pending != null) {
                    lastSyncedPage = pending
                }
            }
        }
    }

    fun closeReader() {
        val externalSession = externalReaderSession
        if (externalSession != null) {
            externalReaderSession = null
            readerJob?.cancel()
            state.value.series?.sourceId?.let { NetworkSourceRuntime.disconnect(it) }
            resetAutoScrollToast()
            platform.trimImageMemory()
            state.update {
                it.copy(
                    screen = externalSession.returnScreen,
                    currentEpisode = null,
                    readerImages = emptyList(),
                    imageAspectRatios = emptyMap(),
                    readerLoading = false,
                    readerError = null,
                    readerToastMessage = null,
                    showViewerOptions = false,
                    viewMode = externalSession.viewMode,
                    readDirection = externalSession.readDirection,
                    splitMode = externalSession.splitMode,
                )
            }
            return
        }
        flushPendingPageSave(triggerPushAfterSave = true)
        lastSavedPage = null
        readerJob?.cancel()
        state.value.series?.sourceId?.let { NetworkSourceRuntime.disconnect(it) }
        val current = state.value
        lastViewedEpisode = current.currentEpisode
        resetAutoScrollToast()
        platform.trimImageMemory()
        state.update {
            it.copy(
                screen = AppScreen.Series,
                currentEpisode = null,
                readerImages = emptyList(),
                imageAspectRatios = emptyMap(),
                readerLoading = false,
                readerError = null,
                readerToastMessage = null,
                showViewerOptions = false,
            )
        }
    }

    fun toggleFullscreen() {
        state.update { it.copy(isFullscreen = !it.isFullscreen) }
    }

    fun openNextEpisode() {
        val current = state.value
        val series = current.series
        val currentEp = current.currentEpisode
        if (series != null && currentEp != null && externalReaderSession == null) {
            pageDwellSyncJob?.cancel()
            pageDwellSyncJob = null
            pageSaveJob?.cancel()
            pageSaveJob = null
            pendingPageSave = null
            val totalImages = current.readerImages.size
            val lastPage = if (totalImages > 0) totalImages - 1 else currentEp.lastReadPage
            val completedPage = ReaderProgress.encodePage(lastPage, completed = true)
            lastSavedPage = Triple(series.workId(), currentEp.wrId, completedPage)
            state.update { curr ->
                updateEpisodePageState(curr, currentEp.wrId, currentPage = lastPage, persistedPage = completedPage)
            }
            scope.launch {
                repository.saveEpisodePage(series.workId(), currentEp.wrId, completedPage)
            }
        }
        val epList = current.episodes.ifEmpty { current.rawEpisodes }
        when (
            val navigation = ReaderDomain.nextEpisode(
                currentIndex = current.currentEpisodeIndex,
                itemCount = epList.size,
                currentPage = current.episodePage,
                sortOrder = current.episodeSortOrder,
            )
        ) {
            is ReaderDomain.EpisodeNavigation.InCurrentPage -> openEpisode(epList[navigation.index])
            is ReaderDomain.EpisodeNavigation.LoadPage -> if (series != null) {
                scope.launch {
                    navigateToEpisodePage(series, navigation.page, navigation.edge)
                }
            }
            ReaderDomain.EpisodeNavigation.None -> Unit
        }
    }

    fun openPrevEpisode() {
        val current = state.value
        val series = current.series
        val epList = current.episodes.ifEmpty { current.rawEpisodes }
        when (
            val navigation = ReaderDomain.prevEpisode(
                currentIndex = current.currentEpisodeIndex,
                itemCount = epList.size,
                currentPage = current.episodePage,
                lastPage = current.episodeLastPage,
                sortOrder = current.episodeSortOrder,
            )
        ) {
            is ReaderDomain.EpisodeNavigation.InCurrentPage -> openEpisode(epList[navigation.index])
            is ReaderDomain.EpisodeNavigation.LoadPage -> if (series != null) {
                scope.launch {
                    navigateToEpisodePage(series, navigation.page, navigation.edge)
                }
            }
            ReaderDomain.EpisodeNavigation.None -> Unit
        }
    }

    private suspend fun navigateToEpisodePage(
        series: ToonItem,
        page: Int,
        edge: ReaderDomain.PageEdge,
    ) {
        try {
            val result = repository.loadEpisodes(series, page)
            state.update {
                it.copy(
                    rawEpisodes = result.items,
                    episodes = result.items.sortedWithOrder(it.episodeSortOrder),
                    episodePage = result.currentPage,
                    episodeLastPage = result.lastPage,
                )
            }
            val target = when (edge) {
                ReaderDomain.PageEdge.FIRST -> result.items.firstOrNull()
                ReaderDomain.PageEdge.LAST -> result.items.lastOrNull()
            }
            target?.let(::openEpisode)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun persistCurrentReaderSetting() {
        if (externalReaderSession != null) return
        val current = state.value
        val series = current.series ?: return
        val previous = readerSettingSaveJob
        readerSettingSaveJob = scope.launch {
            previous?.cancelAndJoin()
            repository.saveReaderSetting(
                series.workId(),
                current.viewMode,
                current.readDirection,
                current.splitMode,
            )
        }
    }

    fun setViewMode(mode: ViewMode) {
        controller.singleViewPreference = mode
        if (mode == ViewMode.AUTO) autoSwitchedEpisodeId = null
        var resolvedAutoScroll = false
        state.update {
            resolvedAutoScroll = false
            val syncedSplitMode = when (mode) {
                ViewMode.SPLIT -> SplitMode.SLICE
                ViewMode.PAGE -> SplitMode.FIT
                else -> it.splitMode
            }
            val updated = it.copy(viewMode = mode, splitMode = syncedSplitMode)
            resolvedAutoScroll = mode == ViewMode.AUTO && updated.effectiveViewMode == ViewMode.SCROLL
            updated
        }
        if (resolvedAutoScroll) {
            notifyWebtoonAutoScrollIfNeeded()
        }
        persistCurrentReaderSetting()
    }

    fun setReadDirection(direction: ReadDirection) {
        controller.globalReadDirection = direction
        state.update { it.copy(readDirection = direction) }
        persistCurrentReaderSetting()
    }

    fun setSplitMode(mode: SplitMode) {
        state.update { it.copy(splitMode = mode) }
        persistCurrentReaderSetting()
    }

    fun refreshReaderImages() {
        platform.clearImageFailures()
        platform.clearImageMemory()
        state.update { it.copy(refreshEpoch = it.refreshEpoch + 1) }
        if (externalReaderSession != null) return
        val episode = state.value.currentEpisode ?: return
        loadReaderImages(episode, asRefresh = false)
    }

    fun loadReaderImages(episode: EpisodeItem, asRefresh: Boolean = false) {
        val workId = state.value.series?.workId()
        loadReaderImages(episode, asRefresh) { repository.loadImages(episode, workId) }
    }

    private fun loadReaderImages(
        episode: EpisodeItem,
        asRefresh: Boolean,
        resolveImages: suspend () -> List<String>,
    ) {
        readerJob?.cancel()
        readerJob = scope.launch {
            state.update {
                it.copy(
                    readerLoading = it.readerImages.isEmpty() || !asRefresh,
                    readerError = null,
                    refreshing = asRefresh,
                )
            }
            try {
                val images = resolveImages()
                if (images.isEmpty()) {
                    state.update {
                        it.copy(
                            readerImages = emptyList(),
                            imageAspectRatios = emptyMap(),
                            readerLoading = false,
                            refreshing = false,
                            readerError = "이미지가 없습니다.",
                        )
                    }
                    return@launch
                }
                state.update {
                    it.copy(
                        readerImages = images,
                        imageAspectRatios = emptyMap(),
                        readerLoading = false,
                        refreshing = false,
                        readerError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update {
                    it.copy(
                        readerLoading = false,
                        refreshing = false,
                        readerError = humanError("만화 이미지를 불러오지 못했습니다.", e),
                    )
                }
            }
        }
    }

    fun recordImageAspectRatio(index: Int, width: Int, height: Int) {
        val ratio = ReaderDomain.imageAspectRatio(width, height) ?: return
        var transitionedToAutoScroll = false
        state.update { current ->
            transitionedToAutoScroll = false
            if (current.imageAspectRatios[index] == ratio) {
                current
            } else {
                val updated = current.copy(imageAspectRatios = current.imageAspectRatios + (index to ratio))
                transitionedToAutoScroll = current.viewMode == ViewMode.AUTO &&
                    current.effectiveViewMode != ViewMode.SCROLL &&
                    updated.effectiveViewMode == ViewMode.SCROLL
                updated
            }
        }
        if (transitionedToAutoScroll) {
            notifyWebtoonAutoScrollIfNeeded()
        }
    }

    private fun notifyWebtoonAutoScrollIfNeeded() {
        val current = state.value
        val currentEp = current.currentEpisode ?: return
        if (autoSwitchedEpisodeId == currentEp.wrId) return
        if (current.viewMode != ViewMode.AUTO || current.effectiveViewMode != ViewMode.SCROLL) return

        autoSwitchedEpisodeId = currentEp.wrId
        val toast = I18n.strings(current.appLanguage).toastAutoSwitchedToScroll
        state.update { it.copy(readerToastMessage = toast) }
        readerToastJob?.cancel()
        readerToastJob = scope.launch {
            delay(1000)
            state.update { it.copy(readerToastMessage = null) }
        }
    }

    private fun resetAutoScrollToast() {
        autoSwitchedEpisodeId = null
        readerToastJob?.cancel()
    }

    private fun updateEpisodePageState(
        curr: AppUiState,
        wrId: String,
        currentPage: Int,
        persistedPage: Int,
    ): AppUiState {
        val nextCurrent = curr.currentEpisode?.let {
            if (it.wrId == wrId && it.lastReadPage != currentPage) it.copy(lastReadPage = currentPage) else it
        }
        val rawChanged = curr.rawEpisodes.any { it.wrId == wrId && it.lastReadPage != persistedPage }
        val epsChanged = curr.episodes.any { it.wrId == wrId && it.lastReadPage != persistedPage }
        if (nextCurrent === curr.currentEpisode && !rawChanged && !epsChanged) {
            return curr
        }
        val updatedRaw = if (rawChanged) {
            curr.rawEpisodes.map { if (it.wrId == wrId) it.copy(lastReadPage = persistedPage) else it }
        } else {
            curr.rawEpisodes
        }
        val updatedEpisodes = if (epsChanged) {
            curr.episodes.map { if (it.wrId == wrId) it.copy(lastReadPage = persistedPage) else it }
        } else {
            curr.episodes
        }
        return curr.copy(
            currentEpisode = nextCurrent,
            rawEpisodes = updatedRaw,
            episodes = updatedEpisodes,
        )
    }

    companion object {
        const val DEFAULT_PAGE_SAVE_DEBOUNCE_MS = 400L
        const val DEFAULT_PAGE_DWELL_SYNC_DELAY_MS = 20_000L
        const val DEFAULT_PAGE_DWELL_SYNC_COOLDOWN_MS = 60_000L
    }
}
