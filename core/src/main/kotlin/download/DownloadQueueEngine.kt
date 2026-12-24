package com.comics8.core.download

import com.comics8.core.source.WorkId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Serial, lifecycle-bound download queue with deduplication, pause/resume, and failure tracking. */
class DownloadQueueEngine(
    scope: CoroutineScope,
    private val processTask: suspend (DownloadTask, (Int, Int) -> Unit) -> Unit,
    private val onTaskFailed: suspend (DownloadTask, String) -> Unit = { _, _ -> },
    private val onActive: () -> Unit = {},
    private val onIdle: () -> Unit = {},
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()
    private val entriesMap = LinkedHashMap<DownloadEpisodeKey, DownloadQueueEntry>()
    private var paused = false
    private var closed = false
    private var currentKey: DownloadEpisodeKey? = null
    private var currentJob: Job? = null
    private var activeNotified = false
    private var completedRevision = 0L
    private val wakeup = Channel<Unit>(Channel.CONFLATED)

    private val _state = MutableStateFlow(DownloadQueueState())
    val state: StateFlow<DownloadQueueState> = _state.asStateFlow()

    private val worker = scope.launch {
        while (true) {
            val next = nextQueuedOrWait() ?: break
            val (key, task, shouldNotifyActive) = next
            if (shouldNotifyActive) {
                onActive()
            }

            val job = launch {
                try {
                    processTask(task) { completed, total ->
                        updateProgress(key, completed, total)
                    }
                    markCompleted(key)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    val message = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
                    val recorded = markFailed(key, message)
                    if (recorded) {
                        onTaskFailed(task, message)
                    }
                }
            }

            val cancelImmediately = synchronized(lock) {
                if (closed || paused || currentKey != key || entriesMap[key]?.status != DownloadItemStatus.DOWNLOADING) {
                    true
                } else {
                    currentJob = job
                    false
                }
            }
            if (cancelImmediately) {
                job.cancel()
            }

            try {
                job.join()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                val notifyIdle = synchronized(lock) {
                    if (currentJob === job) currentJob = null
                    if (currentKey == key) currentKey = null
                    val existing = entriesMap[key]
                    if (paused && existing?.status == DownloadItemStatus.DOWNLOADING) {
                        entriesMap[key] = existing.copy(status = DownloadItemStatus.QUEUED)
                    }
                    publishLocked()
                    val hasRunnable = !paused && entriesMap.values.any { it.status == DownloadItemStatus.QUEUED }
                    if (!hasRunnable && activeNotified) {
                        activeNotified = false
                        true
                    } else {
                        false
                    }
                }
                if (notifyIdle) {
                    onIdle()
                }
            }
        }
    }

    private data class NextTask(
        val key: DownloadEpisodeKey,
        val task: DownloadTask,
        val notifyActive: Boolean,
    )

    private suspend fun nextQueuedOrWait(): NextTask? {
        while (true) {
            val pick = synchronized(lock) {
                if (closed) return null
                if (!paused) {
                    val entry = entriesMap.values.firstOrNull { it.status == DownloadItemStatus.QUEUED }
                    if (entry != null) {
                        entriesMap[entry.key] = entry.copy(
                            status = DownloadItemStatus.DOWNLOADING,
                            currentImage = 0,
                            totalImages = 0,
                            errorMessage = null,
                        )
                        currentKey = entry.key
                        val shouldNotify = !activeNotified
                        if (shouldNotify) activeNotified = true
                        publishLocked()
                        return@synchronized NextTask(entry.key, entry.task, shouldNotify)
                    }
                }
                null
            }
            if (pick != null) return pick
            val signal = wakeup.receiveCatching()
            if (signal.isClosed) return null
        }
    }

    fun enqueue(tasks: Collection<DownloadTask>): List<DownloadTask> {
        if (tasks.isEmpty()) return emptyList()
        val added = mutableListOf<DownloadTask>()
        val shouldWake: Boolean
        synchronized(lock) {
            check(!closed) { "Download queue is closed" }
            val timestamp = now()
            for (task in tasks) {
                val existing = entriesMap[task.key]
                when (existing?.status) {
                    DownloadItemStatus.QUEUED, DownloadItemStatus.DOWNLOADING -> continue
                    DownloadItemStatus.FAILED -> {
                        entriesMap[task.key] = existing.copy(
                            task = task,
                            status = DownloadItemStatus.QUEUED,
                            currentImage = 0,
                            totalImages = 0,
                            errorMessage = null,
                        )
                        added += task
                    }
                    null -> {
                        entriesMap[task.key] = DownloadQueueEntry(
                            task = task,
                            status = DownloadItemStatus.QUEUED,
                            createdAt = timestamp,
                        )
                        added += task
                    }
                }
            }
            if (added.isNotEmpty()) {
                publishLocked()
            }
            shouldWake = added.isNotEmpty() && !paused
        }
        if (shouldWake) {
            wakeup.trySend(Unit)
        }
        return added
    }

    fun restore(entries: List<DownloadQueueEntry>, startPaused: Boolean = false) {
        if (entries.isEmpty()) return
        val shouldWake: Boolean
        synchronized(lock) {
            if (closed) return
            val hasLiveWork = currentKey != null || entriesMap.values.any { it.status == DownloadItemStatus.DOWNLOADING }
            if (!hasLiveWork) {
                paused = startPaused
            }
            var changed = false
            for (entry in entries) {
                if (entry.key in entriesMap) continue
                val normalizedStatus = if (entry.status == DownloadItemStatus.DOWNLOADING) {
                    DownloadItemStatus.QUEUED
                } else {
                    entry.status
                }
                entriesMap[entry.key] = entry.copy(
                    status = normalizedStatus,
                    currentImage = 0,
                    totalImages = 0,
                )
                changed = true
            }
            if (changed || !hasLiveWork) {
                publishLocked()
            }
            shouldWake = !paused && entriesMap.values.any { it.status == DownloadItemStatus.QUEUED }
        }
        if (shouldWake) {
            wakeup.trySend(Unit)
        }
    }

    fun pause() {
        val jobToCancel: Job?
        val notifyIdle: Boolean
        synchronized(lock) {
            paused = true
            jobToCancel = currentJob
            currentJob = null
            val activeKey = currentKey
            currentKey = null
            if (activeKey != null) {
                entriesMap[activeKey]?.let { entry ->
                    if (entry.status == DownloadItemStatus.DOWNLOADING) {
                        entriesMap[activeKey] = entry.copy(status = DownloadItemStatus.QUEUED)
                    }
                }
            }
            publishLocked()
            notifyIdle = activeNotified
            activeNotified = false
        }
        jobToCancel?.cancel()
        if (notifyIdle) {
            onIdle()
        }
    }

    fun resume() {
        val shouldWake: Boolean
        synchronized(lock) {
            if (closed) return
            paused = false
            publishLocked()
            shouldWake = entriesMap.values.any { it.status == DownloadItemStatus.QUEUED }
        }
        if (shouldWake) {
            wakeup.trySend(Unit)
        }
    }

    fun cancelEpisode(key: DownloadEpisodeKey): Boolean {
        val removed: Boolean
        val jobToCancel: Job?
        val notifyIdle: Boolean
        synchronized(lock) {
            removed = entriesMap.remove(key) != null
            if (currentKey == key) {
                jobToCancel = currentJob
                currentJob = null
                currentKey = null
            } else {
                jobToCancel = null
            }
            if (removed) {
                publishLocked()
            }
            notifyIdle = computeShouldNotifyIdleLocked()
        }
        jobToCancel?.cancel()
        if (notifyIdle) {
            onIdle()
        }
        return removed
    }

    fun cancelWork(workId: WorkId): List<DownloadEpisodeKey> {
        val removedKeys: List<DownloadEpisodeKey>
        val jobToCancel: Job?
        val notifyIdle: Boolean
        synchronized(lock) {
            removedKeys = entriesMap.keys.filter { it.workId() == workId }
            removedKeys.forEach { entriesMap.remove(it) }
            if (currentKey?.workId() == workId) {
                jobToCancel = currentJob
                currentJob = null
                currentKey = null
            } else {
                jobToCancel = null
            }
            if (removedKeys.isNotEmpty()) {
                publishLocked()
            }
            notifyIdle = computeShouldNotifyIdleLocked()
        }
        jobToCancel?.cancel()
        if (notifyIdle) {
            onIdle()
        }
        return removedKeys
    }

    fun cancelAll(): List<DownloadEpisodeKey> {
        val removedKeys: List<DownloadEpisodeKey>
        val jobToCancel: Job?
        val notifyIdle: Boolean
        synchronized(lock) {
            removedKeys = entriesMap.keys.toList()
            entriesMap.clear()
            paused = false
            jobToCancel = currentJob
            currentJob = null
            currentKey = null
            publishLocked()
            notifyIdle = activeNotified
            activeNotified = false
        }
        jobToCancel?.cancel()
        if (notifyIdle) {
            onIdle()
        }
        return removedKeys
    }

    fun retryEpisode(key: DownloadEpisodeKey): Boolean {
        val retried: Boolean
        synchronized(lock) {
            if (closed) return false
            val entry = entriesMap[key] ?: return false
            if (entry.status != DownloadItemStatus.FAILED) return false
            entriesMap[key] = entry.copy(
                status = DownloadItemStatus.QUEUED,
                currentImage = 0,
                totalImages = 0,
                errorMessage = null,
            )
            paused = false
            publishLocked()
            retried = true
        }
        if (retried) {
            wakeup.trySend(Unit)
        }
        return retried
    }

    fun retryWork(workId: WorkId): List<DownloadEpisodeKey> =
        retryMatching { it.workId == workId }

    fun retryAllFailed(): List<DownloadEpisodeKey> =
        retryMatching { true }

    private fun retryMatching(predicate: (DownloadQueueEntry) -> Boolean): List<DownloadEpisodeKey> {
        val retried = mutableListOf<DownloadEpisodeKey>()
        synchronized(lock) {
            if (closed) return emptyList()
            for ((key, entry) in entriesMap) {
                if (entry.status == DownloadItemStatus.FAILED && predicate(entry)) {
                    entriesMap[key] = entry.copy(
                        status = DownloadItemStatus.QUEUED,
                        currentImage = 0,
                        totalImages = 0,
                        errorMessage = null,
                    )
                    retried += key
                }
            }
            if (retried.isNotEmpty()) {
                paused = false
                publishLocked()
            }
        }
        if (retried.isNotEmpty()) {
            wakeup.trySend(Unit)
        }
        return retried
    }

    fun clearFailed(): List<DownloadEpisodeKey> {
        val removed = synchronized(lock) {
            val keys = entriesMap.values
                .filter { it.status == DownloadItemStatus.FAILED }
                .map { it.key }
            keys.forEach { entriesMap.remove(it) }
            if (keys.isNotEmpty()) {
                publishLocked()
            }
            keys
        }
        return removed
    }

    fun close() {
        synchronized(lock) {
            closed = true
        }
        cancelAll()
        wakeup.close()
        worker.cancel()
    }

    private fun updateProgress(key: DownloadEpisodeKey, completed: Int, total: Int) {
        synchronized(lock) {
            if (currentKey != key) return
            val entry = entriesMap[key] ?: return
            if (entry.status != DownloadItemStatus.DOWNLOADING) return
            entriesMap[key] = entry.copy(currentImage = completed, totalImages = total)
            publishLocked()
        }
    }

    private fun markCompleted(key: DownloadEpisodeKey) {
        synchronized(lock) {
            if (entriesMap.remove(key) != null) {
                completedRevision++
                publishLocked()
            }
        }
    }

    private fun markFailed(key: DownloadEpisodeKey, message: String): Boolean = synchronized(lock) {
        val entry = entriesMap[key] ?: return@synchronized false
        if (entry.status != DownloadItemStatus.DOWNLOADING) return@synchronized false
        entriesMap[key] = entry.copy(
            status = DownloadItemStatus.FAILED,
            errorMessage = message,
        )
        publishLocked()
        true
    }

    private fun computeShouldNotifyIdleLocked(): Boolean {
        val hasRunnable = !paused && entriesMap.values.any {
            it.status == DownloadItemStatus.QUEUED || it.status == DownloadItemStatus.DOWNLOADING
        }
        return if (!hasRunnable && activeNotified) {
            activeNotified = false
            true
        } else {
            false
        }
    }

    private fun publishLocked() {
        _state.value = DownloadQueueState(
            entries = entriesMap.values.toList(),
            isPaused = paused,
            completedRevision = completedRevision,
        )
    }
}
