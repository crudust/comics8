package com.comics8.core.app

import com.comics8.core.i18n.AppStrings
import com.comics8.core.model.AppUpdateState
import com.comics8.core.source.SourceSettings
import com.comics8.core.storage.KeyValuePrefs
import java.io.File

interface PlatformHost {
    val prefs: KeyValuePrefs
    val sourceSettings: SourceSettings
    val localLibraryIndexFile: File
    fun materializeLocalRoots(): List<File>

    fun clearImageMemory() {}
    fun trimImageMemory() {}
    fun clearImageFailures() {}

    fun pickLibraryFolder(): File? = null
    fun onLocalFolderAdded(path: String) {}
    fun onLocalFolderRemoved(path: String) {}

    val appVersionName: String
    val appVersionCode: Int
    val isPlayStoreBuild: Boolean get() = false

    suspend fun checkForAppUpdate(serverUrl: String, strings: AppStrings): AppUpdateState
    suspend fun downloadAndInstallUpdate(downloadUrl: String, onProgress: (Float) -> Unit): Result<Unit>

    fun scheduleBackgroundRefresh(enabled: Boolean, intervalMinutes: Long) {}
    fun checkNotificationPermission(): Boolean = true
    fun initialNotificationEnabled(): Boolean = true
    fun initialNotificationIntervalMinutes(): Long = 60L
    fun setNotificationEnabled(enabled: Boolean) {}
    fun setNotificationIntervalMinutes(minutes: Long) {}

    val initialViewportWidthDp: Int get() = 0
    val initialViewportHeightDp: Int get() = 0
}
