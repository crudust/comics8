package com.comics8.core.download

import com.comics8.core.model.EpisodeItem
import com.comics8.core.source.WorkId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DownloadTask(
    val sourceId: String,
    val toonId: String,
    val toonTitle: String,
    val toonThumbUrl: String,
    val toonHref: String,
    val episode: EpisodeItem,
) {
    fun workId(): WorkId = WorkId(sourceId, toonId)
}

data class DownloadProgressState(
    val isRunning: Boolean = false,
    val currentTask: DownloadTask? = null,
    val currentImage: Int = 0,
    val totalImages: Int = 0,
    val queueSize: Int = 0,
    val activeToonTitle: String = "",
)

/** Serial, lifecycle-bound queue shared by Android and Desktop download managers. */
class DownloadQueueEngine(
    scope: CoroutineScope,
    private val processTask: suspend (DownloadTask, (Int, Int) -> Unit) -> Unit,
    private val onIdle: () -> Unit = {},
) {
    private data class QueuedTask(
        val task: DownloadTask,
        val generation: Long,
    )

    private val channel = Channel<QueuedTask>(Channel.UNLIMITED)
    private val queueLock = Any()
    private var waitingCount = 0
    private var inFlight = false
    private var cancelGeneration = 0L
    private var closed = false
    private var currentJob: Job? = null

    private val _progress = MutableStateFlow(DownloadProgressState())
    val progress: StateFlow<DownloadProgressState> = _progress.asStateFlow()

    private val worker = scope.launch {
        for (entry in channel) {
            val remaining = synchronized(queueLock) {
                if (entry.generation != cancelGeneration) {
                    return@synchronized -1
                }
                if (waitingCount > 0) waitingCount--
                inFlight = true
                waitingCount
            }
            if (remaining < 0) continue

            val task = entry.task
            val taskGen = entry.generation
            _progress.update {
                it.copy(
                    isRunning = true,
                    currentTask = task,
                    currentImage = 0,
                    totalImages = 0,
                    queueSize = remaining,
                    activeToonTitle = task.toonTitle,
                )
            }

            val job = launch {
                try {
                    processTask(task) { completed, total ->
                        val currentWaiting = synchronized(queueLock) {
                            if (cancelGeneration != taskGen) -1 else waitingCount
                        }
                        if (currentWaiting >= 0) {
                            _progress.update {
                                it.copy(
                                    currentImage = completed,
                                    totalImages = total,
                                    queueSize = currentWaiting,
                                )
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Isolate task failures so subsequent queued downloads still run.
                }
            }

            val cancelledBeforeRegister = synchronized(queueLock) {
                if (cancelGeneration != taskGen) {
                    true
                } else {
                    currentJob = job
                    false
                }
            }
            if (cancelledBeforeRegister) {
                job.cancel()
            }

            try {
                job.join()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                val shouldNotifyIdle = synchronized(queueLock) {
                    if (currentJob === job) currentJob = null
                    val idle = inFlight && cancelGeneration == taskGen && waitingCount == 0
                    if (idle) inFlight = false
                    idle
                }
                if (shouldNotifyIdle) {
                    _progress.value = DownloadProgressState()
                    onIdle()
                }
            }
        }
    }

    fun enqueue(tasks: Collection<DownloadTask>) {
        if (tasks.isEmpty()) return
        val nextQueueSize = synchronized(queueLock) {
            check(!closed) { "Download queue is closed" }
            val gen = cancelGeneration
            tasks.forEach { task ->
                check(channel.trySend(QueuedTask(task, gen)).isSuccess) { "Download queue is closed" }
            }
            waitingCount += tasks.size
            waitingCount
        }
        _progress.update { it.copy(queueSize = nextQueueSize) }
    }

    fun cancelAll() {
        val shouldNotifyIdle = synchronized(queueLock) {
            cancelGeneration++
            while (channel.tryReceive().isSuccess) {
                // drain pending tasks
            }
            val hadWork = inFlight || waitingCount > 0 || _progress.value.isRunning || _progress.value.queueSize > 0
            waitingCount = 0
            inFlight = false
            val job = currentJob
            currentJob = null
            job?.cancel()
            hadWork
        }
        _progress.value = DownloadProgressState()
        if (shouldNotifyIdle) {
            onIdle()
        }
    }

    fun close() {
        synchronized(queueLock) {
            closed = true
        }
        cancelAll()
        channel.close()
        worker.cancel()
    }
}
