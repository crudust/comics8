package com.comics8.core.source

import com.comics8.core.data.InMemoryKeyValuePrefs
import com.comics8.core.source.js.JsPackStore
import com.comics8.core.source.network.NetworkProtocol
import com.comics8.core.source.network.NetworkSourceConfig
import com.comics8.core.source.network.NetworkSourceStore
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class SourceBootstrapTest {
    @Test
    fun loadAndMigrateNormalizesLegacyIdsAndPersistsLoadedNetworkSources() {
        val dir = createTempDirectory("source-bootstrap").toFile()
        try {
            val prefs = InMemoryKeyValuePrefs()
            val settings = StoredSourceSettings(KeyValueSourcePreferenceStore(prefs))
            settings.migrateIfNeeded()
            settings.setInstalledIds(setOf(WorkId.LOCAL_SOURCE, "network:legacy"))
            settings.setActiveSourceId("network:legacy")

            val networkStore = NetworkSourceStore(
                File(dir, "network-connections.json"),
                File(dir, "cache"),
            )
            networkStore.save(
                NetworkSourceConfig(
                    id = "network-nas",
                    name = "NAS",
                    protocol = NetworkProtocol.SMB,
                    host = "192.168.0.2",
                    share = "comics",
                ),
            )
            val registry = SourceRegistry()
            val loadedIds = SourceBootstrap.loadAndMigrate(
                registry = registry,
                jsPackStore = JsPackStore(File(dir, "js")),
                networkSourceStore = networkStore,
                sourceSettings = settings,
            )

            assertThat(loadedIds).containsExactly("network-nas")
            assertThat(registry.getOrNull("network-nas")).isNotNull()
            assertThat(settings.installedIds()).containsAtLeast(WorkId.LOCAL_SOURCE, "network-legacy", "network-nas")
            assertThat(settings.activeSourceId()).isEqualTo("network-legacy")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sourceBindingManagerPersistsAndReloadsBindingsFromFile() {
        val dir = createTempDirectory("source-binding").toFile()
        try {
            val file = File(dir, "source_bindings.json")
            val writer = SourceBindingManager(file)
            writer.bind("custom_eleven", "eleven")
            assertThat(file.exists()).isTrue()

            val reloaded = SourceBindingManager(file)
            assertThat(reloaded.hasBinding("custom_eleven")).isTrue()
            assertThat(reloaded.getCanonicalSourceId("custom_eleven")).isEqualTo("eleven")
            assertThat(reloaded.getLocalSourceId("eleven")).isEqualTo("custom_eleven")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun prepareDoesNotMutateRegistryUntilRegisterAndMigrate() {
        val dir = createTempDirectory("source-bootstrap-split").toFile()
        try {
            val prefs = InMemoryKeyValuePrefs()
            val settings = StoredSourceSettings(KeyValueSourcePreferenceStore(prefs))
            settings.migrateIfNeeded()
            val jsStore = JsPackStore(File(dir, "js"))
            val networkStore = NetworkSourceStore(
                File(dir, "network-connections.json"),
                File(dir, "cache"),
            )
            networkStore.save(
                NetworkSourceConfig(
                    id = "network-split",
                    name = "SplitNAS",
                    protocol = NetworkProtocol.SMB,
                    host = "192.168.0.3",
                    share = "comics",
                ),
            )
            val registry = SourceRegistry()

            val loaded = SourceBootstrap.prepare(jsStore, networkStore)
            assertThat(registry.all()).isEmpty()
            assertThat(loaded.networkSources.map { it.id }).containsExactly("network-split")

            val ids = SourceBootstrap.registerAndMigrate(loaded, registry, jsStore, settings)
            assertThat(ids).containsExactly("network-split")
            assertThat(registry.getOrNull("network-split")).isNotNull()
            assertThat(settings.installedIds()).contains("network-split")
        } finally {
            dir.deleteRecursively()
        }
    }
}
