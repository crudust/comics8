package com.comics8.core.download

import com.comics8.core.model.EpisodeItem
import com.comics8.core.source.WorkId

data class DownloadEpisodeKey(
    val sourceId: String,
    val toonId: String,
    val wrId: String,
) {
    fun workId(): WorkId = WorkId(sourceId, toonId)
    fun storageKey(): String = "${workId().storageKey()}|$wrId"
}

data class DownloadTask(
    val sourceId: String,
    val toonId: String,
    val toonTitle: String,
    val toonThumbUrl: String,
    val toonHref: String,
    val episode: EpisodeItem,
) {
    val key: DownloadEpisodeKey get() = DownloadEpisodeKey(sourceId, toonId, episode.wrId)
    fun workId(): WorkId = WorkId(sourceId, toonId)
}

enum class DownloadItemStatus {
    QUEUED,
    DOWNLOADING,
    FAILED,
}

data class DownloadQueueEntry(
    val task: DownloadTask,
    val status: DownloadItemStatus,
    val currentImage: Int = 0,
    val totalImages: Int = 0,
    val errorMessage: String? = null,
    val createdAt: Long = 0L,
) {
    val key: DownloadEpisodeKey get() = task.key
    val workId: WorkId get() = task.workId()
}

data class DownloadWorkGroup(
    val workId: WorkId,
    val toonTitle: String,
    val toonThumbUrl: String,
    val toonHref: String,
    val entries: List<DownloadQueueEntry>,
) {
    val activeEntry: DownloadQueueEntry? get() = entries.firstOrNull { it.status == DownloadItemStatus.DOWNLOADING }
    val queuedCount: Int get() = entries.count { it.status == DownloadItemStatus.QUEUED }
    val failedCount: Int get() = entries.count { it.status == DownloadItemStatus.FAILED }
    val pendingCount: Int get() = entries.count { it.status == DownloadItemStatus.QUEUED || it.status == DownloadItemStatus.DOWNLOADING }
    val hasActiveOrQueued: Boolean get() = pendingCount > 0
}

data class DownloadQueueState(
    val entries: List<DownloadQueueEntry> = emptyList(),
    val isPaused: Boolean = false,
    val completedRevision: Long = 0L,
) {
    val currentEntry: DownloadQueueEntry? get() = entries.firstOrNull { it.status == DownloadItemStatus.DOWNLOADING }
    val isRunning: Boolean get() = currentEntry != null
    val waitingCount: Int get() = entries.count { it.status == DownloadItemStatus.QUEUED }
    val pendingCount: Int get() = entries.count { it.status == DownloadItemStatus.QUEUED || it.status == DownloadItemStatus.DOWNLOADING }
    val failedCount: Int get() = entries.count { it.status == DownloadItemStatus.FAILED }
    val hasActiveOrQueued: Boolean get() = pendingCount > 0
    val hasAnyEntries: Boolean get() = entries.isNotEmpty()

    fun entryFor(workId: WorkId, wrId: String): DownloadQueueEntry? {
        val key = DownloadEpisodeKey(workId.sourceId, workId.toonId, wrId)
        return entries.firstOrNull { it.key == key }
    }

    fun workGroups(sourceId: String? = null): List<DownloadWorkGroup> {
        val filtered = if (sourceId == null) entries else entries.filter { it.workId.sourceId == sourceId }
        if (filtered.isEmpty()) return emptyList()
        val grouped = linkedMapOf<WorkId, MutableList<DownloadQueueEntry>>()
        for (entry in filtered) {
            grouped.getOrPut(entry.workId) { mutableListOf() }.add(entry)
        }
        val groups = grouped.map { (workId, workEntries) ->
            val first = workEntries.first().task
            DownloadWorkGroup(
                workId = workId,
                toonTitle = first.toonTitle,
                toonThumbUrl = first.toonThumbUrl,
                toonHref = first.toonHref,
                entries = workEntries,
            )
        }
        return groups.sortedBy { group ->
            when {
                group.activeEntry != null -> 0
                group.queuedCount > 0 -> 1
                else -> 2
            }
        }
    }
}

data class DownloadEnqueueResult(
    val enqueuedCount: Int,
    val skippedAlreadyDownloaded: Int,
    val skippedAlreadyQueued: Int,
)
