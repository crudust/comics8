package com.comics8.desktop.ui

import com.comics8.core.app.PlatformHost
import com.comics8.core.app.SharedAppController
import com.comics8.core.data.SharedToonRepository
import com.comics8.core.i18n.AppStrings
import com.comics8.core.model.AppUpdateState
import com.comics8.core.model.EpisodeItem
import com.comics8.core.source.LocalImageUri
import com.comics8.core.source.SourceSettings
import com.comics8.core.source.js.JsPackStore
import com.comics8.core.source.local.ComicArchive
import com.comics8.core.source.local.LibraryScanner
import com.comics8.core.source.local.RarArchive
import com.comics8.core.source.local.ZipImageUri
import com.comics8.core.source.network.NetworkSourceStore
import com.comics8.core.storage.KeyValuePrefs
import com.comics8.core.sync.AppUpdateChecker
import com.comics8.desktop.DesktopVersion
import com.comics8.desktop.ExternalTargetResolver
import com.comics8.desktop.data.DesktopSourcePrefs
import com.comics8.desktop.data.DesktopUpdateManager
import com.comics8.desktop.data.defaultDesktopKeyValuePrefs
import com.comics8.desktop.ui.util.DesktopCoil
import com.comics8.desktop.ui.util.DesktopFolderPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import kotlin.system.exitProcess

class DesktopViewModel(
    val repository: SharedToonRepository,
    jsPackStore: JsPackStore,
    networkSourceStore: NetworkSourceStore,
    private val pickLibraryFolder: () -> File? = { DesktopFolderPicker.pickDirectory() },
    private val keyValuePrefs: KeyValuePrefs = defaultDesktopKeyValuePrefs(),
    private val onRequestExit: () -> Unit = { exitProcess(0) },
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var externalOpenJob: Job? = null

    private val platform = object : PlatformHost {
        override val prefs: KeyValuePrefs = keyValuePrefs
        override val sourceSettings: SourceSettings = DesktopSourcePrefs
        override val localLibraryIndexFile: File =
            File(System.getProperty("user.home"), ".comics8/cache/library-index/local.json")

        override fun materializeLocalRoots(): List<File> =
            DesktopSourcePrefs.libraryRoots().map { File(it) }

        override fun clearImageMemory() {
            DesktopCoil.clearMemory()
        }

        override fun trimImageMemory() {
            DesktopCoil.trimMemory()
        }

        override fun clearImageFailures() {
            DesktopCoil.clearFailures()
        }

        override fun pickLibraryFolder(): File? = this@DesktopViewModel.pickLibraryFolder()

        override val appVersionName: String = DesktopVersion.VERSION_NAME
        override val appVersionCode: Int = DesktopVersion.VERSION_CODE

        override suspend fun checkForAppUpdate(serverUrl: String, strings: AppStrings): AppUpdateState =
            withContext(Dispatchers.IO) {
                AppUpdateChecker.checkDesktopUpdate(
                    currentVersionName = appVersionName,
                    currentVersionCode = appVersionCode,
                    serverUrl = serverUrl,
                    strings = strings,
                )
            }

        override suspend fun downloadAndInstallUpdate(
            downloadUrl: String,
            onProgress: (Float) -> Unit,
        ): Result<Unit> = DesktopUpdateManager.downloadAndApplyUpdate(
            downloadUrl = downloadUrl,
            onProgress = onProgress,
            onRequestExit = onRequestExit,
        )
    }

    val controller: SharedAppController = SharedAppController(
        scope = scope,
        repository = repository,
        jsPackStore = jsPackStore,
        networkSourceStore = networkSourceStore,
        platform = platform,
    )

    val state: StateFlow<DesktopUiState> = controller.state

    override fun close() {
        externalOpenJob?.cancel()
        controller.close()
        scope.cancel()
    }

    fun importJsFile(file: File) {
        scope.launch {
            try {
                val script = withContext(Dispatchers.IO) {
                    if (file.length() > JsPackStore.MAX_SCRIPT_BYTES) {
                        throw IllegalArgumentException("파일이 너무 큽니다")
                    }
                    file.inputStream().use { JsPackStore.readCapped(it) }
                }
                controller.importJsScript(script, file.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                controller.setSourceError(e.message?.ifBlank { null } ?: "파일을 읽을 수 없습니다")
            }
        }
    }

    fun exportBackup(file: File, onResult: (Boolean, String) -> Unit) =
        controller.exportBackupWithWriter({ json -> file.writeText(json, Charsets.UTF_8) }, onResult)

    fun importBackup(file: File, onResult: (Boolean, String) -> Unit) =
        controller.importBackupWithReader({ file.readText(Charsets.UTF_8) }, onResult)

    fun openExternalArchive(file: File) {
        externalOpenJob?.cancel()
        externalOpenJob = scope.launch {
            val (target, resolved, exists) = withContext(Dispatchers.IO) {
                val normalized = try {
                    file.toPath().toAbsolutePath().normalize().toFile()
                } catch (_: Exception) {
                    file.absoluteFile
                }
                val found = ExternalTargetResolver.resolve(normalized)
                val doesExist = if (found != null) {
                    true
                } else {
                    normalized.exists() || try {
                        Files.exists(normalized.toPath())
                    } catch (_: Exception) {
                        false
                    }
                }
                Triple(normalized, found, doesExist)
            }
            if (resolved == null) {
                controller.setSourceError(
                    if (!exists) {
                        "파일 또는 폴더를 찾을 수 없습니다:\n${target.path}"
                    } else {
                        val supported = if (RarArchive.isSupported) "ZIP, CBZ, RAR, CBR" else "ZIP, CBZ"
                        "지원하는 만화 파일($supported)이나 이미지를 찾을 수 없습니다:\n${target.name}"
                    },
                )
                return@launch
            }

            when (resolved) {
                is ExternalTargetResolver.Target.Zip -> openExternalZip(resolved.file)
                is ExternalTargetResolver.Target.Folder -> openExternalFolder(resolved.dir, resolved.initialFile)
            }
        }
    }

    private fun openExternalZip(archive: File) {
        val title = archive.name.substringBeforeLast('.', archive.name)
        val episode = EpisodeItem(
            wrId = archive.path,
            title = title,
            date = null,
            thumbUrl = null,
            href = archive.toURI().toString(),
        )
        controller.openExternalReaderSession(episode) {
            withContext(Dispatchers.IO) {
                ComicArchive.open(archive).use { comic ->
                    comic.imageEntries().map { entry -> ZipImageUri.encode(archive, entry) }
                }
            }
        }
    }

    private fun openExternalFolder(dir: File, initialFile: File? = null) {
        val title = dir.name
        val episode = EpisodeItem(
            wrId = dir.path,
            title = title,
            date = null,
            thumbUrl = null,
            href = LocalImageUri.fromFile(dir),
        )
        controller.openExternalReaderSession(episode) {
            withContext(Dispatchers.IO) {
                val imageFiles = LibraryScanner().listFolderImages(dir)
                val images = imageFiles.map { LocalImageUri.fromFile(it) }
                if (initialFile != null) {
                    val initialName = initialFile.name
                    val idx = imageFiles.indexOfFirst { it.name.equals(initialName, ignoreCase = true) }
                    if (idx > 0) {
                        controller.updateState { curr ->
                            curr.copy(currentEpisode = curr.currentEpisode?.copy(lastReadPage = idx))
                        }
                    }
                }
                images
            }
        }
    }

    fun toggleFullscreen() = controller.toggleFullscreen()
}
