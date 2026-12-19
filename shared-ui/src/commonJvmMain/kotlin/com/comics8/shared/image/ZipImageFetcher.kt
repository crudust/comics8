package com.comics8.shared.image

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.comics8.core.source.local.ComicArchive
import com.comics8.core.source.local.ZipImageUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import okio.Buffer
import okio.FileSystem
import okio.source
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

class ZipImageFetcher(
    private val url: String,
    private val archivePool: ArchivePool = sharedArchivePool,
) : Fetcher {
    override suspend fun fetch(): SourceFetchResult {
        currentCoroutineContext().ensureActive()
        val ref = ZipImageUri.parse(url) ?: error("invalid zip image uri")
        return runInterruptible(Dispatchers.IO) {
            val buffer = Buffer()
            archivePool.withArchive(ref.zip) { archive ->
                archive.open(ref.entry).use { input ->
                    input.source().use { buffer.writeAll(it) }
                }
            }
            SourceFetchResult(
                source = ImageSource(buffer, FileSystem.SYSTEM),
                mimeType = mimeType(ref.entry),
                dataSource = DataSource.DISK,
            )
        }
    }

    class Factory(
        private val archivePool: ArchivePool = sharedArchivePool,
    ) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val url = data.toString()
            if (!url.startsWith("${ZipImageUri.SCHEME}:", ignoreCase = true)) return null
            if (ZipImageUri.parse(url) == null) return null
            return ZipImageFetcher(url, archivePool)
        }
    }

    /**
     * Bounded, reference-counted LRU cache of open [ComicArchive] handles so sequential comic
     * page/tile loads reuse parsed ZIP central directories and RAR entry tables instead of
     * reopening the archive (or spawning `bsdtar -tf`) on every page.
     */
    class ArchivePool(
        private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
        private val idleTtlMs: Long = DEFAULT_IDLE_TTL_MS,
    ) {
        private data class ArchiveKey(
            val path: String,
            val lastModified: Long,
            val length: Long,
        )

        private class Entry(
            val key: ArchiveKey,
            val archive: ComicArchive,
            var refCount: Int = 1,
            var evicted: Boolean = false,
            var lastUsedAtNanos: Long = System.nanoTime(),
        )

        private val lock = Any()
        private val entries = LinkedHashMap<ArchiveKey, Entry>(maxEntries * 2, 0.75f, true)
        private val openLocks = Array(4) { ReentrantLock() }
        private var scheduledExpiry: ScheduledFuture<*>? = null

        fun <T> withArchive(file: File, block: (ComicArchive) -> T): T {
            val canonicalPath = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
            val key = ArchiveKey(
                path = canonicalPath,
                lastModified = file.lastModified(),
                length = file.length(),
            )
            acquireIfPresent(key)?.let { entry ->
                return try {
                    block(entry.archive)
                } finally {
                    release(entry)
                }
            }

            val stripeLock = openLocks[(key.hashCode() and Int.MAX_VALUE) % openLocks.size]
            stripeLock.lockInterruptibly()
            val entry = try {
                acquireIfPresent(key) ?: run {
                    val archive = ComicArchive.open(file)
                    insertAndAcquire(key, archive)
                }
            } finally {
                stripeLock.unlock()
            }
            return try {
                block(entry.archive)
            } finally {
                release(entry)
            }
        }

        fun clear() {
            val toClose = ArrayList<ComicArchive>()
            synchronized(lock) {
                scheduledExpiry?.cancel(false)
                scheduledExpiry = null
                for (entry in entries.values) {
                    entry.evicted = true
                    if (entry.refCount == 0) {
                        toClose += entry.archive
                    }
                }
                entries.clear()
            }
            toClose.forEach { runCatching { it.close() } }
        }

        private fun acquireIfPresent(key: ArchiveKey): Entry? {
            val toClose = ArrayList<ComicArchive>()
            val result = synchronized(lock) {
                val now = System.nanoTime()
                collectExpiredLocked(now, toClose)
                val entry = entries[key]
                if (entry != null) {
                    entry.refCount++
                    entry.lastUsedAtNanos = now
                    scheduleExpiryLocked(idleTtlMs)
                }
                entry
            }
            toClose.forEach { runCatching { it.close() } }
            return result
        }

        private fun insertAndAcquire(key: ArchiveKey, archive: ComicArchive): Entry {
            val toClose = ArrayList<ComicArchive>()
            val entry = synchronized(lock) {
                val now = System.nanoTime()
                collectExpiredLocked(now, toClose)
                entries.remove(key)?.let { previous ->
                    previous.evicted = true
                    if (previous.refCount == 0) toClose += previous.archive
                }
                while (entries.size >= maxEntries) {
                    val oldestKey = entries.entries.first().key
                    val removed = entries.remove(oldestKey) ?: break
                    removed.evicted = true
                    if (removed.refCount == 0) toClose += removed.archive
                }
                val created = Entry(key = key, archive = archive, refCount = 1, lastUsedAtNanos = now)
                entries[key] = created
                scheduleExpiryLocked(idleTtlMs)
                created
            }
            toClose.forEach { runCatching { it.close() } }
            return entry
        }

        private fun release(entry: Entry) {
            val shouldClose = synchronized(lock) {
                entry.refCount = (entry.refCount - 1).coerceAtLeast(0)
                entry.lastUsedAtNanos = System.nanoTime()
                if (entry.evicted && entry.refCount == 0) {
                    true
                } else {
                    if (entries.isNotEmpty()) {
                        scheduleExpiryLocked(idleTtlMs)
                    }
                    false
                }
            }
            if (shouldClose) {
                runCatching { entry.archive.close() }
            }
        }

        private fun evictExpired() {
            val toClose = ArrayList<ComicArchive>()
            synchronized(lock) {
                val now = System.nanoTime()
                collectExpiredLocked(now, toClose)
                if (entries.isNotEmpty()) {
                    val ttlNanos = TimeUnit.MILLISECONDS.toNanos(idleTtlMs)
                    val nextDelayMs = entries.values.minOf { entry ->
                        val remainingNanos = (entry.lastUsedAtNanos + ttlNanos) - now
                        TimeUnit.NANOSECONDS.toMillis(remainingNanos).coerceAtLeast(100L)
                    }
                    scheduleExpiryLocked(nextDelayMs)
                } else {
                    scheduledExpiry = null
                }
            }
            toClose.forEach { runCatching { it.close() } }
        }

        private fun collectExpiredLocked(now: Long, toClose: MutableList<ComicArchive>) {
            val ttlNanos = TimeUnit.MILLISECONDS.toNanos(idleTtlMs)
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next().value
                if (entry.refCount == 0 && (now - entry.lastUsedAtNanos) >= ttlNanos) {
                    iterator.remove()
                    entry.evicted = true
                    toClose += entry.archive
                }
            }
        }

        private fun scheduleExpiryLocked(delayMs: Long) {
            scheduledExpiry?.cancel(false)
            scheduledExpiry = expiryScheduler.schedule(::evictExpired, delayMs, TimeUnit.MILLISECONDS)
        }

        private companion object {
            const val DEFAULT_MAX_ENTRIES = 4
            const val DEFAULT_IDLE_TTL_MS = 15_000L
        }
    }

    companion object {
        private val expiryScheduler by lazy {
            Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "comics8-zip-archive-pool-ttl").apply { isDaemon = true }
            }
        }

        private val sharedArchivePool = ArchivePool()

        fun clearCache() {
            sharedArchivePool.clear()
        }

        fun mimeType(entry: String): String? =
            when (entry.substringAfterLast('.', "").lowercase()) {
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "avif" -> "image/avif"
                else -> null
            }
    }
}
