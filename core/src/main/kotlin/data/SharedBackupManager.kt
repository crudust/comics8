package com.comics8.core.data

import com.comics8.core.backup.BackupWire
import com.comics8.core.backup.BackupWireCodec
import com.comics8.core.backup.toBackupWire
import com.comics8.core.backup.toRecord
import com.comics8.core.model.BackupResult
import com.comics8.core.model.BackupStats
import com.comics8.core.storage.ComicLocalStore

object SharedBackupManager {
    const val BACKUP_VERSION = BackupWireCodec.VERSION

    suspend fun createBackupJson(
        store: ComicLocalStore,
        nowMillis: () -> Long = System::currentTimeMillis,
    ): String {
        val favorites = store.getAllFavorites()
        val history = store.getAllHistory()
        val episodes = store.getAllReadEpisodes()
        val settings = store.getAllReaderSettings()

        return BackupWireCodec.encode(
            BackupWire(
                exportedAt = nowMillis(),
                favorites = favorites.map { it.toBackupWire() },
                history = history.map { it.toBackupWire() },
                readEpisodes = episodes.map { it.toBackupWire() },
                readerSettings = settings.map { it.toBackupWire() },
            ),
        )
    }

    suspend fun restoreBackupJson(store: ComicLocalStore, jsonString: String): BackupResult {
        return try {
            val backup = BackupWireCodec.decode(jsonString)
            val favorites = backup.favorites.mapNotNull { it.toRecord(allowLocal = true) }
            val history = backup.history.mapNotNull { it.toRecord(allowLocal = true) }
            val episodes = backup.readEpisodes.mapNotNull { it.toRecord(allowLocal = true) }
            val settings = backup.readerSettings.mapNotNull { it.toRecord(allowLocal = true) }

            store.inTransaction {
                if (favorites.isNotEmpty()) {
                    store.upsertFavorites(favorites)
                    store.deleteTombstones("FAVORITE", favorites.map { it.workId().storageKey() })
                }
                if (history.isNotEmpty()) {
                    store.upsertHistoryAll(history)
                    store.deleteTombstones("HISTORY", history.map { it.workId().storageKey() })
                }
                if (episodes.isNotEmpty()) {
                    store.upsertReadEpisodes(episodes)
                    store.deleteTombstones("EPISODE", episodes.map { it.workId().storageKey() }.distinct())
                }
                if (settings.isNotEmpty()) store.upsertReaderSettings(settings)
            }

            BackupResult(
                success = true,
                message = "복원 완료",
                favoriteCount = favorites.size,
                historyCount = history.size,
                episodeCount = episodes.size,
                settingCount = settings.size,
            )
        } catch (e: Exception) {
            BackupResult(
                success = false,
                message = "백업 파일 형식이 올바르지 않습니다: ${e.localizedMessage ?: "알 수 없는 오류"}",
            )
        }
    }

    suspend fun getStats(store: ComicLocalStore): BackupStats {
        return BackupStats(
            favoriteCount = store.countFavorites(),
            historyCount = store.countHistory(),
            episodeCount = store.countReadEpisodes(),
            settingCount = store.countReaderSettings(),
        )
    }
}
