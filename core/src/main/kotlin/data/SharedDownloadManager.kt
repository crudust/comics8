package com.comics8.core.data

import com.comics8.core.download.DownloadEnqueueResult
import com.comics8.core.download.DownloadEpisodeKey
import com.comics8.core.download.DownloadItemStatus
import com.comics8.core.download.DownloadQueueEngine
import com.comics8.core.download.DownloadQueueEntry
import com.comics8.core.download.DownloadQueueState
import com.comics8.core.download.DownloadTask
import com.comics8.core.model.DownloadedToonSummary
import com.comics8.core.model.EpisodeItem
import com.comics8.core.model.ToonItem
import com.comics8.core.network.ImageBatchDownload
import com.comics8.core.network.ToonClient
import com.comics8.core.source.DownloadLayout
import com.comics8.core.source.LocalImageUri
import com.comics8.core.source.SourceAccess
import com.comics8.core.source.SourceRegistry
import com.comics8.core.source.WorkId
import com.comics8.core.storage.ComicLocalStore
import com.comics8.core.storage.DownloadQueueRecord
import com.comics8.core.storage.DownloadedEpisodeRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

interface DownloadNotificationSink {
    fun onQueueStateChanged(state: DownloadQueueState) {}
    fun onActive() {}
    fun onIdle() {}

    companion object {
        val NO_OP = object : DownloadNotificationSink {}
    }
}

open class SharedDownloadManager(
    private val store: ComicLocalStore,
    private val client: ToonClient,
    private val isSourceEnabled: (String) -> Boolean = { false },
    protected val baseDir: File,
    private val sources: SourceRegistry,
    private val installedIds: () -> Set<String> = { sources.knownIds() },
    private val notifications: DownloadNotificationSink = DownloadNotificationSink.NO_OP,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val rootDir = baseDir.apply { mkdirs() }
    private val restored = AtomicBoolean(false)
    private val sortOrderSeq = AtomicLong(0L)

    private val queue = DownloadQueueEngine(
        scope = scope,
        processTask = ::processTask,
        onTaskFailed = { task, message ->
            store.updateDownloadQueueItemStatus(
                workId = task.workId(),
                wrId = task.episode.wrId,
                status = DownloadItemStatus.FAILED.name,
                errorMessage = message,
            )
        },
        onActive = { notifications.onActive() },
        onIdle = { notifications.onIdle() },
    )
    val state: StateFlow<DownloadQueueState> = queue.state

    init {
        scope.launch {
            var lastNotifyAt = 0L
            var lastKey: DownloadEpisodeKey? = null
            var lastStatus: DownloadItemStatus? = null
            var lastPaused = false
            var lastPendingCount = -1
            var lastFailedCount = -1
            var lastTotalImages = -1
            var lastHasAny = false
            state.collect { snapshot ->
                val cur = snapshot.currentEntry
                val curKey = cur?.key
                val curStatus = cur?.status
                val curTotal = cur?.totalImages ?: 0
                val nowMs = System.currentTimeMillis()
                val structuralChange =
                    curKey != lastKey ||
                        curStatus != lastStatus ||
                        snapshot.isPaused != lastPaused ||
                        snapshot.pendingCount != lastPendingCount ||
                        snapshot.failedCount != lastFailedCount ||
                        curTotal != lastTotalImages ||
                        snapshot.hasAnyEntries != lastHasAny
                val isCompleteImage = cur != null && cur.totalImages > 0 && cur.currentImage >= cur.totalImages
                if (structuralChange || isCompleteImage || (nowMs - lastNotifyAt) >= NOTIFICATION_THROTTLE_MS) {
                    lastNotifyAt = nowMs
                    lastKey = curKey
                    lastStatus = curStatus
                    lastPaused = snapshot.isPaused
                    lastPendingCount = snapshot.pendingCount
                    lastFailedCount = snapshot.failedCount
                    lastTotalImages = curTotal
                    lastHasAny = snapshot.hasAnyEntries
                    notifications.onQueueStateChanged(snapshot)
                }
            }
        }
    }

    /**
     * Restores persisted queue rows after source bootstrap completes so JS/external sources are
     * registered before queued downloads start executing.
     */
    fun restoreQueue(startPaused: Boolean = false) {
        if (!restored.compareAndSet(false, true)) return
        scope.launch {
            val records = store.getAllDownloadQueueItems()
            if (records.isEmpty()) return@launch
            val maxSort = records.maxOfOrNull { it.sortOrder } ?: 0L
            advanceSortOrderAbove(maxSort)

            val entries = mutableListOf<DownloadQueueEntry>()
            for (record in records) {
                val workId = record.workId()
                if (store.getDownloadedEpisode(workId, record.wrId) != null) {
                    store.deleteDownloadQueueItem(workId, record.wrId)
                    continue
                }
                val status = when (record.status) {
                    DownloadItemStatus.FAILED.name -> DownloadItemStatus.FAILED
                    else -> DownloadItemStatus.QUEUED
                }
                entries += DownloadQueueEntry(
                    task = DownloadTask(
                        sourceId = record.sourceId,
                        toonId = record.toonId,
                        toonTitle = record.toonTitle,
                        toonThumbUrl = record.toonThumbUrl,
                        toonHref = record.toonHref,
                        episode = EpisodeItem(
                            wrId = record.wrId,
                            title = record.episodeTitle,
                            date = null,
                            thumbUrl = record.toonThumbUrl.ifBlank { null },
                            href = record.episodeHref,
                        ),
                    ),
                    status = status,
                    errorMessage = if (status == DownloadItemStatus.FAILED) record.errorMessage else null,
                    createdAt = record.createdAt,
                )
            }
            if (entries.isNotEmpty()) {
                queue.restore(entries, startPaused = startPaused)
            }
        }
    }

    fun enqueueEpisodes(
        series: ToonItem,
        episodes: List<EpisodeItem>,
        onResult: ((DownloadEnqueueResult) -> Unit)? = null,
    ) {
        if (episodes.isEmpty()) {
            onResult?.invoke(DownloadEnqueueResult(0, 0, 0))
            return
        }
        if (sources.getOrNull(series.sourceId)?.writesDownloads != true) {
            onResult?.invoke(DownloadEnqueueResult(0, 0, 0))
            return
        }
        val workId = SourceAccess.writable(series.sourceId, series.id, isSourceEnabled, installedIds())
        if (workId == null) {
            onResult?.invoke(DownloadEnqueueResult(0, 0, 0))
            return
        }
        val uniqueEpisodes = episodes.distinctBy { it.wrId }
        scope.launch {
            val existing = store.getDownloadedEpisodesByToon(workId).map { it.wrId }.toSet()
            val newEpisodes = uniqueEpisodes.filter { it.wrId !in existing }
            val skippedDownloaded = uniqueEpisodes.size - newEpisodes.size
            if (newEpisodes.isEmpty()) {
                onResult?.invoke(DownloadEnqueueResult(0, skippedDownloaded, 0))
                return@launch
            }

            val candidates = newEpisodes.map { ep ->
                DownloadTask(
                    sourceId = workId.sourceId,
                    toonId = workId.toonId,
                    toonTitle = series.title,
                    toonThumbUrl = series.thumbUrl,
                    toonHref = series.href,
                    episode = ep,
                )
            }
            val added = queue.enqueue(candidates)
            val skippedQueued = candidates.size - added.size
            if (added.isNotEmpty()) {
                val nowMs = System.currentTimeMillis()
                val records = added.map { task ->
                    DownloadQueueRecord(
                        sourceId = task.sourceId,
                        toonId = task.toonId,
                        wrId = task.episode.wrId,
                        toonTitle = task.toonTitle,
                        toonThumbUrl = task.toonThumbUrl,
                        toonHref = task.toonHref,
                        episodeTitle = task.episode.title,
                        episodeHref = task.episode.href,
                        status = DownloadItemStatus.QUEUED.name,
                        errorMessage = null,
                        sortOrder = sortOrderSeq.incrementAndGet(),
                        createdAt = nowMs,
                    )
                }
                store.upsertDownloadQueueItems(records)
            }
            onResult?.invoke(
                DownloadEnqueueResult(
                    enqueuedCount = added.size,
                    skippedAlreadyDownloaded = skippedDownloaded,
                    skippedAlreadyQueued = skippedQueued,
                ),
            )
        }
    }

    private suspend fun processTask(task: DownloadTask, report: (Int, Int) -> Unit) {
        val epDir = DownloadLayout.episodeDir(rootDir, task.workId(), task.episode.wrId).apply { mkdirs() }
        DownloadLayout.clearCompleteMarker(epDir)

        val series = ToonItem(
            id = task.toonId,
            title = task.toonTitle,
            thumbUrl = task.toonThumbUrl,
            href = task.toonHref,
            sourceId = task.sourceId,
        )
        val imageUrls = sources.get(task.sourceId).resolveImages(task.episode, series, client)
        if (imageUrls.isEmpty()) {
            throw IllegalStateException("이미지를 찾을 수 없습니다.")
        }

        report(0, imageUrls.size)

        val batch = ImageBatchDownload.toNumberedFiles(
            urls = imageUrls,
            destDir = epDir,
            fetchBytes = { url -> client.fetchBytes(url) },
            onProgress = { completed, total -> report(completed, total) },
        )
        check(batch.files.size == imageUrls.size) {
            "다운로드 불완전 (${batch.files.size}/${imageUrls.size})"
        }

        DownloadLayout.markComplete(epDir)

        val record = DownloadedEpisodeRecord(
            sourceId = task.sourceId,
            toonId = task.toonId,
            wrId = task.episode.wrId,
            toonTitle = task.toonTitle,
            toonThumbUrl = task.toonThumbUrl,
            toonHref = task.toonHref,
            episodeTitle = task.episode.title,
            episodeHref = task.episode.href,
            imageCount = batch.files.size,
            totalBytes = batch.totalBytes,
            downloadedAt = System.currentTimeMillis(),
            localDirPath = epDir.absolutePath,
        )
        store.inTransaction {
            store.upsertDownloadedEpisode(record)
            store.deleteDownloadQueueItem(task.workId(), task.episode.wrId)
        }
    }

    fun pause() {
        queue.pause()
    }

    fun resume() {
        queue.resume()
    }

    fun cancelEpisode(key: DownloadEpisodeKey) {
        queue.cancelEpisode(key)
        scope.launch {
            store.deleteDownloadQueueItem(key.workId(), key.wrId)
            cleanupPartialDirIfUncommitted(key.workId(), key.wrId)
        }
    }

    fun cancelWork(workId: WorkId) {
        val removed = queue.cancelWork(workId)
        scope.launch {
            store.deleteDownloadQueueItemsByToon(workId)
            removed.forEach { cleanupPartialDirIfUncommitted(it.workId(), it.wrId) }
            cleanupEmptyToonDir(workId)
        }
    }

    fun cancelAll() {
        val removed = queue.cancelAll()
        scope.launch {
            store.clearDownloadQueue()
            removed.forEach { cleanupPartialDirIfUncommitted(it.workId(), it.wrId) }
            removed.map { it.workId() }.distinct().forEach(::cleanupEmptyToonDir)
        }
    }

    fun retryEpisode(key: DownloadEpisodeKey) {
        if (!queue.retryEpisode(key)) return
        scope.launch {
            store.updateDownloadQueueItemStatus(key.workId(), key.wrId, DownloadItemStatus.QUEUED.name, null)
        }
    }

    fun retryWork(workId: WorkId) {
        val retried = queue.retryWork(workId)
        if (retried.isEmpty()) return
        scope.launch {
            retried.forEach { key ->
                store.updateDownloadQueueItemStatus(key.workId(), key.wrId, DownloadItemStatus.QUEUED.name, null)
            }
        }
    }

    fun retryAllFailed() {
        val retried = queue.retryAllFailed()
        if (retried.isEmpty()) return
        scope.launch {
            retried.forEach { key ->
                store.updateDownloadQueueItemStatus(key.workId(), key.wrId, DownloadItemStatus.QUEUED.name, null)
            }
        }
    }

    fun clearFailed() {
        val removed = queue.clearFailed()
        if (removed.isEmpty()) return
        scope.launch {
            store.deleteDownloadQueueItemsByStatus(DownloadItemStatus.FAILED.name)
            removed.forEach { cleanupPartialDirIfUncommitted(it.workId(), it.wrId) }
            removed.map { it.workId() }.distinct().forEach(::cleanupEmptyToonDir)
        }
    }

    override fun close() {
        queue.close()
        scope.cancel()
    }

    suspend fun getLocalEpisodeImages(workId: WorkId, wrId: String): List<String>? = withContext(Dispatchers.IO) {
        val entity = store.getDownloadedEpisode(workId, wrId) ?: return@withContext null
        val dir = DownloadLayout.resolveEpisodeDir(rootDir, workId, wrId, entity.localDirPath)
            ?: return@withContext null
        val files = dir.listFiles { f -> f.isFile && f.length() > 0 && f.name.endsWith(".jpg") }
            ?.sortedBy { it.name }
        if (files.isNullOrEmpty()) return@withContext null
        if (entity.imageCount > 0 && files.size < entity.imageCount) return@withContext null
        if (!DownloadLayout.completeMarker(dir).isFile) {
            DownloadLayout.markComplete(dir)
        }
        files.map { LocalImageUri.fromFile(it) }
    }

    suspend fun deleteEpisodeDownload(workId: WorkId, wrId: String) = withContext(Dispatchers.IO) {
        val key = DownloadEpisodeKey(workId.sourceId, workId.toonId, wrId)
        queue.cancelEpisode(key)
        val existing = store.getDownloadedEpisode(workId, wrId)
        store.inTransaction {
            store.deleteDownloadQueueItem(workId, wrId)
            store.deleteDownloadedEpisode(workId, wrId)
        }
        val epDir = DownloadLayout.episodeDir(rootDir, workId, wrId)
        if (epDir.exists()) epDir.deleteRecursively()
        existing?.localDirPath?.takeIf { it.isNotBlank() }?.let { storedPath ->
            val storedDir = File(storedPath)
            if (storedDir.exists()) storedDir.deleteRecursively()
        }
        cleanupEmptyToonDir(workId)
    }

    suspend fun deleteToonDownloads(workId: WorkId) = withContext(Dispatchers.IO) {
        queue.cancelWork(workId)
        store.inTransaction {
            store.deleteDownloadQueueItemsByToon(workId)
            store.deleteDownloadedEpisodesByToon(workId)
        }
        val toonDir = DownloadLayout.toonDir(rootDir, workId)
        if (toonDir.exists()) {
            toonDir.deleteRecursively()
        }
    }

    suspend fun getDownloadedToonSummaries(sourceId: String): List<DownloadedToonSummary> = withContext(Dispatchers.IO) {
        val sid = sourceId.ifBlank { WorkId.DEFAULT_SOURCE }
        val all = store.getDownloadedEpisodesBySource(sid)
        val grouped = all.groupBy { it.workId().storageKey() }
        grouped.map { (_, epList) ->
            val first = epList.first()
            val totalBytes = epList.sumOf { it.totalBytes }
            val latestDownloadedAt = epList.maxOf { it.downloadedAt }
            DownloadedToonSummary(
                toonId = first.toonId,
                toonTitle = first.toonTitle,
                toonThumbUrl = first.toonThumbUrl,
                toonHref = first.toonHref,
                episodeCount = epList.size,
                totalBytes = totalBytes,
                latestDownloadedAt = latestDownloadedAt,
                sourceId = first.sourceId,
            )
        }.sortedByDescending { it.latestDownloadedAt }
    }

    suspend fun getDownloadedEpisodeRecords(workId: WorkId): List<DownloadedEpisodeRecord> =
        withContext(Dispatchers.IO) {
            store.getDownloadedEpisodesByToon(workId)
        }

    private fun advanceSortOrderAbove(target: Long) {
        while (true) {
            val current = sortOrderSeq.get()
            if (current >= target) return
            if (sortOrderSeq.compareAndSet(current, target)) return
        }
    }

    private suspend fun cleanupPartialDirIfUncommitted(workId: WorkId, wrId: String) {
        try {
            if (store.getDownloadedEpisode(workId, wrId) != null) return
            val epDir = DownloadLayout.episodeDir(rootDir, workId, wrId)
            if (epDir.exists() && !DownloadLayout.isComplete(epDir)) {
                epDir.deleteRecursively()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
    }

    private fun cleanupEmptyToonDir(workId: WorkId) {
        val toonDir = DownloadLayout.toonDir(rootDir, workId)
        if (toonDir.isDirectory && toonDir.listFiles().isNullOrEmpty()) {
            runCatching { toonDir.delete() }
        }
    }

    companion object {
        private const val NOTIFICATION_THROTTLE_MS = 250L
    }
}
