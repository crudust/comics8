package com.comics8.core.data

import com.comics8.core.model.EpisodeItem
import com.comics8.core.model.EpisodeListingTotal
import com.comics8.core.model.EpisodePage
import com.comics8.core.model.ListingPage
import com.comics8.core.model.ToonItem
import com.comics8.core.network.ToonClient
import com.comics8.core.source.ComicSource
import com.comics8.core.source.RequestPolicy
import com.comics8.core.source.SearchQuery
import com.comics8.core.source.SourceBindingManager
import com.comics8.core.source.SourceCatalog
import com.comics8.core.source.SourceHttp
import com.comics8.core.source.SourceRegistry
import com.comics8.core.source.WorkId
import com.comics8.core.storage.ComicLocalStore
import com.comics8.core.storage.DownloadQueueRecord
import com.comics8.core.storage.DownloadedEpisodeRecord
import com.comics8.core.storage.FavoriteRecord
import com.comics8.core.storage.KeyValuePrefs
import com.comics8.core.storage.ReadEpisodeRecord
import com.comics8.core.storage.ReadHistoryRecord
import com.comics8.core.storage.ReaderSettingRecord
import com.comics8.core.storage.SeenRecord
import com.comics8.core.storage.TombstoneRecord
import com.comics8.core.storage.ToonCatalogRecord
import com.comics8.core.sync.BaseSyncManager
import com.comics8.core.sync.StoreSyncStorageAdapter
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test

class SharedToonRepositoryTest {
    @Test
    fun backupRoundTripAndRepositoryFavoriteToggleWork() = runBlocking {
        val store = InMemoryComicLocalStore()
        val registry = SourceRegistry(listOf(StubSource()))
        val repo = SharedToonRepository(
            client = ToonClient(sources = { registry }),
            store = store,
            sources = registry,
            isSourceEnabled = { true },
            installedIds = { setOf("stub") },
            now = { 1_700_000_000_000L },
        )

        val item = ToonItem(
            id = "w1",
            title = "Test Work",
            thumbUrl = "https://example.com/t.jpg",
            href = "https://example.com/w1",
            sourceId = "stub",
        )
        assertThat(repo.toggleFavorite(item)).isTrue()
        assertThat(repo.isFavorite(item.workId())).isTrue()

        repo.saveHistoryRecord(
            ReadHistoryRecord(
                sourceId = "stub",
                toonId = "w1",
                toonTitle = "Test Work",
                toonThumbUrl = "https://example.com/t.jpg",
                toonHref = "https://example.com/w1",
                lastWrId = "ep1",
                lastEpisodeTitle = "1화",
                lastEpisodeHref = "https://example.com/ep1",
                lastReadOrder = 1,
                totalEpisodes = 10,
                lastReadAt = 1_700_000_000_000L,
            ),
        )
        repo.markEpisodeRead(item.workId(), "ep1", lastPage = 4)

        val stats = repo.getBackupStats()
        assertThat(stats.favoriteCount).isEqualTo(1)
        assertThat(stats.historyCount).isEqualTo(1)
        assertThat(stats.episodeCount).isEqualTo(1)

        val backupJson = repo.exportBackupJson()
        val restoredStore = InMemoryComicLocalStore()
        val restored = SharedBackupManager.restoreBackupJson(restoredStore, backupJson)
        assertThat(restored.success).isTrue()
        assertThat(restored.favoriteCount).isEqualTo(1)
        assertThat(restored.historyCount).isEqualTo(1)
        assertThat(restored.episodeCount).isEqualTo(1)

        // Toggle off removes favorite and writes tombstone
        assertThat(repo.toggleFavorite(item)).isFalse()
        assertThat(store.getTombstonesSince(0L)).hasSize(1)
        repo.close()
    }

    @Test
    fun syncAdapterRespectsStaleHistoryOrder() = runBlocking {
        val store = InMemoryComicLocalStore()
        val prefs = InMemoryKeyValuePrefs()
        val adapter = StoreSyncStorageAdapter(store, prefs)
        val workId = WorkId("stub", "w1")
        store.upsertHistory(
            ReadHistoryRecord(
                sourceId = workId.sourceId,
                toonId = workId.toonId,
                toonTitle = "Work",
                toonThumbUrl = "",
                toonHref = "",
                lastWrId = "10",
                lastEpisodeTitle = "10화",
                lastEpisodeHref = "",
                lastReadOrder = 10,
                totalEpisodes = 10,
                lastReadAt = 1000L,
            ),
        )
        val incoming = org.json.JSONObject().apply {
            put(
                "history",
                org.json.JSONArray().put(
                    org.json.JSONObject().apply {
                        put("sourceId", "stub")
                        put("toonId", "w1")
                        put("toonTitle", "Work")
                        put("lastWrId", "9")
                        put("lastEpisodeTitle", "9화")
                        put("lastReadOrder", 9)
                        put("totalEpisodes", 10)
                        put("lastReadAt", 9999L)
                    },
                ),
            )
        }
        val counts = adapter.applyRemoteChanges(incoming, 9999L)
        assertThat(counts.history).isEqualTo(0)
        assertThat(store.getHistory(workId)?.lastReadOrder).isEqualTo(10)
    }

    @Test
    fun syncAdapterAppliesReadEpisodesLwwByReadAt() = runBlocking {
        val store = InMemoryComicLocalStore()
        val prefs = InMemoryKeyValuePrefs()
        val adapter = StoreSyncStorageAdapter(store, prefs)
        val workId = WorkId("stub", "w1")

        store.upsertReadEpisodes(
            listOf(
                ReadEpisodeRecord("stub", "w1", "ep1", readAt = 2000L, lastPage = 7),
                ReadEpisodeRecord("stub", "w1", "ep2", readAt = 1000L, lastPage = 1),
            ),
        )

        val incoming = org.json.JSONObject().apply {
            put(
                "readEpisodes",
                org.json.JSONArray()
                    .put(
                        org.json.JSONObject().apply {
                            put("sourceId", "stub")
                            put("toonId", "w1")
                            put("wrId", "ep1")
                            put("readAt", 1500L) // stale compared to local 2000L
                            put("lastPage", 2)
                        },
                    )
                    .put(
                        org.json.JSONObject().apply {
                            put("sourceId", "stub")
                            put("toonId", "w1")
                            put("wrId", "ep2")
                            put("readAt", 3000L) // newer than local 1000L
                            put("lastPage", 5)
                        },
                    )
                    .put(
                        org.json.JSONObject().apply {
                            put("sourceId", "stub")
                            put("toonId", "w1")
                            put("wrId", "ep3")
                            put("readAt", 1000L) // new episode
                            put("lastPage", 3)
                        },
                    ),
            )
        }

        val counts = adapter.applyRemoteChanges(incoming, 9999L)
        assertThat(counts.episodes).isEqualTo(2)
        assertThat(store.getReadEpisode(workId, "ep1")?.lastPage).isEqualTo(7)
        assertThat(store.getReadEpisode(workId, "ep1")?.readAt).isEqualTo(2000L)
        assertThat(store.getReadEpisode(workId, "ep2")?.lastPage).isEqualTo(5)
        assertThat(store.getReadEpisode(workId, "ep3")?.lastPage).isEqualTo(3)
    }

    @Test
    fun syncAdapterHandlesMissingTitlesGracefullyAndSkipsBlankEpisodeIds() = runBlocking {
        val store = InMemoryComicLocalStore()
        val prefs = InMemoryKeyValuePrefs()
        val adapter = StoreSyncStorageAdapter(store, prefs)
        val incoming = org.json.JSONObject().apply {
            put(
                "favorites",
                org.json.JSONArray().put(
                    org.json.JSONObject().apply {
                        put("sourceId", "stub")
                        put("id", "fav1")
                    },
                ),
            )
            put(
                "history",
                org.json.JSONArray()
                    .put(
                        org.json.JSONObject().apply {
                            put("sourceId", "stub")
                            put("toonId", "w_bad")
                            put("lastWrId", "")
                        },
                    )
                    .put(
                        org.json.JSONObject().apply {
                            put("sourceId", "stub")
                            put("toonId", "w_ok")
                            put("lastWrId", "ep1")
                        },
                    ),
            )
            put(
                "readEpisodes",
                org.json.JSONArray()
                    .put(
                        org.json.JSONObject().apply {
                            put("sourceId", "stub")
                            put("toonId", "w_ok")
                            put("wrId", "")
                        },
                    )
                    .put(
                        org.json.JSONObject().apply {
                            put("sourceId", "stub")
                            put("toonId", "w_ok")
                            put("wrId", "ep1")
                            put("readAt", 1000L)
                        },
                    ),
            )
        }

        val counts = adapter.applyRemoteChanges(incoming, 2000L)
        assertThat(counts.favorites).isEqualTo(1)
        assertThat(counts.history).isEqualTo(1)
        assertThat(counts.episodes).isEqualTo(1)
        assertThat(store.getFavorite(WorkId("stub", "fav1"))?.title).isEmpty()
        assertThat(store.getHistory(WorkId("stub", "w_bad"))).isNull()
        assertThat(store.getHistory(WorkId("stub", "w_ok"))?.toonTitle).isEmpty()
    }

    @Test
    fun backupRestorePreservesLocalSourceClearsTombstonesAndSkipsMalformedRows() = runBlocking {
        val store = InMemoryComicLocalStore()
        val localWork = WorkId.local("zip:/comics/book.cbz")
        store.upsertFavorite(
            FavoriteRecord(
                sourceId = localWork.sourceId,
                id = localWork.toonId,
                title = "Local Book",
                thumbUrl = "",
                href = "local://book",
                genre = "",
                updatedAt = "26.01.01",
                savedAt = 100L,
            ),
        )
        store.upsertHistory(
            ReadHistoryRecord(
                sourceId = localWork.sourceId,
                toonId = localWork.toonId,
                toonTitle = "Local Book",
                toonThumbUrl = "",
                toonHref = "local://book",
                lastWrId = "ch1",
                lastEpisodeTitle = "Ch 1",
                lastEpisodeHref = "local://ch1",
                lastReadOrder = 1,
                totalEpisodes = 3,
                lastReadAt = 200L,
            ),
        )
        store.upsertReadEpisode(ReadEpisodeRecord(localWork.sourceId, localWork.toonId, "ch1", 200L, 4))
        store.upsertReaderSetting(ReaderSettingRecord(localWork.sourceId, localWork.toonId, "DUAL", "RTL", "FIT", 300L))

        val exportedJson = SharedBackupManager.createBackupJson(store, nowMillis = { 500L })
        val root = org.json.JSONObject(exportedJson)
        // Inject a malformed history item (missing lastWrId) that must be skipped without aborting restore.
        root.getJSONArray("history").put(
            org.json.JSONObject().put("sourceId", "stub").put("toonId", "bad").put("lastWrId", ""),
        )

        val target = InMemoryComicLocalStore()
        target.recordTombstone("FAVORITE", localWork.storageKey(), 50L)
        target.recordTombstone("HISTORY", localWork.storageKey(), 50L)

        val res = SharedBackupManager.restoreBackupJson(target, root.toString())
        assertThat(res.success).isTrue()
        assertThat(res.favoriteCount).isEqualTo(1)
        assertThat(res.historyCount).isEqualTo(1)
        assertThat(res.episodeCount).isEqualTo(1)
        assertThat(res.settingCount).isEqualTo(1)
        assertThat(target.hasFavorite(localWork)).isTrue()
        assertThat(target.getHistory(localWork)?.lastWrId).isEqualTo("ch1")
        assertThat(target.getReadEpisode(localWork, "ch1")?.lastPage).isEqualTo(4)
        assertThat(target.getReaderSetting(localWork)?.viewMode).isEqualTo("DUAL")
        assertThat(target.getTombstonesSince(0L)).isEmpty()
    }

    @Test
    fun syncAdapterEnforcesLwwForFavoritesSettingsAndTombstones() = runBlocking {
        val store = InMemoryComicLocalStore()
        val adapter = StoreSyncStorageAdapter(store, InMemoryKeyValuePrefs())
        val wKeep = WorkId("stub", "keep")
        val wDelete = WorkId("stub", "delete")

        store.upsertFavorite(FavoriteRecord("stub", "keep", "NewLocal", "", "", "", null, savedAt = 2000L))
        store.upsertFavorite(FavoriteRecord("stub", "delete", "OldLocal", "", "", "", null, savedAt = 1000L))
        store.upsertReaderSetting(ReaderSettingRecord("stub", "keep", "DUAL", "RTL", "FIT", updatedAt = 2000L))
        store.upsertReaderSetting(ReaderSettingRecord("stub", "delete", "PAGE", "LTR", "FIT", updatedAt = 1000L))

        val incoming = org.json.JSONObject().apply {
            put(
                "tombstones",
                org.json.JSONArray()
                    .put(
                        org.json.JSONObject()
                            .put("entityType", "FAVORITE")
                            .put("entityId", wKeep.storageKey())
                            .put("deletedAt", 1500L), // older than local savedAt 2000L -> must NOT delete
                    )
                    .put(
                        org.json.JSONObject()
                            .put("entityType", "FAVORITE")
                            .put("entityId", wDelete.storageKey())
                            .put("deletedAt", 1500L), // newer than local savedAt 1000L -> MUST delete
                    ),
            )
            put(
                "favorites",
                org.json.JSONArray()
                    .put(
                        org.json.JSONObject()
                            .put("sourceId", "stub")
                            .put("id", "keep")
                            .put("title", "StaleRemote")
                            .put("savedAt", 1800L), // older than local 2000L -> ignored
                    ),
            )
            put(
                "readerSettings",
                org.json.JSONArray()
                    .put(
                        org.json.JSONObject()
                            .put("sourceId", "stub")
                            .put("toonId", "keep")
                            .put("viewMode", "SCROLL")
                            .put("readDirection", "LTR")
                            .put("splitMode", "FIT")
                            .put("updatedAt", 1800L), // stale -> ignored
                    )
                    .put(
                        org.json.JSONObject()
                            .put("sourceId", "stub")
                            .put("toonId", "delete")
                            .put("viewMode", "SPLIT")
                            .put("readDirection", "RTL")
                            .put("splitMode", "SLICE")
                            .put("updatedAt", 3000L), // newer -> applied
                    ),
            )
        }

        val counts = adapter.applyRemoteChanges(incoming, 4000L)
        assertThat(counts.favorites).isEqualTo(0)
        assertThat(store.getFavorite(wKeep)?.title).isEqualTo("NewLocal")
        assertThat(store.getFavorite(wDelete)).isNull()
        assertThat(store.getReaderSetting(wKeep)?.viewMode).isEqualTo("DUAL")
        assertThat(store.getReaderSetting(wDelete)?.viewMode).isEqualTo("SPLIT")
    }

    @Test
    fun fetchRemoteCatalogTotalsPreservesDistinctSourcesAndBatchesCallback() {
        runBlocking {
            val store = InMemoryComicLocalStore()
            val bindingManager = SourceBindingManager().apply {
                bind("custom_a", "canon_a")
                bind("custom_b", "canon_b")
            }
            val okClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val respJson = org.json.JSONObject().put(
                        "catalog",
                        org.json.JSONArray()
                            .put(
                                org.json.JSONObject()
                                    .put("sourceId", "canon_a")
                                    .put("toonId", "t1")
                                    .put("totalEpisodes", 12)
                                    .put("updatedAt", 1000L)
                                    .put("lastPage", 1)
                                    .put("pageSize", 20)
                                    .put("delta", 0),
                            )
                            .put(
                                org.json.JSONObject()
                                    .put("sourceId", "canon_b")
                                    .put("toonId", "t2")
                                    .put("totalEpisodes", 34)
                                    .put("updatedAt", 1000L)
                                    .put("lastPage", 2)
                                    .put("pageSize", 20)
                                    .put("delta", 0),
                            ),
                    )
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(respJson.toString().toResponseBody("application/json".toMediaType()))
                        .build()
                }
                .build()
            val prefs = InMemoryKeyValuePrefs().apply {
                putString("sync_server_url", "https://sync.example.com")
            }
            val syncManager = BaseSyncManager(
                storage = StoreSyncStorageAdapter(store, prefs, bindingManager),
                client = okClient,
            )
            val registry = SourceRegistry(listOf(StubSource("custom_a"), StubSource("custom_b")))
            val repo = SharedToonRepository(
                client = ToonClient(sources = { registry }),
                store = store,
                syncManager = syncManager,
                sources = registry,
                isSourceEnabled = { true },
                installedIds = { setOf("custom_a", "custom_b") },
                bindingManager = bindingManager,
            )
            val items = listOf(
                ToonItem("t1", "A", "thumbA", "hrefA", sourceId = "custom_a"),
                ToonItem("t2", "B", "thumbB", "hrefB", sourceId = "custom_b"),
            )
            // Seed histories at total so local scrape is not needed after remote batch fills catalog.
            store.upsertHistory(ReadHistoryRecord("custom_a", "t1", "A", "thumbA", "hrefA", "12", "12화", "", 12, 12, 10L))
            store.upsertHistory(ReadHistoryRecord("custom_b", "t2", "B", "thumbB", "hrefB", "34", "34화", "", 34, 34, 10L))

            val batches = java.util.Collections.synchronizedList(mutableListOf<List<EpisodeCountUpdate>>())
            try {
                repo.syncEpisodeCounts(items, onBatchUpdated = { batches.add(it) })?.join()
                assertThat(store.getCatalogEntry(WorkId("custom_a", "t1"))?.totalEpisodes).isEqualTo(12)
                assertThat(store.getCatalogEntry(WorkId("custom_b", "t2"))?.totalEpisodes).isEqualTo(34)
                assertThat(store.getCatalogEntry(WorkId("custom_a", "t2"))).isNull()
                assertThat(batches).hasSize(1)
                assertThat(batches.single().map { it.workId })
                    .containsExactly(WorkId("custom_a", "t1"), WorkId("custom_b", "t2"))
            } finally {
                repo.close()
                syncManager.close()
            }
        }
    }

    private class StubSource(override val id: String = "stub") : ComicSource {
        override val displayName = "Stub"
        override val origin = "https://example.com"
        override val catalogs = listOf(SourceCatalog("LATEST", "Latest", paginated = true))
        override val defaultPolicy = RequestPolicy("test")
        override suspend fun loadListing(catalogId: String, page: Int, http: SourceHttp) =
            ListingPage(emptyList(), 1, 1)
        override suspend fun search(query: SearchQuery, http: SourceHttp) = emptyList<ToonItem>()
        override suspend fun loadEpisodes(item: ToonItem, page: Int, http: SourceHttp) =
            EpisodePage(emptyList(), 1, 1)
        override suspend fun resolveImages(episode: EpisodeItem, item: ToonItem, http: SourceHttp) =
            emptyList<String>()
    }
}

internal class InMemoryKeyValuePrefs : KeyValuePrefs {
    private val map = linkedMapOf<String, String>()
    override fun contains(key: String) = key in map
    override fun getString(key: String, defaultValue: String?) = map[key] ?: defaultValue
    override fun putString(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }
}

internal class InMemoryComicLocalStore : ComicLocalStore {
    val favorites = linkedMapOf<String, FavoriteRecord>()
    val seen = linkedMapOf<String, SeenRecord>()
    val settings = linkedMapOf<String, ReaderSettingRecord>()
    val episodes = linkedMapOf<String, ReadEpisodeRecord>()
    val history = linkedMapOf<String, ReadHistoryRecord>()
    val downloads = linkedMapOf<String, DownloadedEpisodeRecord>()
    val downloadQueue = linkedMapOf<String, DownloadQueueRecord>()
    val catalog = linkedMapOf<String, ToonCatalogRecord>()
    val tombstones = linkedMapOf<String, TombstoneRecord>()

    override suspend fun <T> inTransaction(block: suspend () -> T): T = block()

    override suspend fun countFavorites() = favorites.size
    override suspend fun getAllFavorites() = favorites.values.toList()
    override suspend fun getFavoritesByWorkIds(workIds: List<WorkId>): List<FavoriteRecord> {
        val keys = workIds.map { it.storageKey() }.toSet()
        return favorites.filterKeys { it in keys }.values.toList()
    }
    override suspend fun getFavoritesSince(since: Long) = favorites.values.filter { it.savedAt > since }
    override suspend fun getFavorite(workId: WorkId) = favorites[workId.storageKey()]
    override suspend fun hasFavorite(workId: WorkId) = workId.storageKey() in favorites
    override suspend fun upsertFavorite(item: FavoriteRecord) { favorites[item.workId().storageKey()] = item }
    override suspend fun upsertFavorites(items: List<FavoriteRecord>) { items.forEach { upsertFavorite(it) } }
    override suspend fun updateFavoriteUpdatedAt(workId: WorkId, updatedAt: String) {
        favorites[workId.storageKey()]?.let { favorites[workId.storageKey()] = it.copy(updatedAt = updatedAt) }
    }
    override suspend fun updateFavoriteThumbUrlIfBlank(workId: WorkId, thumbUrl: String) {
        favorites[workId.storageKey()]?.let {
            if (it.thumbUrl.isBlank()) favorites[workId.storageKey()] = it.copy(thumbUrl = thumbUrl)
        }
    }
    override suspend fun deleteFavorite(workId: WorkId) { favorites.remove(workId.storageKey()) }

    override suspend fun countSeen() = seen.size
    override suspend fun getSeenByWorkIds(workIds: List<WorkId>): Map<String, SeenRecord> {
        val keys = workIds.map { it.storageKey() }.toSet()
        return seen.filterKeys { it in keys }
    }
    override suspend fun upsertSeenAll(items: List<SeenRecord>) {
        items.forEach { seen[it.workId().storageKey()] = it }
    }

    override suspend fun countReaderSettings() = settings.size
    override suspend fun getReaderSetting(workId: WorkId) = settings[workId.storageKey()]
    override suspend fun getReaderSettingsByWorkIds(workIds: List<WorkId>): List<ReaderSettingRecord> {
        val keys = workIds.map { it.storageKey() }.toSet()
        return settings.filterKeys { it in keys }.values.toList()
    }
    override suspend fun getAllReaderSettings() = settings.values.toList()
    override suspend fun getReaderSettingsSince(since: Long) = settings.values.filter { it.updatedAt > since }
    override suspend fun upsertReaderSetting(setting: ReaderSettingRecord) {
        settings[setting.workId().storageKey()] = setting
    }
    override suspend fun upsertReaderSettings(settings: List<ReaderSettingRecord>) {
        settings.forEach { upsertReaderSetting(it) }
    }

    private fun epKey(workId: WorkId, wrId: String) = "${workId.storageKey()}|$wrId"
    override suspend fun countReadEpisodes() = episodes.size
    override suspend fun getReadEpisodes(workId: WorkId) =
        episodes.values.filter { it.workId() == workId }
    override suspend fun getReadEpisodesByWorkIds(workIds: List<WorkId>): List<ReadEpisodeRecord> {
        val keys = workIds.map { it.storageKey() }.toSet()
        return episodes.values.filter { it.workId().storageKey() in keys }
    }
    override suspend fun getAllReadEpisodes() = episodes.values.toList()
    override suspend fun getReadEpisodesSince(since: Long) = episodes.values.filter { it.readAt > since }
    override suspend fun getReadEpisode(workId: WorkId, wrId: String) = episodes[epKey(workId, wrId)]
    override suspend fun countReadEpisodesByToon(workId: WorkId) = getReadEpisodes(workId).size
    override suspend fun countReadEpisodesByWorkIds(workIds: List<WorkId>): Map<String, Int> =
        workIds.associate { it.storageKey() to getReadEpisodes(it).size }
    override suspend fun upsertReadEpisode(item: ReadEpisodeRecord) {
        episodes[epKey(item.workId(), item.wrId)] = item
    }
    override suspend fun upsertReadEpisodes(items: List<ReadEpisodeRecord>) {
        items.forEach { upsertReadEpisode(it) }
    }
    override suspend fun updateReadEpisodeLastPage(workId: WorkId, wrId: String, page: Int, readAt: Long) {
        val k = epKey(workId, wrId)
        episodes[k]?.let { episodes[k] = it.copy(lastPage = page, readAt = readAt) }
    }
    override suspend fun deleteReadEpisodesByToon(workId: WorkId) {
        episodes.entries.removeIf { it.value.workId() == workId }
    }

    override suspend fun countHistory() = history.size
    override suspend fun getAllHistory() = history.values.toList()
    override suspend fun getHistoryBySource(sourceId: String) =
        history.values.filter { it.sourceId == sourceId }
    override suspend fun getHistoryByWorkIds(workIds: List<WorkId>): List<ReadHistoryRecord> {
        val keys = workIds.map { it.storageKey() }.toSet()
        return history.filterKeys { it in keys }.values.toList()
    }
    override suspend fun getHistorySince(since: Long) = history.values.filter { it.lastReadAt > since }
    override suspend fun getHistory(workId: WorkId) = history[workId.storageKey()]
    override suspend fun upsertHistory(item: ReadHistoryRecord) {
        history[item.workId().storageKey()] = item
    }
    override suspend fun upsertHistoryAll(items: List<ReadHistoryRecord>) {
        items.forEach { upsertHistory(it) }
    }
    override suspend fun deleteHistory(workId: WorkId) { history.remove(workId.storageKey()) }
    override suspend fun clearHistoryBySource(sourceId: String) {
        history.entries.removeIf { it.value.sourceId == sourceId }
    }

    override suspend fun getDownloadedEpisodesBySource(sourceId: String) =
        downloads.values.filter { it.sourceId == sourceId }
    override suspend fun getDownloadedEpisodesByToon(workId: WorkId) =
        downloads.values.filter { it.workId() == workId }
    override suspend fun getDownloadedEpisode(workId: WorkId, wrId: String) =
        downloads[epKey(workId, wrId)]
    override suspend fun upsertDownloadedEpisode(item: DownloadedEpisodeRecord) {
        downloads[epKey(item.workId(), item.wrId)] = item
    }
    override suspend fun deleteDownloadedEpisode(workId: WorkId, wrId: String) {
        downloads.remove(epKey(workId, wrId))
    }
    override suspend fun deleteDownloadedEpisodesByToon(workId: WorkId) {
        downloads.entries.removeIf { it.value.workId() == workId }
    }

    override suspend fun getAllDownloadQueueItems() =
        downloadQueue.values.sortedWith(compareBy<DownloadQueueRecord> { it.sortOrder }.thenBy { it.createdAt })
    override suspend fun upsertDownloadQueueItems(items: List<DownloadQueueRecord>) {
        items.forEach { downloadQueue[epKey(it.workId(), it.wrId)] = it }
    }
    override suspend fun updateDownloadQueueItemStatus(workId: WorkId, wrId: String, status: String, errorMessage: String?) {
        val k = epKey(workId, wrId)
        downloadQueue[k]?.let { downloadQueue[k] = it.copy(status = status, errorMessage = errorMessage) }
    }
    override suspend fun deleteDownloadQueueItem(workId: WorkId, wrId: String) {
        downloadQueue.remove(epKey(workId, wrId))
    }
    override suspend fun deleteDownloadQueueItemsByToon(workId: WorkId) {
        downloadQueue.entries.removeIf { it.value.workId() == workId }
    }
    override suspend fun deleteDownloadQueueItemsByStatus(status: String) {
        downloadQueue.entries.removeIf { it.value.status == status }
    }
    override suspend fun clearDownloadQueue() {
        downloadQueue.clear()
    }

    override suspend fun getCatalogEntry(workId: WorkId) = catalog[workId.storageKey()]
    override suspend fun getCatalogTotalsByWorkIds(workIds: List<WorkId>): Map<String, EpisodeListingTotal> {
        val keys = workIds.map { it.storageKey() }.toSet()
        return catalog.filterKeys { it in keys }
            .mapNotNull { (k, v) -> v.total()?.let { k to it } }
            .toMap()
    }
    override suspend fun recordCatalogTotal(workId: WorkId, total: EpisodeListingTotal?, updatedAt: Long): Boolean {
        if (total == null || !total.isValid) return false
        val k = workId.storageKey()
        if (catalog[k]?.total() == total) return false
        catalog[k] = ToonCatalogRecord.of(workId, total, updatedAt)
        return true
    }
    override suspend fun upsertCatalogEntries(entries: List<ToonCatalogRecord>) {
        entries.forEach { e ->
            e.total()?.let { recordCatalogTotal(e.workId(), it, e.updatedAt) }
        }
    }

    override suspend fun getTombstonesSince(since: Long) = tombstones.values.filter { it.deletedAt > since }
    override suspend fun recordTombstone(entityType: String, entityId: String, deletedAt: Long) {
        tombstones["$entityType|$entityId"] = TombstoneRecord(entityType, entityId, deletedAt)
    }
    override suspend fun deleteTombstone(entityType: String, entityId: String) {
        tombstones.remove("$entityType|$entityId")
    }
    override suspend fun deleteTombstones(entityType: String, entityIds: List<String>) {
        entityIds.forEach { tombstones.remove("$entityType|$it") }
    }
    override suspend fun deleteTombstonesOlderThan(cutoff: Long) {
        tombstones.entries.removeIf { it.value.deletedAt < cutoff }
    }
}
