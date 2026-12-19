package com.comics8.core.data

import com.comics8.core.model.BackupResult
import com.comics8.core.model.BackupStats
import com.comics8.core.model.BrowseTab
import com.comics8.core.model.EpisodeCatalog
import com.comics8.core.model.EpisodeItem
import com.comics8.core.model.EpisodeListingTotal
import com.comics8.core.model.EpisodePage
import com.comics8.core.model.FavoriteListing
import com.comics8.core.model.ListingPage
import com.comics8.core.model.OfflineEpisodeRef
import com.comics8.core.model.ReadDirection
import com.comics8.core.model.RepositoryTransforms
import com.comics8.core.model.SplitMode
import com.comics8.core.model.ToonItem
import com.comics8.core.model.UpdateDates
import com.comics8.core.model.ViewMode
import com.comics8.core.network.ToonClient
import com.comics8.core.source.ComicSource
import com.comics8.core.source.LatestUpdateSelection
import com.comics8.core.source.NotificationMode
import com.comics8.core.source.SearchQuery
import com.comics8.core.source.SearchSuggestion
import com.comics8.core.source.SourceAccess
import com.comics8.core.source.SourceBindingManager
import com.comics8.core.source.SourceRegistry
import com.comics8.core.source.SourceSettings
import com.comics8.core.source.WorkId
import com.comics8.core.storage.ComicLocalStore
import com.comics8.core.storage.FavoriteRecord
import com.comics8.core.storage.ReadEpisodeRecord
import com.comics8.core.storage.ReadHistoryRecord
import com.comics8.core.storage.ReaderSettingRecord
import com.comics8.core.storage.SeenRecord
import com.comics8.core.storage.TombstoneRecord
import com.comics8.core.storage.ToonCatalogRecord
import com.comics8.core.sync.BaseSyncManager
import com.comics8.core.sync.SourceSampleWorkWire
import com.comics8.core.sync.SourceResolveWire
import com.comics8.core.sync.SyncCatalogWire
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class EpisodeCountUpdate(
    val workId: WorkId,
    val total: EpisodeListingTotal,
    val progressText: String,
)

open class SharedToonRepository(
    val client: ToonClient,
    protected val store: ComicLocalStore,
    val sourceSettings: SourceSettings? = null,
    open val syncManager: BaseSyncManager? = null,
    open val downloadManager: SharedDownloadManager? = null,
    private val now: () -> Long = { System.currentTimeMillis() },
    protected val sources: SourceRegistry,
    private val isSourceEnabled: (String) -> Boolean = { false },
    private val installedIds: () -> Set<String> = { sources.knownIds() },
    val bindingManager: SourceBindingManager = SourceBindingManager.global,
) : AutoCloseable {
    private val activeResolvingSources = ConcurrentHashMap.newKeySet<String>()
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeSyncKeys = ConcurrentHashMap.newKeySet<String>()

    fun sourceRegistry(): SourceRegistry = sources

    fun source(id: String) = sources.get(id)

    fun sourceOrNull(id: String): ComicSource? = sources.getOrNull(id)

    fun allSources() = sources.all()

    fun installedSources(): List<ComicSource> =
        RepositoryTransforms.installedSources(sources.all(), installedIds())

    fun activeSource(stored: String?): ComicSource? =
        sources.resolveActive(stored, installedIds())

    fun applyPreferences(languageFor: (String) -> String?) {
        sources.applyPreferences(languageFor)
    }

    suspend fun saveCatalogTotal(
        workId: WorkId,
        total: EpisodeListingTotal?,
        updatedAt: Long = now(),
    ) = withContext(Dispatchers.IO) {
        if (total == null || !total.isValid) return@withContext
        val changed = store.recordCatalogTotal(workId, total, updatedAt)
        val sync = syncManager
        if (changed && sync != null && sources.syncParticipates(workId.sourceId)) {
            try {
                val cSid = bindingManager.getCanonicalSourceId(workId.sourceId)
                sync.reportCatalog(
                    listOf(
                        SyncCatalogWire(
                            sourceId = cSid,
                            toonId = workId.toonId,
                            totalEpisodes = total.count,
                            updatedAt = updatedAt,
                            lastPage = total.lastPage,
                            pageSize = total.pageSize,
                            delta = total.delta,
                        ),
                    ),
                )
            } catch (_: Exception) {
            }
        }
    }

    suspend fun getCatalogTotal(workId: WorkId): EpisodeListingTotal? = withContext(Dispatchers.IO) {
        store.getCatalogEntry(workId)?.total()
    }

    suspend fun getCatalogTotals(workIds: List<WorkId>): Map<String, EpisodeListingTotal> =
        withContext(Dispatchers.IO) {
            if (workIds.isEmpty()) return@withContext emptyMap()
            store.getCatalogTotalsByWorkIds(workIds)
        }

    suspend fun loadListing(tab: BrowseTab, page: Int): ListingPage = withContext(Dispatchers.IO) {
        when (tab) {
            is BrowseTab.Favorite -> loadFavoriteListing(tab.sourceId)
            is BrowseTab.Remote -> fetchRemoteListing(tab.sourceId, tab.catalog.id, page)
        }
    }

    private suspend fun loadFavoriteListing(sourceId: String): ListingPage {
        val sid = sourceId.ifBlank { WorkId.DEFAULT_SOURCE }
        val favRecords = store.getFavoritesBySource(sid)
        val local = favRecords.map { it.toItem().copy(isFavorite = true) }
        val blankRecords = favRecords.filter { it.thumbUrl.isBlank() }
        val enrichedLocal = if (blankRecords.isEmpty()) {
            local
        } else {
            val historyMap = store.getHistoryByWorkIds(blankRecords.map { it.workId() })
                .associateBy { it.workId().storageKey() }
            val updatedFavs = mutableListOf<FavoriteRecord>()
            val favByKey = blankRecords.associateBy { it.workId().storageKey() }
            val result = local.map { fav ->
                if (fav.thumbUrl.isBlank()) {
                    val key = fav.workId().storageKey()
                    val histThumb = historyMap[key]?.toonThumbUrl
                    if (!histThumb.isNullOrBlank()) {
                        favByKey[key]?.let { updatedFavs.add(it.copy(thumbUrl = histThumb)) }
                        fav.copy(thumbUrl = histThumb)
                    } else fav
                } else fav
            }
            if (updatedFavs.isNotEmpty()) {
                try {
                    store.upsertFavorites(updatedFavs)
                } catch (_: Exception) {
                }
            }
            result
        }
        val items = FavoriteListing.assemble(enrichedLocal)
        return ListingPage(
            items = applyFlags(items, touchFavorites = false),
            currentPage = 1,
            lastPage = 1,
        )
    }

    private suspend fun fetchRemoteListing(sourceId: String, catalogId: String, page: Int): ListingPage {
        val source = sources.get(sourceId)
        val parsed = source.loadListing(catalogId, page, client)
        if (parsed.items.isEmpty() && !source.emptyListingOk) {
            error("목록을 읽지 못했습니다. 사이트 구조가 바뀌었을 수 있습니다.")
        }
        return parsed.copy(items = applyFlags(parsed.items).distinctBy { it.listingKey() })
    }

    suspend fun loadEpisodes(item: ToonItem, page: Int): EpisodePage =
        loadEpisodes(item, page, background = false)

    internal suspend fun loadEpisodes(item: ToonItem, page: Int, background: Boolean): EpisodePage =
        withContext(Dispatchers.IO) {
            val source = sourceFor(item)
            val parsed = if (background) {
                source.loadEpisodesBackground(item, page, client)
            } else {
                source.loadEpisodes(item, page, client)
            }
            if (parsed.items.isEmpty() && !source.emptyEpisodesOk) {
                error("회차 목록을 읽지 못했습니다.")
            }
            val firstEp = parsed.items.firstOrNull()
            val firstDate = firstEp?.date
            val firstThumb = firstEp?.thumbUrl
            val workId = item.workId()
            touchFavoriteUpdatedAt(workId, firstDate)
            touchFavoriteThumbnail(workId, firstThumb)
            val readMap = store.getReadEpisodes(workId).associateBy { it.wrId }
            val readStates = readMap.mapValues { (_, read) ->
                RepositoryTransforms.EpisodeReadState(read.readAt, read.lastPage)
            }
            RepositoryTransforms.enrichEpisodePage(parsed, readStates)
        }

    suspend fun loadAllEpisodes(item: ToonItem): List<EpisodeItem> =
        EpisodeCatalog.loadAllPages { page -> loadEpisodes(item, page) }

    suspend fun loadLocalEpisodes(item: ToonItem): EpisodePage = withContext(Dispatchers.IO) {
        val workId = item.workId()
        val rows = downloadManager?.getDownloadedEpisodeRecords(workId).orEmpty()
        if (rows.isEmpty()) {
            return@withContext EpisodePage(emptyList(), 1, 1)
        }
        val readMap = store.getReadEpisodes(workId).associateBy { it.wrId }
        val items = EpisodeCatalog.fromOffline(
            rows = rows.map { row ->
                OfflineEpisodeRef(
                    wrId = row.wrId,
                    title = row.episodeTitle,
                    href = row.episodeHref,
                    thumbUrl = row.toonThumbUrl.ifBlank { null },
                )
            },
            readAtByWrId = readMap.mapValues { it.value.readAt },
            lastPageByWrId = readMap.mapValues { it.value.lastPage },
        )
        EpisodePage(items = items.distinctBy { it.wrId }, currentPage = 1, lastPage = 1)
    }

    override fun close() {
        syncScope.cancel()
    }

    fun syncEpisodeCounts(
        items: List<ToonItem>,
        onThumbnailResolved: ((workId: WorkId, thumbUrl: String) -> Unit)? = null,
        onBatchUpdated: ((List<EpisodeCountUpdate>) -> Unit)? = null,
        onUpdated: ((workId: WorkId, total: EpisodeListingTotal, progressText: String) -> Unit)? = null,
    ): Job? {
        if (items.isEmpty()) return null
        return syncScope.launch {
            val workIds = items.map { it.workId() }
            val historyMap = ConcurrentHashMap<String, ReadHistoryRecord>().apply {
                try {
                    store.getHistoryByWorkIds(workIds).forEach { put(it.workId().storageKey(), it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            val catalogTotals = ConcurrentHashMap<String, EpisodeListingTotal>().apply {
                try {
                    putAll(store.getCatalogTotalsByWorkIds(workIds))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            val readCountsMap = try {
                countReadEpisodesNow(workIds)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyMap()
            }

            val sync = syncManager
            if (sync != null) {
                items.groupBy { it.sourceId }.forEach { (_, sourceItems) ->
                    sourceItems.firstOrNull()?.let { sample ->
                        resolveSourceBindingIfNeeded(sync, sample, sourceItems)
                    }
                }
                fetchRemoteCatalogTotals(
                    sync = sync,
                    workIds = workIds,
                    catalogTotals = catalogTotals,
                    historyMap = historyMap,
                    readCountsMap = readCountsMap,
                    onBatchUpdated = onBatchUpdated,
                    onUpdated = onUpdated,
                )
            }

            val discoveredUpdates = syncLocalEpisodeMetadata(
                items = items,
                catalogTotals = catalogTotals,
                historyMap = historyMap,
                readCountsMap = readCountsMap,
                onThumbnailResolved = onThumbnailResolved,
                onBatchUpdated = onBatchUpdated,
                onUpdated = onUpdated,
            )

            if (discoveredUpdates.isNotEmpty() && sync != null) {
                reportDiscoveredCatalogUpdates(sync, discoveredUpdates)
            }
        }
    }

    private suspend fun resolveSourceBindingIfNeeded(
        sync: BaseSyncManager,
        sampleItem: ToonItem,
        items: List<ToonItem>,
    ) {
        if (bindingManager.hasBinding(sampleItem.sourceId) || !activeResolvingSources.add(sampleItem.sourceId)) {
            return
        }
        try {
            val srcObj = try { sources.getOrNull(sampleItem.sourceId) } catch (_: Exception) { null }
            val host = SourceRegistry.hostOf(srcObj?.origin.orEmpty()).orEmpty()
            val sampleWorks = items.take(30).map {
                SourceSampleWorkWire(
                    id = it.id,
                    title = it.title,
                    href = it.href,
                    thumbUrl = it.thumbUrl,
                )
            }
            val res = sync.resolveSource(
                SourceResolveWire(
                    clientSourceId = sampleItem.sourceId,
                    originHost = host,
                    sampleToonIds = items.map { it.id }.take(50),
                    sampleTitles = items.map { it.title }.take(50),
                    displayName = srcObj?.displayName.orEmpty(),
                    catalogs = srcObj?.catalogs?.map { "${it.id}:${it.label}" }.orEmpty(),
                    episodePageSize = srcObj?.episodePageSize ?: 0,
                    sampleWorks = sampleWorks,
                ),
            )
            if (res != null) {
                bindingManager.bind(sampleItem.sourceId, res.canonicalSourceId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        } finally {
            activeResolvingSources.remove(sampleItem.sourceId)
        }
    }

    private suspend fun fetchRemoteCatalogTotals(
        sync: BaseSyncManager,
        workIds: List<WorkId>,
        catalogTotals: ConcurrentHashMap<String, EpisodeListingTotal>,
        historyMap: ConcurrentHashMap<String, ReadHistoryRecord>,
        readCountsMap: Map<String, Int>,
        onBatchUpdated: ((List<EpisodeCountUpdate>) -> Unit)?,
        onUpdated: ((workId: WorkId, total: EpisodeListingTotal, progressText: String) -> Unit)?,
    ) {
        val missingFromLocal = workIds.filter { (catalogTotals[it.storageKey()]?.count ?: 0) == 0 }
        if (missingFromLocal.isEmpty()) return
        try {
            val localByCanonical = LinkedHashMap<Pair<String, String>, MutableList<WorkId>>(missingFromLocal.size)
            val canonicalQueries = ArrayList<WorkId>(missingFromLocal.size)
            for (localWorkId in missingFromLocal) {
                val cSid = bindingManager.getCanonicalSourceId(localWorkId.sourceId)
                val canonicalKey = cSid to localWorkId.toonId
                val bucket = localByCanonical.getOrPut(canonicalKey) { mutableListOf() }
                if (bucket.isEmpty()) {
                    canonicalQueries.add(if (cSid != localWorkId.sourceId) WorkId(cSid, localWorkId.toonId) else localWorkId)
                }
                if (localWorkId !in bucket) {
                    bucket.add(localWorkId)
                }
            }
            val remoteEntries = sync.fetchCatalogBatch(canonicalQueries)
            if (remoteEntries.isEmpty()) return

            val catalogRecords = mutableListOf<ToonCatalogRecord>()
            for (wire in remoteEntries) {
                val counted = wire.total() ?: continue
                val targets = localByCanonical[wire.sourceId to wire.toonId]
                    ?: listOf(WorkId(bindingManager.getLocalSourceId(wire.sourceId), wire.toonId))
                for (targetWorkId in targets) {
                    catalogRecords.add(ToonCatalogRecord.of(targetWorkId, counted, wire.updatedAt))
                }
            }
            if (catalogRecords.isEmpty()) return

            store.upsertCatalogEntries(catalogRecords)
            val historiesToSave = mutableListOf<ReadHistoryRecord>()
            val batchUpdates = mutableListOf<EpisodeCountUpdate>()
            for (record in catalogRecords) {
                val workId = record.workId()
                val key = workId.storageKey()
                val counted = record.total() ?: continue
                val prev = catalogTotals[key]
                catalogTotals[key] = counted
                val hist = historyMap[key]
                if (hist != null) {
                    val updatedHist = hist.withMergedTotal(counted)
                    if (updatedHist !== hist) {
                        historiesToSave.add(updatedHist)
                        historyMap[key] = updatedHist
                    }
                }
                if (prev == null || prev.count != counted.count) {
                    val progressText = formatReadProgress(
                        record.sourceId,
                        historyMap[key]?.lastReadOrder ?: 0,
                        counted,
                        readCountsMap[key] ?: 0,
                    )
                    batchUpdates.add(EpisodeCountUpdate(workId, counted, progressText))
                }
            }
            if (historiesToSave.isNotEmpty()) {
                store.upsertHistoryAll(historiesToSave)
            }
            if (batchUpdates.isNotEmpty()) {
                onBatchUpdated?.invoke(batchUpdates)
                onUpdated?.let { cb ->
                    batchUpdates.forEach { cb(it.workId, it.total, it.progressText) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private suspend fun syncLocalEpisodeMetadata(
        items: List<ToonItem>,
        catalogTotals: ConcurrentHashMap<String, EpisodeListingTotal>,
        historyMap: ConcurrentHashMap<String, ReadHistoryRecord>,
        readCountsMap: Map<String, Int>,
        onThumbnailResolved: ((workId: WorkId, thumbUrl: String) -> Unit)?,
        onBatchUpdated: ((List<EpisodeCountUpdate>) -> Unit)?,
        onUpdated: ((workId: WorkId, total: EpisodeListingTotal, progressText: String) -> Unit)?,
    ): List<SyncCatalogWire> {
        val targets = items.filter { item ->
            val key = item.workId().storageKey()
            val shouldSync = RepositoryTransforms.needsEpisodeSync(
                knownTotal = catalogTotals[key],
                lastReadOrder = historyMap[key]?.lastReadOrder ?: 0,
                thumbUrl = item.thumbUrl,
                isFavorite = item.isFavorite,
            )
            shouldSync && activeSyncKeys.add(key)
        }
        if (targets.isEmpty()) return emptyList()

        val discoveredUpdates = Collections.synchronizedList(mutableListOf<SyncCatalogWire>())
        val nextIndex = AtomicInteger(0)
        val workerCount = minOf(SYNC_CONCURRENCY, targets.size)
        try {
            coroutineScope {
                repeat(workerCount) {
                    launch {
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val idx = nextIndex.getAndIncrement()
                            if (idx >= targets.size) break
                            val target = targets[idx]
                            val key = target.workId().storageKey()
                            try {
                                val metadata = fetchEpisodeMetadata(target, background = true)
                                val counted = metadata.total
                                val thumb = metadata.thumbUrl
                                if (!thumb.isNullOrBlank()) {
                                    onThumbnailResolved?.invoke(target.workId(), thumb)
                                }
                                if (counted != null) {
                                    val prev = catalogTotals.put(key, counted)
                                    val updatedAt = now()
                                    store.recordCatalogTotal(target.workId(), counted, updatedAt)

                                    if (prev != counted) {
                                        discoveredUpdates.add(
                                            SyncCatalogWire(
                                                sourceId = target.sourceId,
                                                toonId = target.id,
                                                totalEpisodes = counted.count,
                                                updatedAt = updatedAt,
                                                lastPage = counted.lastPage,
                                                pageSize = counted.pageSize,
                                                delta = counted.delta,
                                            ),
                                        )
                                    }

                                    val existing = store.getHistory(target.workId())
                                    val updatedHist = existing?.withMergedTotal(counted)
                                    if (existing != null && updatedHist != null && updatedHist !== existing) {
                                        store.upsertHistory(updatedHist)
                                        historyMap[key] = updatedHist
                                    }
                                    val progressText = formatReadProgress(
                                        target.sourceId,
                                        updatedHist?.lastReadOrder ?: 0,
                                        counted,
                                        readCountsMap[key] ?: 0,
                                    )
                                    if (progressText.isNotBlank()) {
                                        val update = EpisodeCountUpdate(target.workId(), counted, progressText)
                                        onBatchUpdated?.invoke(listOf(update))
                                        onUpdated?.invoke(target.workId(), counted, progressText)
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                            } finally {
                                activeSyncKeys.remove(key)
                            }
                        }
                    }
                }
            }
        } finally {
            targets.forEach { activeSyncKeys.remove(it.workId().storageKey()) }
        }
        return discoveredUpdates
    }

    private suspend fun reportDiscoveredCatalogUpdates(
        sync: BaseSyncManager,
        discoveredUpdates: List<SyncCatalogWire>,
    ) {
        try {
            val canonicalUpdates = discoveredUpdates.map {
                val cSid = bindingManager.getCanonicalSourceId(it.sourceId)
                if (cSid != it.sourceId) it.copy(sourceId = cSid) else it
            }
            sync.reportCatalog(canonicalUpdates)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    suspend fun fetchEpisodeMetadata(
        item: ToonItem,
        knownPage: EpisodePage? = null,
    ): RepositoryTransforms.EpisodeMetadata =
        fetchEpisodeMetadata(item, knownPage, background = false)

    internal suspend fun fetchEpisodeMetadata(
        item: ToonItem,
        knownPage: EpisodePage? = null,
        background: Boolean,
    ): RepositoryTransforms.EpisodeMetadata = withContext(Dispatchers.IO) {
        val pageSize = sourceFor(item).episodePageSize
        val needThumb = item.thumbUrl.isBlank()
        if (knownPage != null && knownPage.lastPage <= 1 && knownPage.currentPage <= 1) {
            val singleTotal = RepositoryTransforms.totalFromPage(knownPage, pageSize, null)
            val thumb = if (!needThumb) null else knownPage.items.firstOrNull()?.thumbUrl?.ifBlank { null }
            return@withContext RepositoryTransforms.EpisodeMetadata(singleTotal, thumb)
        }
        val known = store.getCatalogEntry(item.workId())?.total()
        val loaded = HashMap<Int, EpisodePage>()
        if (knownPage != null) loaded[knownPage.currentPage] = knownPage
        suspend fun page(number: Int): EpisodePage =
            loaded[number] ?: loadEpisodes(item, number, background = background).also { loaded[number] = it }
        fun thumbFrom(number: Int): String? =
            if (!needThumb) null else loaded[number]?.items?.firstOrNull()?.thumbUrl?.ifBlank { null }

        val shapeStillMatches = knownPage == null || (known != null && known.describes(knownPage.lastPage, pageSize))
        if (known != null && known.isValid && shapeStillMatches) {
            val tailPage = known.lastPage.coerceAtLeast(1)
            val tail = page(tailPage)
            val reused = RepositoryTransforms.totalFromPage(tail, pageSize, known)
            if (reused != null) {
                if (needThumb && tailPage != 1) page(1)
                return@withContext RepositoryTransforms.EpisodeMetadata(reused, thumbFrom(tailPage) ?: thumbFrom(1))
            }
        }

        val counted = RepositoryTransforms.countEpisodeListing(pageSize) { number -> page(number) }
        RepositoryTransforms.EpisodeMetadata(counted, thumbFrom(1))
    }

    suspend fun loadImages(episode: EpisodeItem, workId: WorkId? = null): List<String> = withContext(Dispatchers.IO) {
        if (workId != null && downloadManager != null) {
            val localImages = downloadManager!!.getLocalEpisodeImages(workId, episode.wrId)
            if (!localImages.isNullOrEmpty()) {
                return@withContext localImages
            }
        }
        val resolved = workId ?: error("sourceId required")
        val sourceId = resolved.sourceId.takeIf { it.isNotBlank() } ?: error("sourceId required")
        val item = ToonItem(
            id = resolved.toonId,
            title = "",
            thumbUrl = "",
            href = episode.href,
            sourceId = sourceId,
        )
        val parsed = sourceFor(item).resolveImages(episode, item, client)
        if (parsed.isEmpty()) {
            error("만화 이미지를 불러오지 못했습니다.")
        }
        parsed
    }

    suspend fun suggest(query: String, sourceId: String): List<SearchSuggestion> =
        withContext(Dispatchers.IO) {
            val q = query.trim()
            if (q.isEmpty()) return@withContext emptyList()
            val source = sources.get(sourceId)
            source.suggest(SearchQuery(q, language = source.searchLanguage()), client)
        }

    suspend fun search(query: String, sourceId: String): List<ToonItem> =
        withContext(Dispatchers.IO) {
            val q = query.trim()
            if (q.isEmpty()) return@withContext emptyList()
            val source = sources.get(sourceId)
            val items = source.search(SearchQuery(q, language = source.searchLanguage()), client)
            applyFlags(items).distinctBy { it.listingKey() }
        }

    suspend fun markSeen(items: List<ToonItem>) = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext
        val nowMs = now()
        val existing = store.getSeenByWorkIds(items.map { it.workId() })
        val rows = items.mapNotNull { item ->
            val workId = writableWorkId(item) ?: return@mapNotNull null
            val prev = existing[workId.storageKey()]
            SeenRecord(
                sourceId = workId.sourceId,
                id = workId.toonId,
                title = item.title,
                updatedAt = item.updatedAt,
                firstSeenAt = prev?.firstSeenAt ?: nowMs,
                lastSeenAt = nowMs,
                notifiedKey = prev?.notifiedKey ?: "",
            )
        }
        if (rows.isNotEmpty()) store.upsertSeenAll(rows)
    }

    suspend fun checkLatestUpdates(): List<ToonItem> = withContext(Dispatchers.IO) {
        val favorites = store.getAllFavorites()
        if (favorites.isEmpty()) return@withContext emptyList()

        val unseen = mutableListOf<ToonItem>()
        val updatedSeen = mutableListOf<SeenRecord>()
        val nowMs = now()

        for ((sourceId, rows) in favorites.groupBy { it.sourceId.ifBlank { WorkId.DEFAULT_SOURCE } }) {
            val source = sources.getOrNull(sourceId) ?: continue
            val notifEnabled = sourceSettings?.isNotificationEnabled(sourceId) ?: true
            if (!notifEnabled) continue
            val candidates = try {
                val latest = if (source.notificationMode == NotificationMode.LATEST_INTERSECTION) {
                    fetchRemoteListing(sourceId, "LATEST", 1).items
                } else {
                    null
                }
                LatestUpdateSelection.candidates(
                    source = source,
                    favorites = rows.map { it.toItem() },
                    latestItems = latest,
                    sourceEnabled = isSourceEnabled(sourceId),
                    notificationEnabled = notifEnabled,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            if (candidates.isEmpty()) continue
            val candidateWorkIds = candidates.map { it.workId() }
            val existing = store.getSeenByWorkIds(candidateWorkIds)
            val historiesByKey = try {
                store.getHistoryByWorkIds(candidateWorkIds).associateBy { it.workId().storageKey() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyMap()
            }
            val totalsByKey = try {
                store.getCatalogTotalsByWorkIds(candidateWorkIds)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyMap()
            }
            val semaphore = Semaphore(3)
            val outcomes = coroutineScope {
                candidates.map { item ->
                    async {
                        semaphore.withPermit {
                            try {
                                val workId = writableWorkId(item) ?: return@withPermit null
                                val key = workId.storageKey()
                                val epPage = loadEpisodes(item, 1, background = true)
                                val latestEp = epPage.items.firstOrNull() ?: return@withPermit null
                                val latestWrId = latestEp.wrId
                                val notifyKey = "$key|$latestWrId"

                                if (existing[key]?.notifiedKey == notifyKey) {
                                    return@withPermit null
                                }

                                val workHistory = historiesByKey[key]
                                val isRead = workHistory?.lastWrId == latestWrId ||
                                    store.getReadEpisode(workId, latestWrId) != null

                                val pageSize = source.episodePageSize
                                val storedTotal = totalsByKey[key]
                                val countedTotal = RepositoryTransforms.totalFromPage(epPage, pageSize, storedTotal)
                                    ?: storedTotal?.takeIf { it.describes(epPage.lastPage, pageSize) }
                                if (countedTotal != null && countedTotal != storedTotal) {
                                    store.recordCatalogTotal(workId, countedTotal, nowMs)
                                }

                                if (countedTotal != null && workHistory != null) {
                                    val updatedHistory = workHistory.withMergedTotal(countedTotal)
                                    if (updatedHistory !== workHistory) {
                                        store.upsertHistory(updatedHistory)
                                    }
                                }

                                val latestDate = latestEp.date ?: item.updatedAt
                                val prev = existing[workId.storageKey()]
                                val seen = SeenRecord(
                                    sourceId = workId.sourceId,
                                    id = workId.toonId,
                                    title = item.title,
                                    updatedAt = latestDate,
                                    firstSeenAt = prev?.firstSeenAt ?: nowMs,
                                    lastSeenAt = nowMs,
                                    notifiedKey = notifyKey,
                                )
                                val unseenItem = if (!isRead) {
                                    item.copy(
                                        href = latestEp.href,
                                        updatedAt = latestDate,
                                    )
                                } else {
                                    null
                                }
                                seen to unseenItem
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                        }
                    }
                }.awaitAll()
            }
            for (outcome in outcomes) {
                if (outcome == null) continue
                updatedSeen.add(outcome.first)
                outcome.second?.let { unseen.add(it) }
            }
        }

        if (updatedSeen.isNotEmpty()) {
            store.upsertSeenAll(updatedSeen)
        }

        unseen
    }

    private suspend fun applyFlags(items: List<ToonItem>, touchFavorites: Boolean = true): List<ToonItem> {
        if (items.isEmpty()) return items
        val workIds = items.map { it.workId() }
        val favoritesByKey = store.getFavoritesByWorkIds(workIds).associateBy { it.workId().storageKey() }
        val favoriteKeys = favoritesByKey.keys
        val total = store.countSeen()
        val existing = if (total == 0) emptyMap() else store.getSeenByWorkIds(workIds)
        val historyMap = try {
            store.getHistoryByWorkIds(workIds).associateBy { it.workId().storageKey() }
        } catch (_: Exception) {
            emptyMap()
        }
        val readCounts = countReadEpisodesNow(workIds.filter { historyMap.containsKey(it.storageKey()) })
        val catalogTotals = try {
            store.getCatalogTotalsByWorkIds(workIds)
        } catch (_: Exception) {
            emptyMap()
        }
        if (touchFavorites && favoritesByKey.isNotEmpty()) {
            val updatedFavs = mutableListOf<FavoriteRecord>()
            for (item in items) {
                val incoming = item.updatedAt
                if (incoming.isNullOrBlank()) continue
                val fav = favoritesByKey[item.workId().storageKey()] ?: continue
                if (UpdateDates.shouldReplace(fav.updatedAt, incoming)) {
                    updatedFavs.add(fav.copy(updatedAt = incoming.trim()))
                }
            }
            if (updatedFavs.isNotEmpty()) {
                try {
                    store.upsertFavorites(updatedFavs)
                } catch (_: Exception) {
                }
            }
        }
        return RepositoryTransforms.applyListingFlags(
            items = items,
            seenCount = total,
            favoriteKeys = favoriteKeys,
            seenByKey = existing,
            historyByKey = historyMap,
            readCountsByKey = readCounts,
            totalsByKey = catalogTotals,
            seenUpdatedAt = { it.updatedAt },
        ) { item, history, countedTotal, readCount ->
            formatReadProgress(item.sourceId, history?.lastReadOrder ?: 0, countedTotal, readCount)
        }
    }

    suspend fun refreshProgress(items: List<ToonItem>): List<ToonItem> = withContext(Dispatchers.IO) {
        applyFlags(items)
    }

    suspend fun isFavorite(workId: WorkId): Boolean = withContext(Dispatchers.IO) {
        store.hasFavorite(workId)
    }

    suspend fun toggleFavorite(item: ToonItem): Boolean? = withContext(Dispatchers.IO) {
        val workId = writableWorkId(item) ?: return@withContext null
        val result = store.inTransaction {
            val exists = store.hasFavorite(workId)
            if (exists) {
                store.deleteFavorite(workId)
                store.recordTombstone("FAVORITE", workId.storageKey(), now())
                false
            } else {
                val effectiveThumb = item.thumbUrl.ifBlank {
                    store.getHistory(workId)?.toonThumbUrl.orEmpty()
                }
                store.upsertFavorite(
                    FavoriteRecord(
                        sourceId = workId.sourceId,
                        id = workId.toonId,
                        title = item.title,
                        thumbUrl = effectiveThumb,
                        href = item.href,
                        genre = item.genre,
                        updatedAt = item.updatedAt,
                        savedAt = now(),
                    ),
                )
                store.deleteTombstone("FAVORITE", workId.storageKey())
                true
            }
        }
        syncManager?.triggerDebouncedPush()
        result
    }

    suspend fun getReaderSetting(workId: WorkId): RepositoryTransforms.ReaderSettingValues? =
        withContext(Dispatchers.IO) {
            val setting = store.getReaderSetting(workId) ?: return@withContext null
            RepositoryTransforms.parseReaderSetting(
                setting.viewMode,
                setting.readDirection,
                setting.splitMode,
            )
        }

    suspend fun saveReaderSetting(
        workId: WorkId,
        viewMode: ViewMode,
        readDirection: ReadDirection,
        splitMode: SplitMode,
    ) = withContext(Dispatchers.IO) {
        val writable = writableId(workId) ?: return@withContext
        store.upsertReaderSetting(
            ReaderSettingRecord(
                sourceId = writable.sourceId,
                toonId = writable.toonId,
                viewMode = viewMode.name,
                readDirection = readDirection.name,
                splitMode = splitMode.name,
                updatedAt = now(),
            ),
        )
        syncManager?.triggerDebouncedPush()
    }

    suspend fun markEpisodeRead(workId: WorkId, wrId: String, lastPage: Int = 0): Long =
        withContext(Dispatchers.IO) {
            val writable = writableId(workId) ?: return@withContext now()
            val readAt = now()
            store.upsertReadEpisode(
                ReadEpisodeRecord(
                    sourceId = writable.sourceId,
                    toonId = writable.toonId,
                    wrId = wrId,
                    readAt = readAt,
                    lastPage = lastPage,
                ),
            )
            syncManager?.triggerDebouncedPush()
            readAt
        }

    suspend fun saveEpisodePage(workId: WorkId, wrId: String, page: Int) = withContext(Dispatchers.IO) {
        store.updateReadEpisodeLastPage(workId, wrId, page, now())
    }

    suspend fun getReadEpisodeRecord(workId: WorkId, wrId: String): ReadEpisodeRecord? =
        withContext(Dispatchers.IO) {
            store.getReadEpisode(workId, wrId)
        }

    fun formatReadProgress(
        sourceId: String,
        lastReadOrder: Int,
        total: EpisodeListingTotal?,
        readCount: Int,
    ): String {
        val mode = sourceSettings?.progressDisplayMode(sourceId)
        return sources.formatReadProgress(sourceId, lastReadOrder, total, readCount, mode)
    }

    suspend fun countReadEpisodes(workId: WorkId): Int = withContext(Dispatchers.IO) {
        store.countReadEpisodesByToon(workId)
    }

    suspend fun countReadEpisodes(workIds: List<WorkId>): Map<String, Int> = withContext(Dispatchers.IO) {
        countReadEpisodesNow(workIds)
    }

    suspend fun getHistoryRecords(sourceId: String): List<ReadHistoryRecord> = withContext(Dispatchers.IO) {
        val sid = sourceId.ifBlank { WorkId.DEFAULT_SOURCE }
        val rows = store.getHistoryBySource(sid)
        if (rows.isEmpty()) return@withContext emptyList()
        val catMap = store.getCatalogTotalsByWorkIds(rows.map { it.workId() })
        rows.map { row -> row.withMergedTotal(catMap[row.workId().storageKey()]) }
    }

    suspend fun getHistoryRecord(workId: WorkId): ReadHistoryRecord? = withContext(Dispatchers.IO) {
        val row = store.getHistory(workId) ?: return@withContext null
        row.withMergedTotal(store.getCatalogEntry(workId)?.total())
    }

    suspend fun saveHistoryRecord(history: ReadHistoryRecord) = withContext(Dispatchers.IO) {
        val workId = writableId(history.sourceId, history.toonId) ?: return@withContext
        val stored = if (history.sourceId == workId.sourceId) history else history.copy(sourceId = workId.sourceId)
        store.inTransaction {
            store.upsertHistory(stored)
            store.deleteTombstone("HISTORY", workId.storageKey())
            val nowMs = now()
            val existing = store.getSeenByWorkIds(listOf(workId))[workId.storageKey()]
            val safeNotifiedKey = existing?.notifiedKey?.takeIf { it.isNotBlank() }
                ?: "${workId.storageKey()}|${stored.lastWrId}"
            store.upsertSeenAll(
                listOf(
                    SeenRecord(
                        sourceId = workId.sourceId,
                        id = workId.toonId,
                        title = stored.toonTitle,
                        updatedAt = existing?.updatedAt,
                        firstSeenAt = existing?.firstSeenAt ?: nowMs,
                        lastSeenAt = nowMs,
                        notifiedKey = safeNotifiedKey,
                    ),
                ),
            )
        }
        syncManager?.triggerDebouncedPush()
    }

    suspend fun deleteHistory(workId: WorkId) = withContext(Dispatchers.IO) {
        store.inTransaction {
            store.deleteHistory(workId)
            store.recordTombstone("HISTORY", workId.storageKey(), now())
        }
        syncManager?.triggerDebouncedPush()
    }

    suspend fun clearHistory(sourceId: String) = withContext(Dispatchers.IO) {
        val sid = sourceId.ifBlank { WorkId.DEFAULT_SOURCE }
        store.inTransaction {
            val rows = store.getHistoryBySource(sid)
            val nowMs = now()
            if (rows.isNotEmpty()) {
                store.recordTombstones(
                    rows.map { TombstoneRecord("HISTORY", it.workId().storageKey(), nowMs) },
                )
            }
            store.clearHistoryBySource(sid)
        }
        syncManager?.triggerDebouncedPush()
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        SharedBackupManager.createBackupJson(store, now)
    }

    suspend fun importBackupJson(jsonString: String): BackupResult = withContext(Dispatchers.IO) {
        SharedBackupManager.restoreBackupJson(store, jsonString)
    }

    suspend fun getBackupStats(): BackupStats = withContext(Dispatchers.IO) {
        SharedBackupManager.getStats(store)
    }

    private suspend fun touchFavoriteUpdatedAt(workId: WorkId, updatedAt: String?) {
        if (updatedAt.isNullOrBlank()) return
        try {
            val current = store.getFavorite(workId) ?: return
            if (!UpdateDates.shouldReplace(current.updatedAt, updatedAt)) return
            store.updateFavoriteUpdatedAt(workId, updatedAt.trim())
        } catch (_: Exception) {
        }
    }

    private suspend fun touchFavoriteThumbnail(workId: WorkId, thumbUrl: String?) {
        if (thumbUrl.isNullOrBlank()) return
        try {
            store.updateFavoriteThumbUrlIfBlank(workId, thumbUrl)
        } catch (_: Exception) {
        }
    }

    private suspend fun countReadEpisodesNow(workIds: List<WorkId>): Map<String, Int> {
        val needed = workIds.filter {
            sources.progressDisplayMode(it.sourceId, sourceSettings).requiresReadCount(it.sourceId)
        }
        if (needed.isEmpty()) return emptyMap()
        return store.countReadEpisodesByWorkIds(needed)
    }

    private fun sourceFor(item: ToonItem) = sources.get(item.sourceId)

    private fun writableWorkId(item: ToonItem): WorkId? =
        writableId(item.sourceId, item.id)

    private fun writableId(workId: WorkId): WorkId? =
        SourceAccess.writable(workId, isSourceEnabled, installedIds())

    private fun writableId(sourceId: String, toonId: String): WorkId? =
        SourceAccess.writable(sourceId, toonId, isSourceEnabled, installedIds())

    private fun FavoriteRecord.toItem(): ToonItem = ToonItem(
        id = id,
        title = title,
        thumbUrl = thumbUrl,
        href = href,
        genre = genre,
        updatedAt = updatedAt,
        sourceId = sourceId,
    )

    private companion object {
        const val SYNC_CONCURRENCY = 3
    }
}
