package com.comics8.core.download

import com.comics8.core.model.EpisodeItem
import com.comics8.core.source.WorkId
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class DownloadQueueEngineTest {
    @Test
    fun processesInOrderIncrementsRevisionAndFiresActiveIdleOnce() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val processed = mutableListOf<String>()
        val done = CompletableDeferred<Unit>()
        val activeCalls = AtomicInteger(0)
        val idleCalls = AtomicInteger(0)
        val engine = DownloadQueueEngine(
            scope = scope,
            processTask = { task, report ->
                processed += task.episode.wrId
                report(1, 2)
                report(2, 2)
                if (processed.size == 2) done.complete(Unit)
            },
            onActive = { activeCalls.incrementAndGet() },
            onIdle = { idleCalls.incrementAndGet() },
        )

        val added = engine.enqueue(listOf(task("1"), task("2")))
        assertThat(added).hasSize(2)
        withTimeout(2_000) { done.await() }
        withTimeout(2_000) {
            while (engine.state.value.hasAnyEntries) kotlinx.coroutines.yield()
        }

        assertThat(processed).containsExactly("1", "2").inOrder()
        assertThat(engine.state.value.completedRevision).isEqualTo(2L)
        assertThat(engine.state.value.hasAnyEntries).isFalse()
        assertThat(activeCalls.get()).isEqualTo(1)
        assertThat(idleCalls.get()).isEqualTo(1)
        engine.close()
        scope.cancel()
    }

    @Test
    fun deduplicatesQueuedAndDownloadingTasksAndRequeuesFailed() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val failFirst = java.util.concurrent.atomic.AtomicBoolean(true)
        val engine = DownloadQueueEngine(
            scope = scope,
            processTask = { task, _ ->
                if (task.episode.wrId == "1") {
                    started.complete(Unit)
                    gate.await()
                    if (failFirst.getAndSet(false)) {
                        error("network error")
                    }
                }
            },
        )

        assertThat(engine.enqueue(listOf(task("1"), task("1"), task("2")))).hasSize(2)
        withTimeout(2_000) { started.await() }

        // While "1" is downloading and "2" is queued, re-enqueueing must skip both.
        assertThat(engine.enqueue(listOf(task("1"), task("2")))).isEmpty()
        assertThat(engine.state.value.entries).hasSize(2)

        gate.complete(Unit)
        withTimeout(2_000) {
            while (engine.state.value.failedCount == 0 || engine.state.value.isRunning || engine.state.value.waitingCount > 0) {
                kotlinx.coroutines.yield()
            }
        }
        assertThat(engine.state.value.failedCount).isEqualTo(1)
        assertThat(engine.state.value.entryFor(WorkId("local", "toon"), "1")?.errorMessage).isEqualTo("network error")

        // Enqueueing a FAILED task re-queues it.
        val reAdded = engine.enqueue(listOf(task("1")))
        assertThat(reAdded).hasSize(1)
        withTimeout(2_000) {
            while (engine.state.value.hasAnyEntries) kotlinx.coroutines.yield()
        }
        assertThat(engine.state.value.completedRevision).isEqualTo(2L)
        engine.close()
        scope.cancel()
    }

    @Test
    fun groupsMultipleWorksAndCancelsGranularly() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val started = CompletableDeferred<Unit>()
        val block = CompletableDeferred<Unit>()
        val engine = DownloadQueueEngine(
            scope = scope,
            processTask = { task, _ ->
                if (task.toonId == "t1" && task.episode.wrId == "1") {
                    started.complete(Unit)
                    block.await()
                }
            },
        )

        engine.enqueue(
            listOf(
                task("1", toonId = "t1", title = "Work 1"),
                task("2", toonId = "t1", title = "Work 1"),
                task("1", toonId = "t2", title = "Work 2"),
                task("2", toonId = "t2", title = "Work 2"),
            ),
        )
        withTimeout(2_000) { started.await() }

        val groups = engine.state.value.workGroups()
        assertThat(groups).hasSize(2)
        assertThat(groups[0].workId).isEqualTo(WorkId("local", "t1"))
        assertThat(groups[0].activeEntry?.task?.episode?.wrId).isEqualTo("1")
        assertThat(groups[0].queuedCount).isEqualTo(1)
        assertThat(groups[1].workId).isEqualTo(WorkId("local", "t2"))
        assertThat(groups[1].queuedCount).isEqualTo(2)

        assertThat(engine.cancelEpisode(DownloadEpisodeKey("local", "t2", "1"))).isTrue()
        assertThat(engine.state.value.workGroups().first { it.workId.toonId == "t2" }.queuedCount).isEqualTo(1)

        val cancelledWork = engine.cancelWork(WorkId("local", "t1"))
        assertThat(cancelledWork).hasSize(2)

        withTimeout(2_000) {
            while (engine.state.value.hasAnyEntries) kotlinx.coroutines.yield()
        }
        assertThat(engine.state.value.completedRevision).isEqualTo(1L)
        engine.close()
        scope.cancel()
    }

    @Test
    fun pauseRevertsActiveTaskToQueuedAndResumeCompletes() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val started = CompletableDeferred<Unit>()
        val runs = AtomicInteger(0)
        val idleCalls = AtomicInteger(0)
        val engine = DownloadQueueEngine(
            scope = scope,
            processTask = { _, _ ->
                if (runs.incrementAndGet() == 1) {
                    started.complete(Unit)
                    awaitCancellation()
                }
            },
            onIdle = { idleCalls.incrementAndGet() },
        )

        engine.enqueue(listOf(task("1"), task("2")))
        withTimeout(2_000) { started.await() }

        engine.pause()
        withTimeout(2_000) {
            while (engine.state.value.isRunning) kotlinx.coroutines.yield()
        }
        assertThat(engine.state.value.isPaused).isTrue()
        assertThat(engine.state.value.waitingCount).isEqualTo(2)
        assertThat(idleCalls.get()).isEqualTo(1)

        engine.resume()
        withTimeout(2_000) {
            while (engine.state.value.hasAnyEntries) kotlinx.coroutines.yield()
        }
        assertThat(engine.state.value.isPaused).isFalse()
        assertThat(engine.state.value.completedRevision).isEqualTo(2L)
        assertThat(idleCalls.get()).isEqualTo(2)
        engine.close()
        scope.cancel()
    }

    @Test
    fun cancelAllFiresOnIdleOnlyOnceAndDropsPendingTasks() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val started = CompletableDeferred<Unit>()
        val block = CompletableDeferred<Unit>()
        val idleCalls = AtomicInteger(0)
        val ranSecond = AtomicInteger(0)
        val engine = DownloadQueueEngine(
            scope = scope,
            processTask = { task, _ ->
                if (task.episode.wrId == "1") {
                    started.complete(Unit)
                    block.await()
                } else {
                    ranSecond.incrementAndGet()
                }
            },
            onIdle = { idleCalls.incrementAndGet() },
        )

        engine.enqueue(listOf(task("1"), task("2")))
        withTimeout(2_000) { started.await() }

        engine.cancelAll()
        kotlinx.coroutines.delay(50)

        assertThat(idleCalls.get()).isEqualTo(1)
        assertThat(ranSecond.get()).isEqualTo(0)
        assertThat(engine.state.value.hasAnyEntries).isFalse()
        engine.close()
        assertThat(idleCalls.get()).isEqualTo(1)
        scope.cancel()
    }

    @Test
    fun restoreNormalizesDownloadingToQueuedAndSupportsRetryClearFailed() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val failedCallbacks = mutableListOf<Pair<String, String>>()
        val engine = DownloadQueueEngine(
            scope = scope,
            processTask = { task, _ ->
                if (task.episode.wrId == "bad") error("boom")
            },
            onTaskFailed = { task, message ->
                failedCallbacks += task.episode.wrId to message
            },
        )

        engine.restore(
            listOf(
                DownloadQueueEntry(task("bad"), DownloadItemStatus.DOWNLOADING),
                DownloadQueueEntry(task("ok"), DownloadItemStatus.QUEUED),
            ),
            startPaused = true,
        )
        assertThat(engine.state.value.isPaused).isTrue()
        assertThat(engine.state.value.entries.map { it.status })
            .containsExactly(DownloadItemStatus.QUEUED, DownloadItemStatus.QUEUED)

        engine.resume()
        withTimeout(2_000) {
            while (engine.state.value.isRunning || engine.state.value.waitingCount > 0) kotlinx.coroutines.yield()
        }
        assertThat(engine.state.value.failedCount).isEqualTo(1)
        assertThat(failedCallbacks).containsExactly("bad" to "boom")
        assertThat(engine.state.value.completedRevision).isEqualTo(1L)

        assertThat(engine.clearFailed()).hasSize(1)
        assertThat(engine.state.value.hasAnyEntries).isFalse()
        engine.close()
        scope.cancel()
    }

    private fun task(id: String, toonId: String = "toon", title: String = "Title") = DownloadTask(
        sourceId = "local",
        toonId = toonId,
        toonTitle = title,
        toonThumbUrl = "",
        toonHref = "",
        episode = EpisodeItem(wrId = id, title = id, href = id, date = "", thumbUrl = ""),
    )
}
