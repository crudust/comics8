package com.comics8.shared.db

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.comics8.core.model.EpisodeListingTotal
import com.comics8.core.source.WorkId
import com.comics8.core.storage.DownloadQueueRecord
import com.comics8.core.storage.DownloadedEpisodeRecord
import com.comics8.core.storage.FavoriteRecord
import com.comics8.core.storage.ReadEpisodeRecord
import com.comics8.core.storage.ReadHistoryRecord
import com.comics8.core.storage.ReaderSettingRecord
import com.comics8.core.storage.SeenRecord
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class RoomComicLocalStoreTest {
    @Test
    fun roundTripsAllEightTablesThroughComicLocalStore() = runBlocking {
        val db = openInMemoryDesktopDatabase()
        val store = RoomComicLocalStore(db)
        try {
            val workId = WorkId("eleven", "w1")

            store.upsertFavorite(FavoriteRecord("eleven", "w1", "Title", "thumb", "href", "action", "10.01", 100L))
            assertThat(store.countFavorites()).isEqualTo(1)
            assertThat(store.hasFavorite(workId)).isTrue()

            store.upsertSeenAll(listOf(SeenRecord("eleven", "w1", "Title", "10.01", 10L, 20L, "eleven:w1|10.01")))
            assertThat(store.countSeen()).isEqualTo(1)

            store.upsertReaderSetting(ReaderSettingRecord("eleven", "w1", "PAGE", "RTL", "LEFT_TO_RIGHT", 30L))
            assertThat(store.getReaderSetting(workId)?.splitMode).isEqualTo("LEFT_TO_RIGHT")

            store.upsertReadEpisode(ReadEpisodeRecord("eleven", "w1", "ep1", 40L, 3))
            store.updateReadEpisodeLastPage(workId, "ep1", 7, 50L)
            assertThat(store.getReadEpisode(workId, "ep1")?.lastPage).isEqualTo(7)

            store.upsertHistory(
                ReadHistoryRecord(
                    sourceId = "eleven",
                    toonId = "w1",
                    toonTitle = "Title",
                    toonThumbUrl = "thumb",
                    toonHref = "href",
                    lastWrId = "ep1",
                    lastEpisodeTitle = "1화",
                    lastEpisodeHref = "e1",
                    lastReadOrder = 1,
                    totalEpisodes = 10,
                    lastReadAt = 60L,
                    hasNew = true,
                ),
            )
            assertThat(store.getHistory(workId)?.hasNew).isTrue()

            store.upsertDownloadedEpisode(
                DownloadedEpisodeRecord("eleven", "w1", "ep1", "Title", "thumb", "href", "1화", "e1", 5, 1024L, 70L, "/tmp/ep1"),
            )
            assertThat(store.getDownloadedEpisode(workId, "ep1")?.imageCount).isEqualTo(5)

            store.upsertDownloadQueueItems(
                listOf(
                    DownloadQueueRecord("eleven", "w1", "ep2", "Title", "thumb", "href", "2화", "e2", "QUEUED", null, 1L, 100L),
                    DownloadQueueRecord("eleven", "w1", "ep3", "Title", "thumb", "href", "3화", "e3", "FAILED", "timeout", 2L, 101L),
                ),
            )
            assertThat(store.getAllDownloadQueueItems().map { it.wrId }).containsExactly("ep2", "ep3").inOrder()
            store.updateDownloadQueueItemStatus(workId, "ep3", "QUEUED", null)
            assertThat(store.getAllDownloadQueueItems().last().status).isEqualTo("QUEUED")
            store.deleteDownloadQueueItem(workId, "ep2")
            assertThat(store.getAllDownloadQueueItems().map { it.wrId }).containsExactly("ep3")
            store.clearDownloadQueue()
            assertThat(store.getAllDownloadQueueItems()).isEmpty()

            store.recordTombstone("FAVORITE", "eleven:del", 80L)
            assertThat(store.getTombstonesSince(0L)).hasSize(1)

            val counted = EpisodeListingTotal(count = 25, lastPage = 2, pageSize = 20, delta = -15)
            assertThat(store.recordCatalogTotal(workId, counted, 90L)).isTrue()
            assertThat(store.getCatalogEntry(workId)?.total()).isEqualTo(counted)
        } finally {
            db.close()
        }
    }

    @Test
    fun inTransactionCommitsNestedAndRollsBackOnException() = runBlocking {
        val db = openInMemoryDesktopDatabase()
        val store = RoomComicLocalStore(db)
        try {
            store.inTransaction {
                store.upsertFavorite(FavoriteRecord("eleven", "ok1", "OK", "", "", "", null, 1L))
                store.inTransaction {
                    store.upsertFavorite(FavoriteRecord("eleven", "ok2", "OK2", "", "", "", null, 2L))
                }
            }
            assertThat(store.countFavorites()).isEqualTo(2)

            runCatching {
                store.inTransaction {
                    store.upsertFavorite(FavoriteRecord("eleven", "rolled_back", "RB", "", "", "", null, 3L))
                    error("boom")
                }
            }
            assertThat(store.countFavorites()).isEqualTo(2)
            assertThat(store.hasFavorite(WorkId("eleven", "rolled_back"))).isFalse()
        } finally {
            db.close()
        }
    }

    @Test
    fun chunkedByWorkIdsQueriesAndBatchTombstoneDeleteIsolateSources() {
        runBlocking {
            val db = openInMemoryDesktopDatabase()
            val store = RoomComicLocalStore(db)
            try {
                val w1 = WorkId("srcA", "shared")
                val w2 = WorkId("srcB", "shared")
                val w3 = WorkId("srcA", "other")

                store.upsertReadEpisodes(
                    listOf(
                        ReadEpisodeRecord("srcA", "shared", "ep1", 10L, 1),
                        ReadEpisodeRecord("srcB", "shared", "ep2", 20L, 2),
                        ReadEpisodeRecord("srcA", "other", "ep3", 30L, 3),
                    ),
                )
                val eps = store.getReadEpisodesByWorkIds(listOf(w1, w3))
                assertThat(eps.map { "${it.sourceId}:${it.toonId}|${it.wrId}" })
                    .containsExactly("srcA:shared|ep1", "srcA:other|ep3")

                store.upsertReaderSettings(
                    listOf(
                        ReaderSettingRecord("srcA", "shared", "SCROLL", "LTR", "FIT", 10L),
                        ReaderSettingRecord("srcB", "shared", "DUAL", "RTL", "SLICE", 20L),
                    ),
                )
                val settings = store.getReaderSettingsByWorkIds(listOf(w2))
                assertThat(settings).hasSize(1)
                assertThat(settings.single().sourceId).isEqualTo("srcB")
                assertThat(settings.single().viewMode).isEqualTo("DUAL")

                store.recordTombstone("FAVORITE", w1.storageKey(), 100L)
                store.recordTombstone("FAVORITE", w2.storageKey(), 100L)
                store.recordTombstone("HISTORY", w1.storageKey(), 100L)
                store.deleteTombstones("FAVORITE", listOf(w1.storageKey()))
                val remaining = store.getTombstonesSince(0L)
                assertThat(remaining.map { "${it.entityType}|${it.entityId}" })
                    .containsExactly("FAVORITE|srcB:shared", "HISTORY|srcA:shared")
            } finally {
                db.close()
            }
        }
    }

    @Test
    fun migration15To16AddsCompositeIndicesAndPreservesData() {
        runBlocking {
            val dir = createTempDirectory("room-mig-15-16").toFile()
            val dbFile = File(dir, "comics8.db")
            try {
                BundledSQLiteDriver().open(dbFile.absolutePath).use { conn ->
                    conn.execSQL("PRAGMA user_version = 15")
                    conn.execSQL("CREATE TABLE seen_toons (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, title TEXT NOT NULL, updatedAt TEXT, firstSeenAt INTEGER NOT NULL, lastSeenAt INTEGER NOT NULL, notifiedKey TEXT NOT NULL, PRIMARY KEY(sourceId, toonId))")
                    conn.execSQL("CREATE INDEX index_seen_toons_toonId ON seen_toons(toonId)")
                    conn.execSQL("CREATE TABLE favorites (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, title TEXT NOT NULL, thumbUrl TEXT NOT NULL, href TEXT NOT NULL, genre TEXT NOT NULL, updatedAt TEXT, savedAt INTEGER NOT NULL, PRIMARY KEY(sourceId, toonId))")
                    conn.execSQL("CREATE INDEX index_favorites_savedAt ON favorites(savedAt)")
                    conn.execSQL("CREATE INDEX index_favorites_toonId ON favorites(toonId)")
                    conn.execSQL("CREATE TABLE reader_settings (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, viewMode TEXT NOT NULL, readDirection TEXT NOT NULL, splitMode TEXT NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(sourceId, toonId))")
                    conn.execSQL("CREATE INDEX index_reader_settings_updatedAt ON reader_settings(updatedAt)")
                    conn.execSQL("CREATE TABLE read_episodes (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, wrId TEXT NOT NULL, readAt INTEGER NOT NULL, lastPage INTEGER NOT NULL, PRIMARY KEY(sourceId, toonId, wrId))")
                    conn.execSQL("CREATE INDEX index_read_episodes_toonId ON read_episodes(toonId)")
                    conn.execSQL("CREATE INDEX index_read_episodes_readAt ON read_episodes(readAt)")
                    conn.execSQL("CREATE TABLE read_history (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, toonTitle TEXT NOT NULL, toonThumbUrl TEXT NOT NULL, toonHref TEXT NOT NULL, lastWrId TEXT NOT NULL, lastEpisodeTitle TEXT NOT NULL, lastEpisodeHref TEXT NOT NULL, lastReadOrder INTEGER NOT NULL, totalEpisodes INTEGER NOT NULL, lastReadAt INTEGER NOT NULL, nextWrId TEXT, nextEpisodeTitle TEXT, nextEpisodeHref TEXT, hasNew INTEGER NOT NULL, PRIMARY KEY(sourceId, toonId))")
                    conn.execSQL("CREATE INDEX index_read_history_lastReadAt ON read_history(lastReadAt)")
                    conn.execSQL("CREATE INDEX index_read_history_toonId ON read_history(toonId)")
                    conn.execSQL("CREATE TABLE tombstones (entityType TEXT NOT NULL, entityId TEXT NOT NULL, deletedAt INTEGER NOT NULL, PRIMARY KEY(entityType, entityId))")
                    conn.execSQL("CREATE INDEX index_tombstones_deletedAt ON tombstones(deletedAt)")
                    conn.execSQL("CREATE TABLE downloaded_episodes (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, wrId TEXT NOT NULL, toonTitle TEXT NOT NULL, toonThumbUrl TEXT NOT NULL, toonHref TEXT NOT NULL, episodeTitle TEXT NOT NULL, episodeHref TEXT NOT NULL, imageCount INTEGER NOT NULL, totalBytes INTEGER NOT NULL, downloadedAt INTEGER NOT NULL, localDirPath TEXT NOT NULL, PRIMARY KEY(sourceId, toonId, wrId))")
                    conn.execSQL("CREATE INDEX index_downloaded_episodes_toonId ON downloaded_episodes(toonId)")
                    conn.execSQL("CREATE INDEX index_downloaded_episodes_downloadedAt ON downloaded_episodes(downloadedAt)")
                    conn.execSQL("CREATE TABLE toon_catalog (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, totalEpisodes INTEGER NOT NULL, updatedAt INTEGER NOT NULL, lastPage INTEGER NOT NULL, pageSize INTEGER NOT NULL, delta INTEGER NOT NULL, PRIMARY KEY(sourceId, toonId))")
                    conn.execSQL("CREATE INDEX index_toon_catalog_toonId ON toon_catalog(toonId)")
                    conn.execSQL("INSERT INTO read_history VALUES ('eleven', 't1', 'Title', '', '', 'e1', '1화', '', 1, 10, 500, NULL, NULL, NULL, 1)")
                }

                val migrated = openDesktopDatabase(dbFile)
                try {
                    val store = RoomComicLocalStore(migrated)
                    assertThat(store.getHistory(WorkId("eleven", "t1"))?.toonTitle).isEqualTo("Title")
                } finally {
                    migrated.close()
                }

                BundledSQLiteDriver().open(dbFile.absolutePath).use { conn ->
                    conn.prepare("PRAGMA user_version").use { stmt ->
                        assertThat(stmt.step()).isTrue()
                        assertThat(stmt.getLong(0)).isEqualTo(17L)
                    }
                    val indices = mutableSetOf<String>()
                    conn.prepare("SELECT name FROM sqlite_master WHERE type='index'").use { stmt ->
                        while (stmt.step()) indices.add(stmt.getText(0))
                    }
                    assertThat(indices).containsAtLeast(
                        "index_reader_settings_toonId",
                        "index_read_history_sourceId_lastReadAt",
                        "index_downloaded_episodes_sourceId_downloadedAt",
                        "index_download_queue_sortOrder",
                        "index_download_queue_status",
                    )
                }
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    @Test
    fun migration16To17CreatesDownloadQueueTableAndIndices() {
        runBlocking {
            val dir = createTempDirectory("room-mig-16-17").toFile()
            val dbFile = File(dir, "comics8.db")
            try {
                BundledSQLiteDriver().open(dbFile.absolutePath).use { conn ->
                    conn.execSQL("PRAGMA user_version = 16")
                    conn.execSQL("CREATE TABLE seen_toons (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, title TEXT NOT NULL, updatedAt TEXT, firstSeenAt INTEGER NOT NULL, lastSeenAt INTEGER NOT NULL, notifiedKey TEXT NOT NULL, PRIMARY KEY(sourceId, toonId))")
                    conn.execSQL("CREATE INDEX index_seen_toons_toonId ON seen_toons(toonId)")
                    conn.execSQL("CREATE TABLE favorites (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, title TEXT NOT NULL, thumbUrl TEXT NOT NULL, href TEXT NOT NULL, genre TEXT NOT NULL, updatedAt TEXT, savedAt INTEGER NOT NULL, PRIMARY KEY(sourceId, toonId))")
                    conn.execSQL("CREATE INDEX index_favorites_savedAt ON favorites(savedAt)")
                    conn.execSQL("CREATE INDEX index_favorites_toonId ON favorites(toonId)")
                    conn.execSQL("CREATE TABLE reader_settings (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, viewMode TEXT NOT NULL, readDirection TEXT NOT NULL, splitMode TEXT NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(sourceId, toonId))")
                    conn.execSQL("CREATE INDEX index_reader_settings_updatedAt ON reader_settings(updatedAt)")
                    conn.execSQL("CREATE INDEX index_reader_settings_toonId ON reader_settings(toonId)")
                    conn.execSQL("CREATE TABLE read_episodes (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, wrId TEXT NOT NULL, readAt INTEGER NOT NULL, lastPage INTEGER NOT NULL, PRIMARY KEY(sourceId, toonId, wrId))")
                    conn.execSQL("CREATE INDEX index_read_episodes_toonId ON read_episodes(toonId)")
                    conn.execSQL("CREATE INDEX index_read_episodes_readAt ON read_episodes(readAt)")
                    conn.execSQL("CREATE TABLE read_history (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, toonTitle TEXT NOT NULL, toonThumbUrl TEXT NOT NULL, toonHref TEXT NOT NULL, lastWrId TEXT NOT NULL, lastEpisodeTitle TEXT NOT NULL, lastEpisodeHref TEXT NOT NULL, lastReadOrder INTEGER NOT NULL, totalEpisodes INTEGER NOT NULL, lastReadAt INTEGER NOT NULL, nextWrId TEXT, nextEpisodeTitle TEXT, nextEpisodeHref TEXT, hasNew INTEGER NOT NULL, PRIMARY KEY(sourceId, toonId))")
                    conn.execSQL("CREATE INDEX index_read_history_lastReadAt ON read_history(lastReadAt)")
                    conn.execSQL("CREATE INDEX index_read_history_toonId ON read_history(toonId)")
                    conn.execSQL("CREATE INDEX index_read_history_sourceId_lastReadAt ON read_history(sourceId, lastReadAt)")
                    conn.execSQL("CREATE TABLE tombstones (entityType TEXT NOT NULL, entityId TEXT NOT NULL, deletedAt INTEGER NOT NULL, PRIMARY KEY(entityType, entityId))")
                    conn.execSQL("CREATE INDEX index_tombstones_deletedAt ON tombstones(deletedAt)")
                    conn.execSQL("CREATE TABLE downloaded_episodes (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, wrId TEXT NOT NULL, toonTitle TEXT NOT NULL, toonThumbUrl TEXT NOT NULL, toonHref TEXT NOT NULL, episodeTitle TEXT NOT NULL, episodeHref TEXT NOT NULL, imageCount INTEGER NOT NULL, totalBytes INTEGER NOT NULL, downloadedAt INTEGER NOT NULL, localDirPath TEXT NOT NULL, PRIMARY KEY(sourceId, toonId, wrId))")
                    conn.execSQL("CREATE INDEX index_downloaded_episodes_toonId ON downloaded_episodes(toonId)")
                    conn.execSQL("CREATE INDEX index_downloaded_episodes_downloadedAt ON downloaded_episodes(downloadedAt)")
                    conn.execSQL("CREATE INDEX index_downloaded_episodes_sourceId_downloadedAt ON downloaded_episodes(sourceId, downloadedAt)")
                    conn.execSQL("CREATE TABLE toon_catalog (sourceId TEXT NOT NULL, toonId TEXT NOT NULL, totalEpisodes INTEGER NOT NULL, updatedAt INTEGER NOT NULL, lastPage INTEGER NOT NULL, pageSize INTEGER NOT NULL, delta INTEGER NOT NULL, PRIMARY KEY(sourceId, toonId))")
                    conn.execSQL("CREATE INDEX index_toon_catalog_toonId ON toon_catalog(toonId)")
                }

                val migrated = openDesktopDatabase(dbFile)
                try {
                    val store = RoomComicLocalStore(migrated)
                    store.upsertDownloadQueueItems(
                        listOf(
                            DownloadQueueRecord("eleven", "w1", "ep1", "Title", "", "", "1화", "", "QUEUED", null, 1L, 50L),
                        ),
                    )
                    assertThat(store.getAllDownloadQueueItems()).hasSize(1)
                } finally {
                    migrated.close()
                }
            } finally {
                dir.deleteRecursively()
            }
        }
    }
}
