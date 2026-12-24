package com.comics8.shared.ui.series

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.comics8.core.app.AppUiState
import com.comics8.core.app.SharedAppController
import com.comics8.core.download.DownloadItemStatus
import com.comics8.core.download.DownloadQueueEntry
import com.comics8.core.download.DownloadWorkGroup
import com.comics8.core.model.EpisodeItem
import com.comics8.core.model.UpdateDates
import com.comics8.shared.ui.ComicImage
import com.comics8.shared.ui.LocalPlatformUiBridge
import com.comics8.shared.ui.components.AppBadge
import com.comics8.shared.ui.components.AppBadgeTone
import com.comics8.shared.ui.components.AppButtonVariant
import com.comics8.shared.ui.components.AppCard
import com.comics8.shared.ui.components.AppCompactButton
import com.comics8.shared.ui.components.AppDestructiveButton
import com.comics8.shared.ui.components.AppDialog
import com.comics8.shared.ui.components.AppSecondaryButton
import com.comics8.shared.ui.components.ErrorPane
import com.comics8.shared.ui.components.LoadingPane
import com.comics8.shared.ui.components.PageBar
import com.comics8.shared.ui.icons.Download
import com.comics8.shared.ui.icons.DownloadDone
import com.comics8.shared.ui.icons.ErrorOutline
import com.comics8.shared.ui.icons.Pause
import com.comics8.shared.ui.icons.Schedule
import com.comics8.shared.ui.theme.AppTheme
import com.comics8.shared.ui.theme.LocalStrings
import kotlinx.coroutines.launch

@Composable
fun SeriesPane(
    state: AppUiState,
    controller: SharedAppController,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val strings = LocalStrings.current
    val bridge = LocalPlatformUiBridge.current
    val uiScope = rememberCoroutineScope()
    val series = state.series
    if (series == null) {
        ErrorPane(
            message = strings.errorNoSeriesInfo,
            actionLabel = strings.navBackToList,
            onRetry = controller::closeSeries,
            modifier = modifier,
        )
        return
    }

    var lastSeenTrigger by remember { mutableIntStateOf(state.scrollToTopTrigger) }
    LaunchedEffect(state.scrollToTopTrigger) {
        if (state.scrollToTopTrigger > lastSeenTrigger) {
            lastSeenTrigger = state.scrollToTopTrigger
            listState.scrollToItem(0)
        }
    }

    var deleteTarget by remember(series.workId()) { mutableStateOf<EpisodeItem?>(null) }

    val seriesWorkId = series.workId()
    val distinctEpisodes = remember(state.episodes) { state.episodes.distinctBy { it.wrId } }
    val queueByWrId = remember(state.downloadQueue.entries, seriesWorkId) {
        state.downloadQueue.entries
            .filter { it.workId == seriesWorkId }
            .associateBy { it.task.episode.wrId }
    }
    val seriesQueueGroup = remember(state.downloadQueue.entries, seriesWorkId) {
        state.downloadQueue.workGroups().firstOrNull { it.workId == seriesWorkId }
    }
    val episodeErr = state.episodeError
    Box(modifier = modifier.fillMaxSize()) {
        when {
            state.episodeLoading && state.episodes.isEmpty() -> {
                LoadingPane(modifier = Modifier.fillMaxSize())
            }
            episodeErr != null && state.episodes.isEmpty() -> {
                ErrorPane(
                    message = episodeErr,
                    onRetry = { controller.refresh() },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            else -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (seriesQueueGroup != null) {
                        SeriesDownloadStatusStrip(
                            group = seriesQueueGroup,
                            isPaused = state.downloadQueue.isPaused,
                            onPause = controller::pauseDownloads,
                            onResume = controller::resumeDownloads,
                            onRetry = { controller.retryDownloadWork(seriesWorkId) },
                            onViewQueue = controller::openDownloads,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = if (state.viewportWidthDp >= 720) 16.dp else 12.dp,
                                    vertical = 6.dp,
                                ),
                        )
                    }

                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            horizontal = if (state.viewportWidthDp >= 720) 16.dp else 12.dp,
                            vertical = if (state.viewportWidthDp >= 720) 16.dp else 8.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        items(distinctEpisodes, key = { it.wrId }) { ep ->
                            val queueEntry = queueByWrId[ep.wrId]
                            val isDownloaded = ep.wrId in state.downloadedWrIds
                            EpisodeCard(
                                episode = ep,
                                highlighted = ep.wrId == state.highlightedEpisodeId,
                                isDownloaded = isDownloaded,
                                queueEntry = queueEntry,
                                isQueuePaused = state.downloadQueue.isPaused,
                                refreshEpoch = state.refreshEpoch,
                                onClick = { controller.openEpisode(ep) },
                                onDownloadAction = if (state.writesDownloads) {
                                    {
                                        when {
                                            queueEntry?.status == DownloadItemStatus.DOWNLOADING ||
                                                queueEntry?.status == DownloadItemStatus.QUEUED -> {
                                                controller.cancelDownloadEpisode(queueEntry.key)
                                            }
                                            queueEntry?.status == DownloadItemStatus.FAILED -> {
                                                controller.retryDownloadEpisode(queueEntry.key)
                                            }
                                            isDownloaded -> {
                                                deleteTarget = ep
                                            }
                                            else -> {
                                                controller.startDownloadEpisode(ep)
                                            }
                                        }
                                    }
                                } else {
                                    null
                                },
                                onPickArtist = if (ep.artistChoices.size >= 2) {
                                    {
                                        controller.openArtistPicker(
                                            series.copy(artistChoices = ep.artistChoices),
                                            entryEpisodeId = ep.wrId,
                                        )
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }

                    if (state.episodeLastPage > 1) {
                        PageBar(
                            page = state.episodePage,
                            lastPage = state.episodeLastPage,
                            onPrev = controller::prevEpisodePage,
                            onNext = controller::nextEpisodePage,
                            onJump = { controller.togglePageJump(true) },
                            enabled = !state.episodeLoading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppTheme.colors.cardSurfaceMuted)
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }

    val target = deleteTarget
    if (target != null) {
        AppDialog(
            onDismissRequest = { deleteTarget = null },
            title = strings.titleDeleteEpisodeDownload,
            confirmButton = {
                AppDestructiveButton(
                    onClick = {
                        deleteTarget = null
                        controller.deleteEpisodeDownload(seriesWorkId, target.wrId)
                        uiScope.launch { bridge.showToast(strings.toastEpisodeDownloadDeleted) }
                    },
                ) {
                    Text(strings.actionDelete, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                AppSecondaryButton(onClick = { deleteTarget = null }) {
                    Text(strings.actionCancel)
                }
            },
        ) {
            Text(
                text = strings.confirmDeleteEpisodeDownload(target.title),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SeriesDownloadStatusStrip(
    group: DownloadWorkGroup,
    isPaused: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onViewQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val active = group.activeEntry
    val statusText = when {
        active != null -> {
            val remaining = group.queuedCount
            val progress = if (active.totalImages > 0) {
                strings.downloadImagesShort(active.currentImage, active.totalImages)
            } else {
                strings.downloadPreparingShort
            }
            "${active.task.episode.title} · $progress" +
                if (remaining > 0) " (${strings.downloadWorkStatusQueued(remaining)})" else ""
        }
        isPaused && group.queuedCount > 0 -> strings.downloadWorkStatusPaused(group.queuedCount)
        group.queuedCount > 0 -> strings.downloadWorkStatusQueued(group.queuedCount)
        else -> strings.downloadWorkStatusFailed(group.failedCount)
    }

    AppCard(
        containerColor = if (group.failedCount > 0 && !group.hasActiveOrQueued) {
            AppTheme.colors.dangerSurface
        } else {
            AppTheme.colors.infoSurface
        },
        borderColor = if (group.failedCount > 0 && !group.hasActiveOrQueued) {
            AppTheme.colors.dangerBorder
        } else {
            AppTheme.colors.infoBorder
        },
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                when {
                    group.failedCount > 0 && !group.hasActiveOrQueued -> {
                        IconButton(onClick = onRetry, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = strings.actionRetry,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    isPaused && group.queuedCount > 0 -> {
                        IconButton(onClick = onResume, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = strings.actionResumeDownload,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    active != null -> {
                        IconButton(onClick = onPause, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Filled.Pause,
                                contentDescription = strings.actionPause,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
                AppCompactButton(
                    onClick = onViewQueue,
                    label = strings.actionViewQueue,
                    variant = AppButtonVariant.SECONDARY,
                )
            }
            if (active != null) {
                if (active.totalImages > 0) {
                    LinearProgressIndicator(
                        progress = { (active.currentImage.toFloat() / active.totalImages.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
fun EpisodeCard(
    episode: EpisodeItem,
    onClick: () -> Unit,
    onDownloadAction: (() -> Unit)?,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    isDownloaded: Boolean = false,
    queueEntry: DownloadQueueEntry? = null,
    isQueuePaused: Boolean = false,
    refreshEpoch: Long = 0L,
    onPickArtist: (() -> Unit)? = null,
) {
    val strings = LocalStrings.current
    AppCard(
        containerColor = when {
            highlighted -> AppTheme.colors.selectedContainer
            episode.isRead -> AppTheme.colors.cardSurfaceMuted
            else -> AppTheme.colors.cardSurfaceSubtle
        },
        borderColor = if (highlighted) AppTheme.colors.selectedBorder else AppTheme.colors.borderSubtle,
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 72.dp, height = 54.dp)
                    .clip(AppTheme.shapes.compactControl)
                    .background(AppTheme.colors.cardSurface),
            ) {
                val thumbUrl = episode.thumbUrl
                if (thumbUrl != null) {
                    ComicImage(
                        url = thumbUrl,
                        contentDescription = episode.title,
                        contentScale = ContentScale.Crop,
                        refreshEpoch = refreshEpoch,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .padding(horizontal = 10.dp)
                    .weight(1f),
            ) {
                Text(
                    text = episode.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (episode.isRead) FontWeight.Normal else FontWeight.Medium,
                    color = if (episode.isRead) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                val date = episode.date
                if (!date.isNullOrBlank()) {
                    Text(
                        text = date,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (queueEntry?.status == DownloadItemStatus.FAILED) {
                    val reason = queueEntry.errorMessage?.takeIf { it.isNotBlank() } ?: strings.labelDownloadFailed
                    Text(
                        text = reason,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (episode.isRead) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(end = 6.dp),
                ) {
                    AppBadge(
                        text = strings.badgeRead,
                        tone = AppBadgeTone.SECONDARY,
                    )
                    val readAt = episode.readAt
                    if (readAt != null) {
                        Text(
                            text = UpdateDates.formatEpoch(readAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
            if (onPickArtist != null) {
                IconButton(
                    onClick = onPickArtist,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = strings.actionOtherArtists,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (onDownloadAction != null) {
                IconButton(
                    onClick = onDownloadAction,
                    modifier = Modifier.size(36.dp),
                ) {
                    when (queueEntry?.status) {
                        DownloadItemStatus.DOWNLOADING -> {
                            if (queueEntry.totalImages > 0) {
                                CircularProgressIndicator(
                                    progress = {
                                        (queueEntry.currentImage.toFloat() / queueEntry.totalImages.toFloat())
                                            .coerceIn(0f, 1f)
                                    },
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                        }
                        DownloadItemStatus.QUEUED -> Icon(
                            imageVector = Icons.Filled.Schedule,
                            contentDescription = strings.actionCancelDownload,
                            tint = if (isQueuePaused) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        DownloadItemStatus.FAILED -> Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = strings.actionRetry,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                        null -> if (isDownloaded) {
                            Icon(
                                imageVector = Icons.Filled.DownloadDone,
                                contentDescription = strings.actionDeleteEpisodeDownload,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Download,
                                contentDescription = strings.actionDownloadThisEpisode,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
