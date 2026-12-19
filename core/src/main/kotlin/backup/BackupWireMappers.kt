package com.comics8.core.backup

import com.comics8.core.storage.FavoriteRecord
import com.comics8.core.storage.ReadEpisodeRecord
import com.comics8.core.storage.ReadHistoryRecord
import com.comics8.core.storage.ReaderSettingRecord

fun FavoriteRecord.toBackupWire(): BackupFavoriteWire = BackupFavoriteWire(
    sourceId = sourceId,
    id = id,
    title = title,
    thumbUrl = thumbUrl,
    href = href,
    genre = genre,
    updatedAt = updatedAt,
    savedAt = savedAt,
)

fun ReadHistoryRecord.toBackupWire(): BackupHistoryWire = BackupHistoryWire(
    sourceId = sourceId,
    toonId = toonId,
    toonTitle = toonTitle,
    toonThumbUrl = toonThumbUrl,
    toonHref = toonHref,
    lastWrId = lastWrId,
    lastEpisodeTitle = lastEpisodeTitle,
    lastEpisodeHref = lastEpisodeHref,
    lastReadOrder = lastReadOrder,
    totalEpisodes = totalEpisodes,
    lastReadAt = lastReadAt,
    nextWrId = nextWrId,
    nextEpisodeTitle = nextEpisodeTitle,
    nextEpisodeHref = nextEpisodeHref,
    hasNew = hasNew,
)

fun ReadEpisodeRecord.toBackupWire(): BackupEpisodeWire = BackupEpisodeWire(
    sourceId = sourceId,
    toonId = toonId,
    wrId = wrId,
    readAt = readAt,
    lastPage = lastPage,
)

fun ReaderSettingRecord.toBackupWire(): BackupReaderSettingWire = BackupReaderSettingWire(
    sourceId = sourceId,
    toonId = toonId,
    viewMode = viewMode,
    readDirection = readDirection,
    splitMode = splitMode,
    updatedAt = updatedAt,
)

fun BackupFavoriteWire.toRecord(allowLocal: Boolean): FavoriteRecord? {
    val workId = BackupWireCodec.workId(sourceId, id, toonId, preferId = true, allowLocal = allowLocal)
        ?: return null
    return FavoriteRecord(
        sourceId = workId.sourceId,
        id = workId.toonId,
        title = title.orEmpty(),
        thumbUrl = thumbUrl,
        href = href,
        genre = genre,
        updatedAt = updatedAt,
        savedAt = savedAt,
    )
}

fun BackupHistoryWire.toRecord(allowLocal: Boolean): ReadHistoryRecord? {
    val workId = BackupWireCodec.workId(sourceId, id, toonId, preferId = false, allowLocal = allowLocal)
        ?: return null
    val resolvedLastWrId = lastWrId?.takeIf { it.isNotBlank() } ?: return null
    return ReadHistoryRecord(
        sourceId = workId.sourceId,
        toonId = workId.toonId,
        toonTitle = toonTitle.orEmpty(),
        toonThumbUrl = toonThumbUrl,
        toonHref = toonHref,
        lastWrId = resolvedLastWrId,
        lastEpisodeTitle = lastEpisodeTitle.orEmpty(),
        lastEpisodeHref = lastEpisodeHref,
        lastReadOrder = lastReadOrder,
        totalEpisodes = totalEpisodes,
        lastReadAt = lastReadAt,
        nextWrId = nextWrId?.ifBlank { null },
        nextEpisodeTitle = nextEpisodeTitle?.ifBlank { null },
        nextEpisodeHref = nextEpisodeHref?.ifBlank { null },
        hasNew = hasNew,
    )
}

fun BackupEpisodeWire.toRecord(allowLocal: Boolean): ReadEpisodeRecord? {
    val workId = BackupWireCodec.workId(sourceId, id, toonId, preferId = false, allowLocal = allowLocal)
        ?: return null
    val resolvedWrId = wrId?.takeIf { it.isNotBlank() } ?: return null
    return ReadEpisodeRecord(
        sourceId = workId.sourceId,
        toonId = workId.toonId,
        wrId = resolvedWrId,
        readAt = readAt,
        lastPage = lastPage,
    )
}

fun BackupReaderSettingWire.toRecord(allowLocal: Boolean): ReaderSettingRecord? {
    val workId = BackupWireCodec.workId(sourceId, id, toonId, preferId = false, allowLocal = allowLocal)
        ?: return null
    return ReaderSettingRecord(
        sourceId = workId.sourceId,
        toonId = workId.toonId,
        viewMode = viewMode,
        readDirection = readDirection,
        splitMode = splitMode,
        updatedAt = updatedAt,
    )
}
