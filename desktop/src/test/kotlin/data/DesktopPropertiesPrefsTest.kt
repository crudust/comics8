package com.comics8.desktop.data

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class DesktopPropertiesPrefsTest {
    @Test
    fun persistsAndRemovesValuesAtomicallyWithoutLeavingPartFiles() {
        val dir = createTempDirectory("desktop-props-prefs").toFile()
        try {
            val file = File(dir, "sync.properties")
            val prefs = DesktopPropertiesPrefs(file)

            prefs.putString("master_key", "secret-key")
            prefs.putString("server_url", "https://sync.example.com")
            assertThat(file.exists()).isTrue()
            assertThat(File(dir, "sync.properties.part").exists()).isFalse()

            val reloaded = DesktopPropertiesPrefs(file)
            assertThat(reloaded.contains("master_key")).isTrue()
            assertThat(reloaded.getString("master_key", null)).isEqualTo("secret-key")
            assertThat(reloaded.getString("server_url", null)).isEqualTo("https://sync.example.com")

            reloaded.putString("master_key", null)
            val afterDelete = DesktopPropertiesPrefs(file)
            assertThat(afterDelete.contains("master_key")).isFalse()
            assertThat(afterDelete.getString("master_key", null)).isNull()
            assertThat(afterDelete.getString("server_url", null)).isEqualTo("https://sync.example.com")
            assertThat(File(dir, "sync.properties.part").exists()).isFalse()
        } finally {
            dir.deleteRecursively()
        }
    }
}
