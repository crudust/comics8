package com.comics8.desktop.ui.util

import coil3.annotation.ExperimentalCoilApi
import coil3.memory.MemoryCache

/**
 * Wraps Coil's [MemoryCache] to accumulate evicted image byte sizes and trigger native memory
 * reclamation once [reclaimThresholdBytes] has been evicted.
 *
 * Never closes evicted Skia bitmaps directly because active Compose painters may still be drawing
 * an evicted frame; instead, reclamation relies on GC + Skiko's `Cleaner`.
 */
internal class ReclaimingMemoryCache(
    private val delegate: MemoryCache,
    private val reclaimThresholdBytes: Long,
    private val onReclaimThresholdReached: () -> Unit,
) : MemoryCache {
    private val lock = Any()
    private var evictedSinceReclaim: Long = 0L

    override val size: Long
        get() = synchronized(lock) { delegate.size }

    override var maxSize: Long
        get() = synchronized(lock) { delegate.maxSize }
        set(value) {
            val shouldReclaim = synchronized(lock) {
                val before = delegate.size
                delegate.maxSize = value
                val after = delegate.size
                accumulateEvictionLocked((before - after).coerceAtLeast(0L))
            }
            if (shouldReclaim) onReclaimThresholdReached()
        }

    @OptIn(ExperimentalCoilApi::class)
    override val initialMaxSize: Long
        get() = delegate.initialMaxSize

    override val keys: Set<MemoryCache.Key>
        get() = synchronized(lock) { delegate.keys }

    override fun get(key: MemoryCache.Key): MemoryCache.Value? =
        synchronized(lock) { delegate[key] }

    override fun set(key: MemoryCache.Key, value: MemoryCache.Value) {
        val shouldReclaim = synchronized(lock) {
            val before = delegate.size
            delegate[key] = value
            val after = delegate.size
            val evicted = (before + value.image.size - after).coerceAtLeast(0L)
            accumulateEvictionLocked(evicted)
        }
        if (shouldReclaim) onReclaimThresholdReached()
    }

    override fun remove(key: MemoryCache.Key): Boolean {
        var removed = false
        val shouldReclaim = synchronized(lock) {
            val before = delegate.size
            removed = delegate.remove(key)
            val after = delegate.size
            accumulateEvictionLocked((before - after).coerceAtLeast(0L))
        }
        if (shouldReclaim) onReclaimThresholdReached()
        return removed
    }

    override fun trimToSize(size: Long) {
        synchronized(lock) {
            delegate.trimToSize(size)
            evictedSinceReclaim = 0L
        }
    }

    override fun clear() {
        synchronized(lock) {
            delegate.clear()
            evictedSinceReclaim = 0L
        }
    }

    private fun accumulateEvictionLocked(evictedBytes: Long): Boolean {
        if (reclaimThresholdBytes <= 0L || evictedBytes <= 0L) return false
        evictedSinceReclaim += evictedBytes
        if (evictedSinceReclaim >= reclaimThresholdBytes) {
            evictedSinceReclaim = 0L
            return true
        }
        return false
    }
}
