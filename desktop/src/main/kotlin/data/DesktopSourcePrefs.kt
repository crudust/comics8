package com.comics8.desktop.data

import com.comics8.core.source.KeyValueSourcePreferenceStore
import com.comics8.core.source.SourceRegistry
import com.comics8.core.source.SourceSettings
import com.comics8.core.source.StoredSourceSettings
import com.comics8.core.storage.KeyValuePrefs
import java.util.prefs.Preferences

private val desktopPrefs: Preferences = Preferences.userRoot().node("com.comics8.desktop")
private val desktopKeyValuePrefs: KeyValuePrefs = JavaPreferencesKeyValuePrefs(desktopPrefs)
private val desktopStored = StoredSourceSettings(KeyValueSourcePreferenceStore(desktopKeyValuePrefs)) { sourceId ->
    DesktopSourcePrefs.registry.getOrNull(sourceId)?.defaultLanguage
}

internal fun defaultDesktopKeyValuePrefs(): KeyValuePrefs = desktopKeyValuePrefs

object DesktopSourcePrefs : SourceSettings by desktopStored {

    @Volatile
    lateinit var registry: SourceRegistry

    fun migrateIfNeeded() = desktopStored.migrateIfNeeded()
}

internal class JavaPreferencesKeyValuePrefs(
    private val prefs: Preferences,
) : KeyValuePrefs {
    override fun contains(key: String): Boolean = try {
        key in prefs.keys()
    } catch (_: Exception) {
        false
    }

    override fun getString(key: String, defaultValue: String?): String? =
        prefs.get(key, defaultValue)

    override fun putString(key: String, value: String?) {
        if (value == null) prefs.remove(key) else prefs.put(key, value)
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        prefs.getBoolean(key, defaultValue)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.putBoolean(key, value)
    }

    override fun getInt(key: String, defaultValue: Int): Int =
        prefs.getInt(key, defaultValue)

    override fun putInt(key: String, value: Int) {
        prefs.putInt(key, value)
    }

    override fun getLong(key: String, defaultValue: Long): Long =
        prefs.getLong(key, defaultValue)

    override fun putLong(key: String, value: Long) {
        prefs.putLong(key, value)
    }
}
