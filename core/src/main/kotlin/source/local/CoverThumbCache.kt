package com.comics8.core.source.local

import com.comics8.core.image.ImageCacheConfig
import com.comics8.core.source.FileRevision
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CancellationException
import java.util.concurrent.locks.ReentrantLock

data class ThumbKey(val path: String, val revision: FileRevision)

class CoverThumbCache(
    private val dir: File,
    private val encoder: ThumbEncoder,
    private val shortEdgePx: Int = ImageCacheConfig.STORAGE_THUMBNAIL_PX,
    private val quality: Int = 80,
    private val maxSizeBytes: Long = ImageCacheConfig.THUMBNAIL_DISK_CACHE_MAX_BYTES,
    private val targetSizeBytes: Long = ImageCacheConfig.THUMBNAIL_DISK_CACHE_TARGET_BYTES,
    private val evictionInterval: Int = 32,
) {
    private val locks = Array(16) { ReentrantLock() }
    private val evictionLock = Any()
    private val creationCounter = java.util.concurrent.atomic.AtomicInteger(0)
    private val sha256Digest = ThreadLocal.withInitial { MessageDigest.getInstance("SHA-256") }
    private val failures = ConcurrentHashMap<String, Long>()

    init {
        require(maxSizeBytes > 0L) { "maxSizeBytes must be positive" }
        require(targetSizeBytes in 0..maxSizeBytes) { "targetSizeBytes must not exceed maxSizeBytes" }
        require(evictionInterval > 0) { "evictionInterval must be positive" }
    }

    fun clearFailures() {
        failures.clear()
    }

    fun fileFor(key: ThumbKey, requestedShortEdgePx: Int = shortEdgePx): File =
        File(dir, "${hash(key, requestedShortEdgePx)}.webp")

    fun getOrCreate(key: ThumbKey, decodeFull: () -> ByteArray): File =
        getOrCreate(key, shortEdgePx, forceRetry = false, decodeFull)

    fun getOrCreate(
        key: ThumbKey,
        requestedShortEdgePx: Int,
        forceRetry: Boolean = false,
        decodeFull: () -> ByteArray,
    ): File {
        val size = requestedShortEdgePx.coerceIn(64, 1024)
        val dest = fileFor(key, size)
        val lock = locks[(dest.name.hashCode() and Int.MAX_VALUE) % locks.size]
        lock.lockInterruptibly()
        try {
            return getOrCreateLocked(dest, size, forceRetry, decodeFull)
        } finally {
            lock.unlock()
        }
    }

    private fun getOrCreateLocked(
        dest: File,
        size: Int,
        forceRetry: Boolean,
        decodeFull: () -> ByteArray,
    ): File {
        val part = File(dir, "${dest.name}.part")
        if (!forceRetry && dest.isFile && dest.length() > 0L) {
            dest.setLastModified(System.currentTimeMillis())
            return dest
        }
        if (forceRetry) {
            failures.remove(dest.name)
        } else {
            val retryAt = failures[dest.name]
            if (retryAt != null && System.currentTimeMillis() < retryAt) {
                error("thumbnail generation recently failed")
            }
            if (retryAt != null) failures.remove(dest.name, retryAt)
        }
        dir.mkdirs()
        try {
            val encoded = encoder.webp(decodeFull(), size, quality)
            require(encoded.isNotEmpty()) { "webp encode failed" }
            part.writeBytes(encoded)
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true)
                part.delete()
            }
            failures.remove(dest.name)
            if (creationCounter.incrementAndGet() % evictionInterval == 0) {
                synchronized(evictionLock) { evictIfNeeded(dest) }
            }
            return dest
        } catch (e: Exception) {
            part.delete()
            if (!e.isCancellation()) {
                failures[dest.name] = System.currentTimeMillis() + FAILURE_TTL_MS
            }
            throw e
        }
    }

    fun trim() = synchronized(evictionLock) { evictIfNeeded(null) }

    private fun evictIfNeeded(keep: File?) {
        val allFiles = dir.listFiles()?.filter(File::isFile) ?: return
        allFiles.filter { it.extension == "jpg" || it.extension == "part" }.forEach(File::delete)
        val files = allFiles.filter { it.extension == "webp" }
        var total = files.sumOf(File::length)
        if (total <= maxSizeBytes) return
        val keepPath = keep?.absolutePath
        for (file in files.filter { it.absolutePath != keepPath }.sortedBy(File::lastModified)) {
            if (total <= targetSizeBytes) break
            val length = file.length()
            if (file.delete()) total -= length
        }
    }

    private fun hash(key: ThumbKey, requestedShortEdgePx: Int): String {
        val raw = "${key.path}|${key.revision.sizeBytes}|${key.revision.modifiedAtEpochMs}|" +
            "${key.revision.entityTag.orEmpty()}|short|$requestedShortEdgePx"
        val md = sha256Digest.get()
        md.reset()
        val digest = md.digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { b -> "%02x".format(b.toInt() and 0xFF) }
    }

    companion object {
        private const val FAILURE_TTL_MS = 30L * 1000L
    }
}

private fun Throwable.isCancellation(): Boolean {
    if (this is InterruptedException || this is CancellationException || Thread.currentThread().isInterrupted) {
        return true
    }
    var current = cause
    var depth = 0
    while (current != null && current !== this && depth++ < 16) {
        if (current is InterruptedException || current is CancellationException) return true
        current = current.cause
    }
    return false
}
