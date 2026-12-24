package com.comics8.shared.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import com.comics8.core.app.AppScreen
import com.comics8.core.app.AppUiState
import com.comics8.core.app.SharedAppController
import com.comics8.core.i18n.AppLanguage
import com.comics8.core.i18n.I18n
import com.comics8.core.model.BrowseTab
import com.comics8.shared.ui.browse.BrowsePane
import com.comics8.shared.ui.components.ArtistPickDialog
import com.comics8.shared.ui.components.DownloadOptionsDialog
import com.comics8.shared.ui.components.NetworkSourceDialog
import com.comics8.shared.ui.components.PageJumpDialog
import com.comics8.shared.ui.components.SourceErrorDialog
import com.comics8.shared.ui.components.TopBar
import com.comics8.shared.ui.components.UpdateDialog
import com.comics8.shared.ui.downloads.DownloadsPane
import com.comics8.shared.ui.history.HistoryPane
import com.comics8.shared.ui.series.SeriesPane
import com.comics8.shared.ui.settings.SettingsPane
import com.comics8.shared.ui.source.SourceManagerPane
import com.comics8.shared.ui.theme.LocalStrings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun defaultBackupFileName(now: Date = Date()): String {
    val timeTag = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(now)
    return "comics8_backup_$timeTag.json"
}

@Composable
fun SharedPlatformRoot(
    appLanguage: AppLanguage,
    platformBridge: PlatformUiBridge,
    backHandler: @Composable (Boolean, () -> Unit) -> Unit,
    content: @Composable () -> Unit,
) {
    val strings = remember(appLanguage) { I18n.strings(appLanguage) }
    CompositionLocalProvider(
        LocalStrings provides strings,
        LocalPlatformUiBridge provides platformBridge,
        LocalPlatformBackHandler provides backHandler,
        content = content,
    )
}

@Composable
fun SharedAppShell(
    state: AppUiState,
    controller: SharedAppController,
    appVersion: String,
    compactTopBar: Boolean,
    showTapZoneAndVolumeInSettings: Boolean = false,
    showNotificationToggleInSourceManager: Boolean = false,
    notificationSummary: String? = null,
    notificationSettingsContent: (@Composable () -> Unit)? = null,
    updateConfirmActionLabel: String? = null,
    onConfirmUpdate: () -> Unit,
    onImportJs: () -> Unit,
    onPickLocalFolder: () -> Unit,
    onRemoveLocalFolder: (String) -> Unit,
    libraryRootLabel: (String) -> String = { it },
    onExportBackup: (onResult: (Boolean, String) -> Unit) -> Unit,
    onImportBackup: (onResult: (Boolean, String) -> Unit) -> Unit,
    readerContent: @Composable () -> Unit,
    browseContainer: @Composable (content: @Composable () -> Unit) -> Unit = { it() },
    browsePaneWrapper: @Composable (
        gridState: LazyGridState,
        content: @Composable (Modifier) -> Unit,
    ) -> Unit = { _, content -> content(Modifier.fillMaxSize()) },
    seriesPaneWrapper: @Composable (
        listState: LazyListState,
        content: @Composable (Modifier) -> Unit,
    ) -> Unit = { _, content -> content(Modifier.fillMaxSize()) },
    modifier: Modifier = Modifier,
) {
    val browseGridStates = remember { mutableMapOf<Pair<String?, BrowseTab?>, LazyGridState>() }
    LaunchedEffect(state.activeSourceId) {
        browseGridStates.keys.retainAll { it.first == state.activeSourceId }
    }
    val browseKey = state.activeSourceId to state.tab
    val browseGridState = remember(browseKey) {
        browseGridStates.getOrPut(browseKey) { LazyGridState() }
    }

    val seriesKey = state.series?.workId() to state.episodePage
    val seriesListState = remember(seriesKey) { LazyListState() }
    val historyListState = remember(state.activeSourceId) { LazyListState() }
    val downloadsListState = remember(state.activeSourceId) { LazyListState() }

    var lastHandledScrollTrigger by remember { mutableIntStateOf(state.scrollToTopTrigger) }
    LaunchedEffect(state.scrollToTopTrigger) {
        if (state.scrollToTopTrigger > lastHandledScrollTrigger) {
            lastHandledScrollTrigger = state.scrollToTopTrigger
            when (state.screen) {
                AppScreen.Browse -> browseGridState.scrollToItem(0)
                AppScreen.Series -> seriesListState.scrollToItem(0)
                AppScreen.History -> historyListState.scrollToItem(0)
                AppScreen.Downloads -> downloadsListState.scrollToItem(0)
                else -> Unit
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val viewportWidthDp = maxWidth.value.toInt()
        val viewportHeightDp = maxHeight.value.toInt()
        LaunchedEffect(viewportWidthDp, viewportHeightDp) {
            controller.updateViewportSize(viewportWidthDp, viewportHeightDp)
        }

        when (state.screen) {
            AppScreen.Reader -> readerContent()
            AppScreen.Settings -> SettingsPane(
                state = state,
                controller = controller,
                appVersion = appVersion,
                showTapZoneAndVolume = showTapZoneAndVolumeInSettings,
                notificationSummary = notificationSummary,
                notificationSettingsContent = notificationSettingsContent,
                onExportBackup = onExportBackup,
                onImportBackup = onImportBackup,
                modifier = Modifier.fillMaxSize(),
            )
            AppScreen.SourceManager -> SourceManagerPane(
                state = state,
                controller = controller,
                onImportJs = onImportJs,
                onPickLocalFolder = onPickLocalFolder,
                onRemoveLocalFolder = onRemoveLocalFolder,
                libraryRootLabel = libraryRootLabel,
                showNotificationToggle = showNotificationToggleInSourceManager,
                modifier = Modifier.fillMaxSize(),
            )
            else -> browseContainer {
                Column(modifier = Modifier.fillMaxSize()) {
                    TopBar(
                        state = state,
                        controller = controller,
                        compactMode = compactTopBar,
                    )
                    when (state.screen) {
                        AppScreen.Series -> {
                            Box(modifier = Modifier.weight(1f)) {
                                seriesPaneWrapper(seriesListState) { paneModifier ->
                                    SeriesPane(
                                        state = state,
                                        controller = controller,
                                        listState = seriesListState,
                                        modifier = paneModifier,
                                    )
                                }
                            }
                        }
                        AppScreen.History -> HistoryPane(
                            state = state,
                            controller = controller,
                            listState = historyListState,
                            onImportJs = onImportJs,
                            modifier = Modifier.weight(1f),
                        )
                        AppScreen.Downloads -> DownloadsPane(
                            state = state,
                            controller = controller,
                            listState = downloadsListState,
                            onImportJs = onImportJs,
                            modifier = Modifier.weight(1f),
                        )
                        else -> key(state.activeSourceId, state.tab) {
                            Box(modifier = Modifier.weight(1f)) {
                                browsePaneWrapper(browseGridState) { paneModifier ->
                                    BrowsePane(
                                        state = state,
                                        controller = controller,
                                        gridState = browseGridState,
                                        onImportJs = onImportJs,
                                        onAddLibraryFolder = onPickLocalFolder,
                                        modifier = paneModifier,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val currentSeries = state.series
        if (state.showDownloadOptions && currentSeries != null) {
            val strings = LocalStrings.current
            val bridge = LocalPlatformUiBridge.current
            val uiScope = rememberCoroutineScope()
            val seriesWorkId = currentSeries.workId()
            val queuedWrIds = remember(state.downloadQueue.entries, seriesWorkId) {
                state.downloadQueue.entries
                    .filter {
                        it.workId == seriesWorkId &&
                            it.status != com.comics8.core.download.DownloadItemStatus.FAILED
                    }
                    .map { it.task.episode.wrId }
                    .toSet()
            }
            DownloadOptionsDialog(
                series = currentSeries,
                episodes = state.downloadCatalog,
                downloadedWrIds = state.downloadedWrIds,
                queuedWrIds = queuedWrIds,
                catalogLoading = state.downloadCatalogLoading,
                onDismiss = controller::closeDownloadOptions,
                onConfirm = { episodes ->
                    controller.startDownloadEpisodes(episodes) { res ->
                        val message = if (res.enqueuedCount > 0) {
                            strings.toastDownloadEnqueued(res.enqueuedCount)
                        } else {
                            strings.toastDownloadAlreadyHandled
                        }
                        uiScope.launch { bridge.showToast(message) }
                    }
                },
            )
        }
        if (state.showPageJump) {
            PageJumpDialog(
                current = if (state.screen == AppScreen.Series) state.episodePage else state.page,
                last = if (state.screen == AppScreen.Series) state.episodeLastPage else state.lastPage,
                onDismiss = { controller.togglePageJump(false) },
                onConfirm = { page ->
                    if (state.screen == AppScreen.Series) {
                        controller.goToEpisodePage(page)
                    } else {
                        controller.goToPage(page)
                    }
                },
            )
        }
        if (state.showUpdateDialog) {
            UpdateDialog(
                updateState = state.updateState,
                onDismiss = controller::dismissUpdateDialog,
                onConfirmUpdate = onConfirmUpdate,
                confirmActionLabel = updateConfirmActionLabel,
            )
        }
        state.networkDraft?.let { draft ->
            NetworkSourceDialog(
                draft = draft,
                testing = state.networkTesting,
                testMessage = state.networkTestMessage,
                testSucceeded = state.networkTestSucceeded,
                onChange = controller::updateNetworkDraft,
                onTest = controller::testNetworkConnection,
                onRegister = controller::registerNetworkConnection,
                onDismiss = controller::closeNetworkSourceDialog,
            )
        }
        val artistPick = state.artistPick
        if (artistPick != null) {
            ArtistPickDialog(
                artists = artistPick.item.artistChoices,
                onPick = controller::pickArtist,
                onDismiss = controller::dismissArtistPick,
            )
        }
        val sourceError = state.sourceError
        if (sourceError != null) {
            SourceErrorDialog(
                message = sourceError,
                onDismiss = controller::dismissSourceError,
            )
        }
    }
}
