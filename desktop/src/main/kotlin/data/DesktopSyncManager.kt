package com.comics8.desktop.data

import com.comics8.core.network.ToonClient
import com.comics8.core.source.SourceBindingManager
import com.comics8.core.storage.ComicLocalStore
import com.comics8.core.sync.BaseSyncManager
import com.comics8.core.sync.StoreSyncStorageAdapter
import com.comics8.core.sync.SyncStorageAdapter
import com.comics8.shared.db.AppDatabase
import com.comics8.shared.db.RoomComicLocalStore
import okhttp3.OkHttpClient

class DesktopSyncStorageAdapter(
    database: AppDatabase,
    bindingManager: SourceBindingManager = SourceBindingManager.desktopGlobal,
    store: ComicLocalStore = RoomComicLocalStore(database),
) : SyncStorageAdapter by StoreSyncStorageAdapter(
    store = store,
    prefs = DesktopPropertiesPrefs(),
    bindingManager = bindingManager,
)

class DesktopSyncManager(
    database: AppDatabase,
    toonClient: ToonClient? = null,
    client: OkHttpClient = BaseSyncManager.defaultHttpClient(),
    bindingManager: SourceBindingManager = SourceBindingManager.desktopGlobal,
    store: ComicLocalStore = RoomComicLocalStore(database),
) : BaseSyncManager(
    storage = DesktopSyncStorageAdapter(database, bindingManager, store),
    toonClient = toonClient,
    client = client,
)
