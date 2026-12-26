package com.comics8.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.comics8.core.app.ComicsAppGraph
import com.comics8.core.network.ToonClient
import com.comics8.core.source.SourceBindingManager
import com.comics8.core.source.SourceBootstrap
import com.comics8.core.source.SourceLocator
import com.comics8.core.source.SourceRegistry
import com.comics8.core.source.js.JsPackStore
import com.comics8.core.source.network.NetworkSourceRuntime
import com.comics8.core.source.network.NetworkSourceStore
import com.comics8.desktop.data.DesktopPropertiesPrefs
import com.comics8.desktop.data.DesktopSourcePrefs
import com.comics8.desktop.ui.DesktopViewModel
import com.comics8.desktop.ui.Screen
import com.comics8.desktop.ui.components.DesktopPullToRefreshIndicator
import com.comics8.desktop.ui.components.desktopDiscreteScrollPaging
import com.comics8.desktop.ui.components.pickJsFile
import com.comics8.desktop.ui.reader.LocalReaderKeyDispatcher
import com.comics8.desktop.ui.reader.ReaderKeyDispatcher
import com.comics8.desktop.ui.reader.ReaderPane
import com.comics8.desktop.ui.reader.isReaderKeyDispatchActive
import com.comics8.desktop.ui.util.DesktopCoil
import com.comics8.shared.db.AppDatabase
import com.comics8.shared.db.RoomComicLocalStore
import com.comics8.shared.db.openDesktopDatabase
import com.comics8.shared.ui.PlatformUiBridge
import com.comics8.shared.ui.SharedAppShell
import com.comics8.shared.ui.SharedPlatformRoot
import com.comics8.shared.ui.components.AppToastPill
import com.comics8.shared.ui.components.LoadingPane
import com.comics8.shared.ui.components.LocalTrackpadPinchDispatcher
import com.comics8.shared.ui.components.MacTrackpadPinchBridge
import com.comics8.shared.ui.components.TrackpadPinchDispatcher
import com.comics8.shared.ui.defaultBackupFileName
import com.comics8.shared.ui.theme.ComicsTheme
import com.comics8.shared.ui.theme.LocalStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.skia.Image
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val WINDOW_INACTIVE_TRIM_DELAY_MS = 20_000L

private class PreparedDesktopBootstrap(
    val home: File,
    val jsPackStore: JsPackStore,
    val networkSourceStore: NetworkSourceStore,
    val loadedSources: SourceBootstrap.LoadedSources,
    val database: AppDatabase,
    val bindingManager: SourceBindingManager,
    val syncPrefs: DesktopPropertiesPrefs,
)

private class DesktopRuntime(
    val database: AppDatabase,
    val graph: ComicsAppGraph,
    val viewModel: DesktopViewModel,
)

internal class DesktopBackHandlerStack {
    private val handlers = ArrayDeque<() -> Unit>()

    fun register(handler: () -> Unit) {
        handlers.addLast(handler)
    }

    fun unregister(handler: () -> Unit) {
        val idx = handlers.indexOfLast { it === handler }
        if (idx >= 0) {
            handlers.removeAt(idx)
        }
    }

    fun dispatch(): Boolean {
        val top = handlers.lastOrNull() ?: return false
        top()
        return true
    }
}

fun main(args: Array<String>) {
    System.setProperty("apple.awt.application.appearance", "system")
    System.setProperty("apple.laf.useScreenMenuBar", "true")
    DesktopCoil.configureSkiaMemoryLimits()
    DesktopOpenFileEvents.install()
    DesktopOpenFileEvents.acceptArgs(args.toList())

    application {
        val isClosing = remember { AtomicBoolean(false) }
        val exitRef = remember { AtomicReference<(() -> Unit)?>(null) }
        var runtime by remember { mutableStateOf<DesktopRuntime?>(null) }

        LaunchedEffect(Unit) {
            val prepared = withContext(Dispatchers.IO) {
                val home = File(System.getProperty("user.home"))
                val jsPackStore = JsPackStore.desktopDefault(home)
                val networkSourceStore = NetworkSourceStore(
                    File(home, ".comics8/network-connections.json"),
                    File(home, ".comics8/cache/library-index/network"),
                )
                val loadedSources = SourceBootstrap.prepare(jsPackStore, networkSourceStore)
                val database = openDesktopDatabase()
                try {
                    val bindingManager = SourceBindingManager.desktopDefault(home)
                    val syncPrefs = DesktopPropertiesPrefs()
                    PreparedDesktopBootstrap(
                        home = home,
                        jsPackStore = jsPackStore,
                        networkSourceStore = networkSourceStore,
                        loadedSources = loadedSources,
                        database = database,
                        bindingManager = bindingManager,
                        syncPrefs = syncPrefs,
                    )
                } catch (e: CancellationException) {
                    database.close()
                    throw e
                }
            }
            try {
                val registry = SourceRegistry()
                DesktopSourcePrefs.registry = registry
                DesktopSourcePrefs.migrateIfNeeded()
                SourceBootstrap.registerAndMigrate(
                    loaded = prepared.loadedSources,
                    registry = registry,
                    jsPackStore = prepared.jsPackStore,
                    sourceSettings = DesktopSourcePrefs,
                )
                val locator = SourceLocator { registry }
                val cacheDir = File(prepared.home, ".comics8/http-cache")
                val toonClient = ToonClient(ToonClient.defaultClient(cacheDir), sources = locator).also { client ->
                    val imageClient = ToonClient.newImageHttpClient(client.httpClient, registry)
                    DesktopCoil.configure(imageClient, registry)
                }
                val localStore = RoomComicLocalStore(prepared.database)
                val graph = ComicsAppGraph.create(
                    localStore = localStore,
                    syncPrefs = prepared.syncPrefs,
                    sourceSettings = DesktopSourcePrefs,
                    registry = registry,
                    toonClient = toonClient,
                    bindingManager = prepared.bindingManager,
                    downloadsDir = File(prepared.home, ".comics8/downloads"),
                    localLibraryIndexFile = File(prepared.home, ".comics8/cache/library-index/local.json"),
                    localRoots = { DesktopSourcePrefs.libraryRoots().map { File(it) } },
                )
                graph.downloadManager.restoreQueue()
                val viewModel = DesktopViewModel(
                    repository = graph.repository,
                    jsPackStore = prepared.jsPackStore,
                    networkSourceStore = prepared.networkSourceStore,
                    onRequestExit = { exitRef.get()?.invoke() },
                )
                runtime = DesktopRuntime(prepared.database, graph, viewModel)
            } catch (e: CancellationException) {
                prepared.database.close()
                throw e
            }
        }

        val activeRuntime = runtime
        val currentRuntime by rememberUpdatedState(activeRuntime)

        DisposableEffect(activeRuntime) {
            if (activeRuntime == null) {
                onDispose {}
            } else {
                val openFileRegistration = DesktopOpenFileEvents.listen(activeRuntime.viewModel::openExternalArchive)
                onDispose {
                    openFileRegistration.close()
                    activeRuntime.viewModel.close()
                    activeRuntime.graph.close()
                    activeRuntime.database.close()
                    NetworkSourceRuntime.disconnectAll()
                    DesktopCoil.close()
                }
            }
        }

        val isFullscreen by remember(activeRuntime) {
            activeRuntime?.viewModel?.state?.map { it.isFullscreen }?.distinctUntilChanged()
                ?: flowOf(false)
        }.collectAsState(initial = activeRuntime?.viewModel?.state?.value?.isFullscreen ?: false)

        val isViewerPinchActive by remember(activeRuntime) {
            activeRuntime?.viewModel?.state?.map {
                it.screen == Screen.Reader &&
                    !it.showDownloadOptions &&
                    !it.showPageJump &&
                    !it.showUpdateDialog
            }?.distinctUntilChanged() ?: flowOf(false)
        }.collectAsState(initial = false)

        val readerKeyDispatcher = remember { ReaderKeyDispatcher() }
        val backHandlerStack = remember { DesktopBackHandlerStack() }

        val windowState = rememberWindowState(
            width = 1280.dp,
            height = 900.dp,
            placement = if (isFullscreen) WindowPlacement.Fullscreen else WindowPlacement.Floating,
        )

        LaunchedEffect(isFullscreen) {
            val target = if (isFullscreen) WindowPlacement.Fullscreen else WindowPlacement.Floating
            if (windowState.placement != target) {
                windowState.placement = target
            }
        }

        LaunchedEffect(windowState, activeRuntime) {
            val vm = activeRuntime?.viewModel ?: return@LaunchedEffect
            snapshotFlow { windowState.placement == WindowPlacement.Fullscreen }
                .distinctUntilChanged()
                .collect { placedFullscreen ->
                    if (placedFullscreen != vm.state.value.isFullscreen) {
                        vm.controller.updateState { it.copy(isFullscreen = placedFullscreen) }
                    }
                }
        }

        val closeScope = rememberCoroutineScope()
        val requestGracefulExit: () -> Unit = remember(closeScope) {
            {
                if (isClosing.compareAndSet(false, true)) {
                    closeScope.launch {
                        val vm = currentRuntime?.viewModel
                        if (vm != null) {
                            withTimeoutOrNull(1_500L) {
                                vm.controller.flushAndSyncOnBackground().join()
                            }
                        }
                        exitApplication()
                    }
                }
            }
        }
        SideEffect {
            exitRef.set(requestGracefulExit)
        }

        Window(
            onCloseRequest = requestGracefulExit,
            title = "Comics8",
            icon = rememberApplicationIcon(),
            state = windowState,
            onKeyEvent = { event ->
                val vm = currentRuntime?.viewModel ?: return@Window false
                if (event.type == KeyEventType.KeyDown) {
                    val key = event.key
                    val isCmd = event.isMetaPressed || event.isCtrlPressed
                    val isAlt = event.isAltPressed
                    val isBack =
                        (isCmd && (key == Key.DirectionLeft || key == Key.LeftBracket || event.utf16CodePoint == '['.code)) ||
                        (isAlt && (key == Key.DirectionLeft || key == Key.LeftBracket || event.utf16CodePoint == '['.code))
                    val isForward =
                        (isCmd && (key == Key.DirectionRight || key == Key.RightBracket || event.utf16CodePoint == ']'.code)) ||
                        (isAlt && (key == Key.DirectionRight || key == Key.RightBracket || event.utf16CodePoint == ']'.code))

                    when {
                        isBack -> {
                            if (!backHandlerStack.dispatch()) {
                                vm.controller.goBack()
                            }
                            true
                        }
                        isForward -> {
                            vm.controller.goForward()
                            true
                        }
                        key == Key.Escape -> {
                            if (!backHandlerStack.dispatch()) {
                                vm.controller.goBack()
                            }
                            true
                        }
                        vm.state.value.isReaderKeyDispatchActive() -> readerKeyDispatcher.dispatch(event)
                        else -> false
                    }
                } else false
            },
        ) {
            DisposableEffect(window) {
                DesktopOpenFileEvents.onBringToFront = {
                    windowState.isMinimized = false
                    if ((window.extendedState and Frame.ICONIFIED) != 0) {
                        window.extendedState = window.extendedState and Frame.ICONIFIED.inv()
                    }
                    window.toFront()
                    window.requestFocus()
                }
                var inactiveTrimJob: Job? = null
                val listener = object : java.awt.event.WindowAdapter() {
                    override fun windowActivated(e: java.awt.event.WindowEvent?) {
                        inactiveTrimJob?.cancel()
                        inactiveTrimJob = null
                    }

                    override fun windowIconified(e: java.awt.event.WindowEvent?) {
                        inactiveTrimJob?.cancel()
                        inactiveTrimJob = null
                        currentRuntime?.viewModel?.controller?.flushAndSyncOnBackground()
                        DesktopCoil.trimMemory()
                    }

                    override fun windowDeactivated(e: java.awt.event.WindowEvent?) {
                        currentRuntime?.viewModel?.controller?.flushAndSyncOnBackground()
                        inactiveTrimJob?.cancel()
                        inactiveTrimJob = closeScope.launch {
                            delay(WINDOW_INACTIVE_TRIM_DELAY_MS)
                            DesktopCoil.trimMemory()
                        }
                    }
                }
                window.addWindowListener(listener)
                onDispose {
                    inactiveTrimJob?.cancel()
                    DesktopOpenFileEvents.onBringToFront = null
                    window.removeWindowListener(listener)
                }
            }

            val trackpadPinchDispatcher = remember { TrackpadPinchDispatcher() }

            DisposableEffect(window, isViewerPinchActive) {
                if (!isViewerPinchActive) {
                    onDispose {}
                } else {
                    val handle = MacTrackpadPinchBridge.install(window.rootPane) { magnificationDelta ->
                        trackpadPinchDispatcher.dispatch(magnificationDelta)
                    }
                    onDispose { handle.close() }
                }
            }

            CompositionLocalProvider(
                LocalTrackpadPinchDispatcher provides trackpadPinchDispatcher,
                LocalReaderKeyDispatcher provides readerKeyDispatcher,
            ) {
                ComicsTheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        if (activeRuntime == null) {
                            LoadingPane(modifier = Modifier.fillMaxSize())
                        } else {
                            ComicsDesktopApp(
                                viewModel = activeRuntime.viewModel,
                                backHandlerStack = backHandlerStack,
                                parentWindow = window,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberApplicationIcon(): BitmapPainter = remember {
    val bytes = checkNotNull(object {}.javaClass.getResourceAsStream("/icon.png")) {
        "Missing desktop application icon"
    }.use { it.readBytes() }
    Image.makeFromEncoded(bytes).use { BitmapPainter(it.toComposeImageBitmap()) }
}

@Composable
internal fun ComicsDesktopApp(
    viewModel: DesktopViewModel,
    backHandlerStack: DesktopBackHandlerStack = remember { DesktopBackHandlerStack() },
    parentWindow: Frame? = null,
) {
    val state by viewModel.state.collectAsState()
    var toastMessage by remember { mutableStateOf<String?>(null) }
    var toastNonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(toastNonce) {
        if (toastNonce > 0 && toastMessage != null) {
            delay(2_200L)
            toastMessage = null
        }
    }
    val platformBridge = remember {
        object : PlatformUiBridge {
            override fun copyToClipboard(label: String, text: String) {
                try {
                    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
                } catch (_: Exception) {
                }
            }

            override fun showToast(message: String) {
                if (message.isNotBlank()) {
                    toastMessage = message
                    toastNonce++
                }
            }
        }
    }
    val backHandler: @Composable (Boolean, () -> Unit) -> Unit = remember(backHandlerStack) {
        { enabled, onBack ->
            val currentOnBack by rememberUpdatedState(onBack)
            val callback = remember { { currentOnBack() } }
            DisposableEffect(backHandlerStack, enabled) {
                if (enabled) {
                    backHandlerStack.register(callback)
                    onDispose { backHandlerStack.unregister(callback) }
                } else {
                    onDispose {}
                }
            }
        }
    }

    SharedPlatformRoot(
        appLanguage = state.appLanguage,
        platformBridge = platformBridge,
        backHandler = backHandler,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            ComicsDesktopAppContent(
                state = state,
                viewModel = viewModel,
                parentWindow = parentWindow,
            )
            val message = toastMessage
            AnimatedVisibility(
                visible = message != null,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it }),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp),
            ) {
                if (message != null) {
                    AppToastPill(message)
                }
            }
        }
    }
}

@Composable
private fun ComicsDesktopAppContent(
    state: com.comics8.desktop.ui.DesktopUiState,
    viewModel: DesktopViewModel,
    parentWindow: Frame?,
) {
    val strings = LocalStrings.current
    val controller = viewModel.controller
    SharedAppShell(
        state = state,
        controller = controller,
        appVersion = DesktopVersion.VERSION_NAME,
        compactTopBar = false,
        updateConfirmActionLabel = strings.actionUpdateAndRestart,
        onConfirmUpdate = controller::startUpdate,
        onImportJs = { pickJsFile()?.let(viewModel::importJsFile) },
        onPickLocalFolder = controller::addLibraryRootFromPicker,
        onRemoveLocalFolder = { controller.removeLibraryRoot(it) },
        onExportBackup = { onResult ->
            try {
                val dialog = FileDialog(parentWindow, strings.titleSaveBackupFile, FileDialog.SAVE)
                dialog.file = defaultBackupFileName()
                dialog.isVisible = true
                val dir = dialog.directory
                val file = dialog.file
                if (dir != null && file != null) {
                    viewModel.exportBackup(File(dir, file), onResult)
                }
            } catch (e: Exception) {
                onResult(false, "${strings.msgBackupExportFailed}: ${e.message}")
            }
        },
        onImportBackup = { onResult ->
            try {
                val dialog = FileDialog(parentWindow, strings.titleOpenBackupFile, FileDialog.LOAD)
                dialog.setFilenameFilter { _, name -> name.endsWith(".json", ignoreCase = true) }
                dialog.isVisible = true
                val dir = dialog.directory
                val file = dialog.file
                if (dir != null && file != null) {
                    viewModel.importBackup(File(dir, file), onResult)
                }
            } catch (e: Exception) {
                onResult(false, "${strings.msgBackupRestoreFailed}: ${e.message}")
            }
        },
        readerContent = {
            ReaderPane(
                state = state,
                viewModel = viewModel,
                modifier = Modifier.fillMaxSize(),
            )
        },
        browsePaneWrapper = { gridState, paneContent ->
            val canSwipePage = state.tab?.paginated == true && !state.loading && !state.isSearch && state.lastPage > 1
            val canPullRefresh = state.activeSourceId != null && !state.loading
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .desktopDiscreteScrollPaging(
                        enabled = { canSwipePage },
                        onAdvance = { if (state.page < state.lastPage) controller.nextPage() },
                        onRetreat = { if (state.page > 1) controller.prevPage() },
                        onPullRefresh = if (canPullRefresh) { { controller.refresh() } } else null,
                        isAtTop = { !gridState.canScrollBackward },
                    ),
            ) {
                paneContent(Modifier.fillMaxSize())
                DesktopPullToRefreshIndicator(
                    refreshing = state.refreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        },
        seriesPaneWrapper = { listState, paneContent ->
            val canSwipePage = !state.episodeLoading
            val canPullRefresh = !state.episodeLoading && !state.refreshing
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .desktopDiscreteScrollPaging(
                        enabled = { canSwipePage },
                        onAdvance = {
                            if (state.episodePage < state.episodeLastPage) {
                                controller.nextEpisodePage()
                            }
                        },
                        onRetreat = {
                            if (state.episodePage > 1) {
                                controller.prevEpisodePage()
                            } else {
                                controller.closeSeries()
                            }
                        },
                        onPullRefresh = if (canPullRefresh) { { controller.refresh() } } else null,
                        isAtTop = { !listState.canScrollBackward },
                    ),
            ) {
                paneContent(Modifier.fillMaxSize())
                DesktopPullToRefreshIndicator(
                    refreshing = state.refreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        },
    )
}
