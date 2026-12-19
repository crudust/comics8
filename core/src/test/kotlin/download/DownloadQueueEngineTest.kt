package com.comics8.core.download

import com.comics8.core.model.EpisodeItem
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

import java.util.concurrent.atomic.AtomicInteger

class DownloadQueueEngineTest {
    @Test
    fun processesInOrderAndReturnsToIdle() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val processed = mutableListOf<String>()
        val done = CompletableDeferred<Unit>()
        val idleCalls = AtomicInteger(0)
        val engine = DownloadQueueEngine(
            scope = scope,
            processTask = { task, report ->
                processed += task.episode.wrId
                report(1, 1)
                if (processed.size == 2) done.complete(Unit)
            },
            onIdle = { idleCalls.incrementAndGet() },
        )

        engine.enqueue(listOf(task("1"), task("2")))
        withTimeout(2_000) { done.await() }
        withTimeout(2_000) {
            while (engine.progress.value.isRunning) kotlinx.coroutines.yield()
        }

        assertThat(processed).containsExactly("1", "2").inOrder()
        assertThat(engine.progress.value).isEqualTo(DownloadProgressState())
        assertThat(idleCalls.get()).isEqualTo(1)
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
        assertThat(engine.progress.value).isEqualTo(DownloadProgressState())
        engine.close()
        assertThat(idleCalls.get()).isEqualTo(1)
        scope.cancel()
    }

    @Test
    fun uncaughtTaskExceptionDoesNotKillWorkerLoop() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val secondDone = CompletableDeferred<Unit>()
        val idleCalls = AtomicInteger(0)
        val engine = DownloadQueueEngine(
            scope = scope,
            processTask = { task, _ ->
                if (task.episode.wrId == "fail") {
                    error("boom")
                }
                secondDone.complete(Unit)
            },
            onIdle = { idleCalls.incrementAndGet() },
        )

        engine.enqueue(listOf(task("fail"), task("ok")))
        withTimeout(2_000) { secondDone.await() }
        withTimeout(2_000) {
            while (engine.progress.value.isRunning) kotlinx.coroutines.yield()
        }

        assertThat(idleCalls.get()).isEqualTo(1)
        assertThat(engine.progress.value).isEqualTo(DownloadProgressState())
        engine.close()
        scope.cancel()
    }

    private fun task(id: String) = DownloadTask(
        sourceId = "local",
        toonId = "toon",
        toonTitle = "Title",
        toonThumbUrl = "",
        toonHref = "",
        episode = EpisodeItem(wrId = id, title = id, href = id, date = "", thumbUrl = ""),
    )
}
