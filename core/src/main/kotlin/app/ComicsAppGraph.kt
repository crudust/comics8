package com.comics8.core.app

import com.comics8.core.data.DownloadNotificationSink
import com.comics8.core.data.SharedDownloadManager
import com.comics8.core.data.SharedToonRepository
import com.comics8.core.network.ToonClient
import com.comics8.core.source.SourceBindingManager
import com.comics8.core.source.SourceRegistry
import com.comics8.core.source.SourceSettings
import com.comics8.core.source.WorkId
import com.comics8.core.source.local.LibraryScanIndex
import com.comics8.core.source.local.LocalSource
import com.comics8.core.storage.ComicLocalStore
import com.comics8.core.storage.KeyValuePrefs
import com.comics8.core.sync.BaseSyncManager
import com.comics8.core.sync.StoreSyncStorageAdapter
import okhttp3.OkHttpClient
import java.io.File

/**
 * Shared application data-layer object graph used by both Android (`ComicsApp`) and Desktop (`Main`).
 *
 * Centralizes `LocalSource` registration, `BaseSyncManager` (sharing `toonClient.httpClient` proxy
 * selector, authenticator, and connection pool), `SharedDownloadManager`, and `SharedToonRepository`.
 */
class ComicsAppGraph(
    val localStore: ComicLocalStore,
    val syncManager: BaseSyncManager,
    val downloadManager: SharedDownloadManager,
    val repository: SharedToonRepository,
) : AutoCloseable {
    override fun close() {
        repository.close()
        downloadManager.close()
        syncManager.close()
    }

    companion object {
        fun create(
            localStore: ComicLocalStore,
            syncPrefs: KeyValuePrefs,
            sourceSettings: SourceSettings,
            registry: SourceRegistry,
            toonClient: ToonClient,
            bindingManager: SourceBindingManager,
            downloadsDir: File,
            localLibraryIndexFile: File,
            localRoots: () -> List<File>,
            isSourceEnabled: (String) -> Boolean = { id -> sourceSettings.isEnabled(id) },
            installedIds: () -> Set<String> = { sourceSettings.installedIds() },
            downloadNotifications: DownloadNotificationSink = DownloadNotificationSink.NO_OP,
            syncHttpClient: OkHttpClient = BaseSyncManager.defaultHttpClient(toonClient.httpClient),
            now: () -> Long = { System.currentTimeMillis() },
        ): ComicsAppGraph {
            if (!registry.contains(WorkId.LOCAL_SOURCE)) {
                registry.add(
                    LocalSource(
                        roots = localRoots,
                        index = LibraryScanIndex(localLibraryIndexFile),
                    ),
                )
            }
            val syncStorage = StoreSyncStorageAdapter(
                store = localStore,
                prefs = syncPrefs,
                bindingManager = bindingManager,
            )
            val syncManager = BaseSyncManager(
                storage = syncStorage,
                toonClient = toonClient,
                client = syncHttpClient,
            )
            val downloadManager = SharedDownloadManager(
                store = localStore,
                client = toonClient,
                isSourceEnabled = isSourceEnabled,
                baseDir = downloadsDir,
                sources = registry,
                installedIds = installedIds,
                notifications = downloadNotifications,
            )
            val repository = SharedToonRepository(
                client = toonClient,
                store = localStore,
                sourceSettings = sourceSettings,
                syncManager = syncManager,
                downloadManager = downloadManager,
                now = now,
                sources = registry,
                isSourceEnabled = isSourceEnabled,
                installedIds = installedIds,
                bindingManager = bindingManager,
            )
            repository.applyPreferences { id ->
                sourceSettings.language(id)?.ifBlank { null }
            }
            return ComicsAppGraph(
                localStore = localStore,
                syncManager = syncManager,
                downloadManager = downloadManager,
                repository = repository,
            )
        }
    }
}
