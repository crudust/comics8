package com.comics8.core.source

import com.comics8.core.source.js.JsComicSource
import com.comics8.core.source.js.JsPackStore
import com.comics8.core.source.network.NetworkLibrarySource
import com.comics8.core.source.network.NetworkSourceConfig
import com.comics8.core.source.network.NetworkSourceStore
import com.comics8.core.source.network.loadSources

/**
 * Shared startup source loader and legacy ID migration used by both Android and Desktop.
 */
object SourceBootstrap {
    data class LoadedSources(
        val jsSources: List<JsComicSource>,
        val networkSources: List<NetworkLibrarySource>,
    )

    /**
     * Parses JS packs and materializes network sources off the UI thread without mutating
     * [SourceRegistry] or [SourceSettings].
     */
    fun prepare(
        jsPackStore: JsPackStore,
        networkSourceStore: NetworkSourceStore,
    ): LoadedSources = LoadedSources(
        jsSources = jsPackStore.loadAll(),
        networkSources = networkSourceStore.loadSources(),
    )

    /**
     * Registers already-prepared sources on the UI thread and migrates legacy source IDs.
     */
    fun registerAndMigrate(
        loaded: LoadedSources,
        registry: SourceRegistry,
        jsPackStore: JsPackStore,
        sourceSettings: SourceSettings,
    ): List<String> {
        val loadedJs = jsPackStore.registerAll(registry, loaded.jsSources)
        loaded.networkSources.forEach(registry::add)

        val currentInstalled = sourceSettings.installedIds()
        val migratedInstalled = currentInstalled.map(NetworkSourceConfig::normalizeId).toSet()
        sourceSettings.storedActiveRaw()?.let { active ->
            val migrated = NetworkSourceConfig.normalizeId(active)
            if (migrated != active) {
                sourceSettings.setActiveSourceId(migrated)
            }
        }
        val loadedIds = loadedJs.map { it.id } + loaded.networkSources.map { it.id }
        val nextInstalled = migratedInstalled + loadedIds
        if (loadedIds.isNotEmpty() || nextInstalled != currentInstalled) {
            sourceSettings.setInstalledIds(nextInstalled)
        }
        return loadedIds
    }

    fun loadAndMigrate(
        registry: SourceRegistry,
        jsPackStore: JsPackStore,
        networkSourceStore: NetworkSourceStore,
        sourceSettings: SourceSettings,
    ): List<String> {
        val loaded = prepare(jsPackStore, networkSourceStore)
        return registerAndMigrate(loaded, registry, jsPackStore, sourceSettings)
    }
}
