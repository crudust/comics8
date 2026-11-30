package com.comics8.core.source

import com.comics8.core.source.js.JsPackStore
import com.comics8.core.source.network.NetworkSourceConfig
import com.comics8.core.source.network.NetworkSourceStore
import com.comics8.core.source.network.loadSources

/**
 * Shared startup source loader and legacy ID migration used by both Android and Desktop.
 */
object SourceBootstrap {
    fun loadAndMigrate(
        registry: SourceRegistry,
        jsPackStore: JsPackStore,
        networkSourceStore: NetworkSourceStore,
        sourceSettings: SourceSettings,
    ): List<String> {
        val loadedJs = jsPackStore.loadInto(registry)
        val networkSources = networkSourceStore.loadSources()
        networkSources.forEach(registry::add)

        val currentInstalled = sourceSettings.installedIds()
        val migratedInstalled = currentInstalled.map(NetworkSourceConfig::normalizeId).toSet()
        sourceSettings.storedActiveRaw()?.let { active ->
            val migrated = NetworkSourceConfig.normalizeId(active)
            if (migrated != active) {
                sourceSettings.setActiveSourceId(migrated)
            }
        }
        val loadedIds = loadedJs.map { it.id } + networkSources.map { it.id }
        val nextInstalled = migratedInstalled + loadedIds
        if (loadedIds.isNotEmpty() || nextInstalled != currentInstalled) {
            sourceSettings.setInstalledIds(nextInstalled)
        }
        return loadedIds
    }
}
