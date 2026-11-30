package com.comics8.desktop.data

import com.comics8.core.storage.KeyValuePrefs
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

class DesktopPropertiesPrefs(
    private val configFile: File = File(System.getProperty("user.home"), ".comics8/sync.properties"),
) : KeyValuePrefs {
    private val properties = Properties().apply {
        if (configFile.exists()) {
            try {
                configFile.inputStream().use { load(it) }
            } catch (_: Exception) {
            }
        }
    }

    private fun savePropertiesLocked() {
        try {
            val parent = configFile.parentFile
            parent?.mkdirs()
            val tmp = File(parent, "${configFile.name}.part")
            tmp.outputStream().use { properties.store(it, "Comics8 Sync Configuration") }
            try {
                Files.move(
                    tmp.toPath(),
                    configFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: Exception) {
                try {
                    Files.move(tmp.toPath(), configFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } catch (_: Exception) {
                    tmp.copyTo(configFile, overwrite = true)
                    tmp.delete()
                }
            }
            configFile.setReadable(false, false)
            configFile.setWritable(false, false)
            configFile.setReadable(true, true)
            configFile.setWritable(true, true)
        } catch (_: Exception) {
        }
    }

    @Synchronized
    override fun contains(key: String): Boolean = properties.containsKey(key)

    @Synchronized
    override fun getString(key: String, defaultValue: String?): String? =
        properties.getProperty(key, defaultValue)

    @Synchronized
    override fun putString(key: String, value: String?) {
        if (value == null) {
            properties.remove(key)
        } else {
            properties.setProperty(key, value)
        }
        savePropertiesLocked()
    }
}
