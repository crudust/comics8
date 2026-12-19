package com.comics8.core.sync

import com.comics8.core.backup.toBackupWire
import com.comics8.core.backup.toRecord
import com.comics8.core.source.SourceBindingManager
import com.comics8.core.source.WorkId
import com.comics8.core.storage.ComicLocalStore
import com.comics8.core.storage.FavoriteRecord
import com.comics8.core.storage.KeyValuePrefs
import com.comics8.core.storage.ReadEpisodeRecord
import com.comics8.core.storage.ReadHistoryRecord
import com.comics8.core.storage.ReaderSettingRecord
import com.comics8.core.storage.TombstoneRecord
import com.comics8.core.storage.ToonCatalogRecord
import org.json.JSONObject

class StoreSyncStorageAdapter(
    private val store: ComicLocalStore,
    private val prefs: KeyValuePrefs,
    private val bindingManager: SourceBindingManager = SourceBindingManager.global,
) : SyncStorageAdapter {

    override fun getPreference(key: String, defaultValue: String?): String? =
        prefs.getString(key, defaultValue)

    override fun setPreference(key: String, value: String?) {
        prefs.putString(key, value)
    }

    override suspend fun deleteOldTombstones(cutoff: Long) {
        store.deleteTombstonesOlderThan(cutoff)
    }

    override suspend fun getLocalChangesSince(since: Long): JSONObject {
        val payload = syncPayload(
            favorites = store.getFavoritesSince(since),
            history = store.getHistorySince(since),
            episodes = store.getReadEpisodesSince(since),
            settings = store.getReaderSettingsSince(since),
            tombstones = store.getTombstonesSince(since),
        )
        return SyncPayloadCodec.encode(payload)
    }

    override suspend fun getFullSnapshot(): JSONObject = SyncPayloadCodec.encode(
        syncPayload(
            favorites = store.getAllFavorites(),
            history = store.getAllHistory(),
            episodes = store.getAllReadEpisodes(),
            settings = store.getAllReaderSettings(),
        ),
        includeMetadata = true,
    )

    private fun syncPayload(
        favorites: List<FavoriteRecord>,
        history: List<ReadHistoryRecord>,
        episodes: List<ReadEpisodeRecord>,
        settings: List<ReaderSettingRecord>,
        tombstones: List<TombstoneRecord> = emptyList(),
    ): SyncPayload = SyncPayload(
        favorites = favorites.filter { SyncWire.isSyncableSource(it.sourceId) }.map { it.toBackupWire() },
        history = history.filter { SyncWire.isSyncableSource(it.sourceId) }.map { it.toBackupWire() },
        readEpisodes = episodes.filter { SyncWire.isSyncableSource(it.sourceId) }.map { it.toBackupWire() },
        readerSettings = settings.filter { SyncWire.isSyncableSource(it.sourceId) }.map { it.toBackupWire() },
        tombstones = tombstones
            .filter { SyncWire.isSyncableSource(WorkId.parse(it.entityId).sourceId) }
            .map { SyncTombstoneWire(it.entityType, it.entityId, it.deletedAt) },
    )

    override suspend fun applyRemoteChanges(
        serverChanges: JSONObject,
        serverTime: Long,
    ): SyncApplyCounts = applyPayload(serverChanges, serverTime, applyTombstones = true)

    override suspend fun applyFullSnapshot(
        snapshot: JSONObject,
        serverTime: Long,
    ): SyncApplyCounts = applyPayload(snapshot, serverTime, applyTombstones = false)

    private suspend fun applyPayload(
        root: JSONObject,
        serverTime: Long,
        applyTombstones: Boolean,
    ): SyncApplyCounts {
        val payload = SyncPayloadCodec.decode(root, serverTime)
        val favorites = collapseByKey(
            payload.favorites.mapNotNull { it.toRecord(allowLocal = false) },
            keyOf = { it.workId().storageKey() },
            wins = { incoming, existing -> incoming.savedAt >= existing.savedAt },
        )
        val history = collapseByKey(
            payload.history.mapNotNull { it.toRecord(allowLocal = false) },
            keyOf = { it.workId().storageKey() },
            wins = { incoming, existing -> isNewerHistory(incoming, existing) },
        )
        val episodes = collapseByKey(
            payload.readEpisodes.mapNotNull { it.toRecord(allowLocal = false) },
            keyOf = { "${it.workId().storageKey()}|${it.wrId}" },
            wins = { incoming, existing -> incoming.readAt >= existing.readAt },
        )
        val settings = collapseByKey(
            payload.readerSettings.mapNotNull { it.toRecord(allowLocal = false) },
            keyOf = { it.workId().storageKey() },
            wins = { incoming, existing -> incoming.updatedAt >= existing.updatedAt },
        )

        var savedFavoriteCount = 0
        var savedHistoryCount = 0
        var savedEpisodeCount = 0
        store.inTransaction {
            val tombstoneDeletedAt = mutableMapOf<Pair<String, String>, Long>()
            if (applyTombstones) {
                store.getTombstonesSince(-1L).forEach { localTomb ->
                    val type = localTomb.entityType.uppercase()
                    val key = WorkId.parse(localTomb.entityId).storageKey()
                    val mapKey = type to key
                    val prev = tombstoneDeletedAt[mapKey]
                    if (prev == null || localTomb.deletedAt > prev) {
                        tombstoneDeletedAt[mapKey] = localTomb.deletedAt
                    }
                }
                val incomingTombstones = collapseByKey(
                    payload.tombstones.mapNotNull { raw ->
                        val type = raw.entityType.uppercase()
                        if (type != "FAVORITE" && type != "HISTORY" && type != "EPISODE") return@mapNotNull null
                        val workId = WorkId.parse(raw.entityId)
                        if (!SyncWire.isSyncableSource(workId.sourceId) || workId.toonId.isBlank()) return@mapNotNull null
                        Triple(type, workId, raw.deletedAt)
                    },
                    keyOf = { it.first to it.second.storageKey() },
                    wins = { incoming, existing -> incoming.third >= existing.third },
                )

                val favTombWorkIds = incomingTombstones.filter { it.first == "FAVORITE" }.map { it.second }
                val histTombWorkIds = incomingTombstones.filter { it.first == "HISTORY" }.map { it.second }
                val epTombWorkIds = incomingTombstones.filter { it.first == "EPISODE" }.map { it.second }

                val localFavForTombs = if (favTombWorkIds.isEmpty()) {
                    emptyMap()
                } else {
                    store.getFavoritesByWorkIds(favTombWorkIds).associateBy { it.workId().storageKey() }
                }
                val localHistForTombs = if (histTombWorkIds.isEmpty()) {
                    emptyMap()
                } else {
                    store.getHistoryByWorkIds(histTombWorkIds).associateBy { it.workId().storageKey() }
                }
                val localEpMaxReadForTombs = if (epTombWorkIds.isEmpty()) {
                    emptyMap()
                } else {
                    store.getReadEpisodesByWorkIds(epTombWorkIds)
                        .groupBy { it.workId().storageKey() }
                        .mapValues { (_, rows) -> rows.maxOf { it.readAt } }
                }

                for ((type, workId, deletedAt) in incomingTombstones) {
                    val key = workId.storageKey()
                    val mapKey = type to key
                    val prev = tombstoneDeletedAt[mapKey]
                    if (prev == null || deletedAt > prev) {
                        tombstoneDeletedAt[mapKey] = deletedAt
                    }
                    when (type) {
                        "FAVORITE" -> {
                            val local = localFavForTombs[key]
                            if (local != null && deletedAt >= local.savedAt) {
                                store.deleteFavorite(workId)
                            }
                        }
                        "HISTORY" -> {
                            val local = localHistForTombs[key]
                            if (local != null && deletedAt >= local.lastReadAt) {
                                store.deleteHistory(workId)
                            }
                        }
                        "EPISODE" -> {
                            val maxReadAt = localEpMaxReadForTombs[key]
                            if (maxReadAt != null && deletedAt >= maxReadAt) {
                                store.deleteReadEpisodesByToon(workId)
                            }
                        }
                    }
                }
            }

            if (favorites.isNotEmpty()) {
                val existingFavMap = store.getFavoritesByWorkIds(favorites.map { it.workId() })
                    .associateBy { it.workId().storageKey() }
                val favoritesToSave = favorites.filter { incoming ->
                    val key = incoming.workId().storageKey()
                    val tombDeletedAt = tombstoneDeletedAt["FAVORITE" to key]
                    if (tombDeletedAt != null && tombDeletedAt > incoming.savedAt) return@filter false
                    val local = existingFavMap[key]
                    local == null || incoming.savedAt >= local.savedAt
                }
                if (favoritesToSave.isNotEmpty()) {
                    store.upsertFavorites(favoritesToSave)
                    if (applyTombstones) {
                        val obsolete = favoritesToSave.mapNotNull { fav ->
                            val key = fav.workId().storageKey()
                            if (tombstoneDeletedAt["FAVORITE" to key] != null) key else null
                        }
                        if (obsolete.isNotEmpty()) store.deleteTombstones("FAVORITE", obsolete)
                    }
                }
                savedFavoriteCount = favoritesToSave.size
            }

            if (history.isNotEmpty()) {
                val existingMap = store.getHistoryByWorkIds(history.map { it.workId() })
                    .associateBy { it.workId().storageKey() }
                val historyToSave = history.filter { incoming ->
                    val key = incoming.workId().storageKey()
                    val tombDeletedAt = tombstoneDeletedAt["HISTORY" to key]
                    if (tombDeletedAt != null && tombDeletedAt > incoming.lastReadAt) return@filter false
                    val local = existingMap[key]
                    local == null || isNewerHistory(incoming, local)
                }
                if (historyToSave.isNotEmpty()) {
                    store.upsertHistoryAll(historyToSave)
                    if (applyTombstones) {
                        val obsolete = historyToSave.mapNotNull { h ->
                            val key = h.workId().storageKey()
                            if (tombstoneDeletedAt["HISTORY" to key] != null) key else null
                        }
                        if (obsolete.isNotEmpty()) store.deleteTombstones("HISTORY", obsolete)
                    }
                }
                savedHistoryCount = historyToSave.size
            }

            if (episodes.isNotEmpty()) {
                val distinctWorks = episodes.map { it.workId() }.distinctBy { it.storageKey() }
                val existingEpMap = store.getReadEpisodesByWorkIds(distinctWorks)
                    .associateBy { "${it.workId().storageKey()}|${it.wrId}" }
                val episodesToSave = episodes.filter { incoming ->
                    val workKey = incoming.workId().storageKey()
                    val tombDeletedAt = tombstoneDeletedAt["EPISODE" to workKey]
                    if (tombDeletedAt != null && tombDeletedAt > incoming.readAt) return@filter false
                    val local = existingEpMap["$workKey|${incoming.wrId}"]
                    local == null || incoming.readAt >= local.readAt
                }
                if (episodesToSave.isNotEmpty()) {
                    store.upsertReadEpisodes(episodesToSave)
                    if (applyTombstones) {
                        val obsolete = episodesToSave.mapNotNull { ep ->
                            val key = ep.workId().storageKey()
                            if (tombstoneDeletedAt["EPISODE" to key] != null) key else null
                        }.distinct()
                        if (obsolete.isNotEmpty()) store.deleteTombstones("EPISODE", obsolete)
                    }
                }
                savedEpisodeCount = episodesToSave.size
            }

            if (settings.isNotEmpty()) {
                val existingSettingMap = store.getReaderSettingsByWorkIds(settings.map { it.workId() })
                    .associateBy { it.workId().storageKey() }
                val settingsToSave = settings.filter { incoming ->
                    val local = existingSettingMap[incoming.workId().storageKey()]
                    local == null || incoming.updatedAt >= local.updatedAt
                }
                if (settingsToSave.isNotEmpty()) {
                    store.upsertReaderSettings(settingsToSave)
                }
            }

            // Totals only ever come from counting a listing, so history rows (which merely echo a
            // count) are not a catalog source.
            val directCatalog = payload.catalog.mapNotNull { wire ->
                wire.total()?.let { counted ->
                    val localSourceId = bindingManager.getLocalSourceId(wire.sourceId)
                    ToonCatalogRecord.of(
                        WorkId(localSourceId, wire.toonId),
                        counted,
                        wire.updatedAt,
                    )
                }
            }
            if (directCatalog.isNotEmpty()) {
                store.upsertCatalogEntries(directCatalog)
            }
        }
        return SyncApplyCounts(favorites = savedFavoriteCount, history = savedHistoryCount, episodes = savedEpisodeCount)
    }

    private fun isNewerHistory(incoming: ReadHistoryRecord, existing: ReadHistoryRecord): Boolean =
        incoming.lastReadOrder > existing.lastReadOrder ||
            (incoming.lastReadOrder == existing.lastReadOrder && incoming.lastReadAt >= existing.lastReadAt)

    private inline fun <T, K> collapseByKey(
        items: List<T>,
        keyOf: (T) -> K,
        wins: (incoming: T, existing: T) -> Boolean,
    ): List<T> {
        if (items.size <= 1) return items
        val byKey = LinkedHashMap<K, T>(items.size)
        for (item in items) {
            val key = keyOf(item)
            val prev = byKey[key]
            if (prev == null || wins(item, prev)) {
                byKey[key] = item
            }
        }
        return byKey.values.toList()
    }
}
