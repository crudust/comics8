package com.comics8.shared.ui.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Delete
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.comics8.core.app.AppUiState
import com.comics8.core.app.SharedAppController
import com.comics8.core.download.DownloadItemStatus
import com.comics8.core.download.DownloadQueueEntry
import com.comics8.core.download.DownloadQueueState
import com.comics8.core.download.DownloadWorkGroup
import com.comics8.core.i18n.displaySourceTitle
import com.comics8.core.i18n.formatRelativeTime
import com.comics8.core.model.DownloadedToonSummary
import com.comics8.core.model.ToonItem
import com.comics8.shared.ui.components.AppBadge
import com.comics8.shared.ui.components.AppBadgeTone
import com.comics8.shared.ui.components.AppButtonVariant
import com.comics8.shared.ui.components.AppCard
import com.comics8.shared.ui.components.AppCompactButton
import com.comics8.shared.ui.components.AppDivider
import com.comics8.shared.ui.components.EmptySourcePane
import com.comics8.shared.ui.components.ErrorPane
import com.comics8.shared.ui.components.LoadingPane
import com.comics8.shared.ui.icons.Download
import com.comics8.shared.ui.icons.ErrorOutline
import com.comics8.shared.ui.icons.ExpandLess
import com.comics8.shared.ui.icons.ExpandMore
import com.comics8.shared.ui.icons.MenuBook
import com.comics8.shared.ui.icons.Pause
import com.comics8.shared.ui.icons.Schedule
import com.comics8.shared.ui.theme.AppTheme
import com.comics8.shared.ui.theme.LocalStrings
import java.util.Locale

@Composable
fun DownloadsPane(
    state: AppUiState,
    controller: SharedAppController,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    onImportJs: (() -> Unit)? = null,
) {
    val strings = LocalStrings.current
    val queueState = state.downloadQueue
    val queueGroups = remember(queueState.entries) { queueState.workGroups() }
    val expandedWorks = remember { mutableStateMapOf<String, Boolean>() }

    Column(modifier = modifier.fillMaxSize()) {
        when {
            state.activeSourceId == null && !queueState.hasAnyEntries -> {
                EmptySourcePane(
                    modifier = Modifier.weight(1f),
                    onAddSource = controller::openSourceManager,
                    onImportJs = onImportJs,
                )
            }
            state.downloadLoading && state.downloadSummaries.isEmpty() && !queueState.hasAnyEntries -> {
                LoadingPane(modifier = Modifier.weight(1f))
            }
            state.downloadSummaries.isEmpty() && !queueState.hasAnyEntries -> {
                ErrorPane(
                    message = strings.emptyDownloads,
                    actionLabel = strings.navBackToList,
                    onRetry = controller::closeDownloads,
                    modifier = Modifier.weight(1f),
                )
            }
            else -> {
                val distinctDownloads = remember(state.downloadSummaries) {
                    state.downloadSummaries.distinctBy { it.workId().storageKey() }
                }
                var lastSeenTrigger by remember { mutableIntStateOf(state.scrollToTopTrigger) }
                LaunchedEffect(state.scrollToTopTrigger) {
                    if (state.scrollToTopTrigger > lastSeenTrigger) {
                        lastSeenTrigger = state.scrollToTopTrigger
                        listState.scrollToItem(0)
                    }
                }

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    if (queueGroups.isNotEmpty()) {
                        item(key = "queue-header") {
                            DownloadQueueHeaderCard(
                                queue = queueState,
                                onPause = controller::pauseDownloads,
                                onResume = controller::resumeDownloads,
                                onRetryAllFailed = controller::retryAllFailedDownloads,
                                onClearFailed = controller::clearFailedDownloads,
                                onCancelAll = controller::cancelDownloads,
                            )
                        }
                        items(queueGroups, key = { "queue:${it.workId.storageKey()}" }) { group ->
                            val workKey = group.workId.storageKey()
                            val isExpanded = expandedWorks[workKey] ?: (group.failedCount > 0 && !group.hasActiveOrQueued)
                            val showSourceBadge = group.workId.sourceId != state.activeSourceId
                            DownloadWorkQueueCard(
                                group = group,
                                sourceLabel = if (showSourceBadge) {
                                    state.sourceRegistry.displaySourceTitle(group.workId.sourceId, strings)
                                } else {
                                    null
                                },
                                isPaused = queueState.isPaused,
                                expanded = isExpanded,
                                onToggleExpand = { expandedWorks[workKey] = !isExpanded },
                                onRetryWork = { controller.retryDownloadWork(group.workId) },
                                onCancelWork = { controller.cancelDownloadWork(group.workId) },
                                onRetryEpisode = { key -> controller.retryDownloadEpisode(key) },
                                onCancelEpisode = { key -> controller.cancelDownloadEpisode(key) },
                            )
                        }
                    }

                    if (distinctDownloads.isNotEmpty()) {
                        if (queueGroups.isNotEmpty()) {
                            item(key = "downloaded-section-header") {
                                Text(
                                    text = strings.sectionDownloadedWorks,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 8.dp, start = 4.dp),
                                )
                            }
                        }
                        items(distinctDownloads, key = { it.workId().storageKey() }) { item ->
                            DownloadedItemCard(
                                item = item,
                                onOpenSeries = {
                                    controller.openSeries(
                                        ToonItem(
                                            id = item.toonId,
                                            title = item.toonTitle,
                                            thumbUrl = item.toonThumbUrl,
                                            href = item.toonHref,
                                            sourceId = item.sourceId,
                                        ),
                                    )
                                },
                                onDelete = { controller.deleteToonDownloads(item.workId()) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadQueueHeaderCard(
    queue: DownloadQueueState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetryAllFailed: () -> Unit,
    onClearFailed: () -> Unit,
    onCancelAll: () -> Unit,
) {
    val strings = LocalStrings.current
    AppCard(
        containerColor = AppTheme.colors.infoSurface,
        borderColor = AppTheme.colors.infoBorder,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = strings.sectionDownloadQueue,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        if (queue.isPaused && queue.waitingCount > 0) {
                            AppBadge(
                                text = strings.labelDownloadPaused,
                                tone = AppBadgeTone.SECONDARY,
                            )
                        }
                    }
                    Text(
                        text = strings.downloadQueueSummary(queue.pendingCount, queue.failedCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (queue.hasActiveOrQueued) {
                    if (queue.isPaused) {
                        AppCompactButton(
                            onClick = onResume,
                            label = strings.actionResumeDownload,
                            icon = Icons.Filled.PlayArrow,
                            variant = AppButtonVariant.PRIMARY,
                        )
                    } else {
                        AppCompactButton(
                            onClick = onPause,
                            label = strings.actionPause,
                            icon = Icons.Filled.Pause,
                            variant = AppButtonVariant.TONAL,
                        )
                    }
                }
                if (queue.failedCount > 0) {
                    AppCompactButton(
                        onClick = onRetryAllFailed,
                        label = strings.actionRetryAll,
                        icon = Icons.Default.Refresh,
                        variant = AppButtonVariant.TONAL,
                    )
                    AppCompactButton(
                        onClick = onClearFailed,
                        label = strings.actionClearFailed,
                        variant = AppButtonVariant.SECONDARY,
                    )
                }
                Spacer(Modifier.weight(1f))
                AppCompactButton(
                    onClick = onCancelAll,
                    label = strings.actionCancelAll,
                    icon = Icons.Default.Close,
                    variant = AppButtonVariant.SECONDARY,
                )
            }
        }
    }
}

@Composable
private fun DownloadWorkQueueCard(
    group: DownloadWorkGroup,
    sourceLabel: String?,
    isPaused: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onRetryWork: () -> Unit,
    onCancelWork: () -> Unit,
    onRetryEpisode: (com.comics8.core.download.DownloadEpisodeKey) -> Unit,
    onCancelEpisode: (com.comics8.core.download.DownloadEpisodeKey) -> Unit,
) {
    val strings = LocalStrings.current
    val active = group.activeEntry
    val statusBadgeText = when {
        active != null -> strings.downloadWorkStatusDownloading(group.queuedCount)
        isPaused && group.queuedCount > 0 -> strings.downloadWorkStatusPaused(group.queuedCount)
        group.queuedCount > 0 -> strings.downloadWorkStatusQueued(group.queuedCount)
        else -> strings.downloadWorkStatusFailed(group.failedCount)
    }
    val statusTone = when {
        active != null -> AppBadgeTone.PRIMARY
        group.failedCount > 0 && !group.hasActiveOrQueued -> AppBadgeTone.SECONDARY
        else -> AppBadgeTone.TONAL
    }

    AppCard(
        containerColor = if (group.failedCount > 0 && !group.hasActiveOrQueued) {
            AppTheme.colors.dangerSurface
        } else {
            AppTheme.colors.cardSurfaceSubtle
        },
        borderColor = if (group.failedCount > 0 && !group.hasActiveOrQueued) {
            AppTheme.colors.dangerBorder
        } else {
            AppTheme.colors.borderSubtle
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = group.toonTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (sourceLabel != null) {
                            AppBadge(
                                text = sourceLabel,
                                tone = AppBadgeTone.SECONDARY,
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppBadge(text = statusBadgeText, tone = statusTone)
                        if (group.failedCount > 0 && group.hasActiveOrQueued) {
                            AppBadge(
                                text = strings.downloadWorkStatusFailed(group.failedCount),
                                tone = AppBadgeTone.SECONDARY,
                            )
                        }
                    }
                }
                if (group.failedCount > 0) {
                    IconButton(
                        onClick = onRetryWork,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = strings.actionRetryAll,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                IconButton(
                    onClick = onCancelWork,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = strings.actionCancelDownload,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) strings.actionShowLess else strings.actionShowMore,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            if (active != null) {
                if (active.totalImages > 0) {
                    val fraction = active.currentImage.toFloat() / active.totalImages.toFloat()
                    LinearProgressIndicator(
                        progress = { fraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                }
                val detail = if (active.totalImages > 0) {
                    strings.downloadImagesShort(active.currentImage, active.totalImages)
                } else {
                    strings.downloadPreparingShort
                }
                Text(
                    text = "${active.task.episode.title} · $detail",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (expanded) {
                AppDivider(modifier = Modifier.padding(vertical = 2.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    group.entries.forEach { entry ->
                        QueueEpisodeRow(
                            entry = entry,
                            isPaused = isPaused,
                            onRetry = { onRetryEpisode(entry.key) },
                            onCancel = { onCancelEpisode(entry.key) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueEpisodeRow(
    entry: DownloadQueueEntry,
    isPaused: Boolean,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    val strings = LocalStrings.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        when (entry.status) {
            DownloadItemStatus.DOWNLOADING -> {
                if (entry.totalImages > 0) {
                    CircularProgressIndicator(
                        progress = { (entry.currentImage.toFloat() / entry.totalImages.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
            DownloadItemStatus.QUEUED -> Icon(
                imageVector = Icons.Filled.Schedule,
                contentDescription = strings.labelDownloadQueued,
                tint = if (isPaused) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(16.dp),
            )
            DownloadItemStatus.FAILED -> Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = strings.labelDownloadFailed,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.task.episode.title,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtext = when (entry.status) {
                DownloadItemStatus.DOWNLOADING -> if (entry.totalImages > 0) {
                    strings.downloadImagesShort(entry.currentImage, entry.totalImages)
                } else {
                    strings.downloadPreparingShort
                }
                DownloadItemStatus.QUEUED -> if (isPaused) strings.labelDownloadPaused else strings.labelDownloadQueued
                DownloadItemStatus.FAILED -> entry.errorMessage?.takeIf { it.isNotBlank() } ?: strings.labelDownloadFailed
            }
            Text(
                text = subtext,
                style = MaterialTheme.typography.labelSmall,
                color = if (entry.status == DownloadItemStatus.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (entry.status == DownloadItemStatus.FAILED) {
            IconButton(
                onClick = onRetry,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = strings.actionRetry,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        IconButton(
            onClick = onCancel,
            modifier = Modifier.size(28.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = strings.actionCancelDownload,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
fun DownloadedItemCard(
    item: DownloadedToonSummary,
    onOpenSeries: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    AppCard(
        containerColor = AppTheme.colors.cardSurfaceSubtle,
        borderColor = AppTheme.colors.borderSubtle,
        onClick = onOpenSeries,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = item.toonTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                AppBadge(
                    text = strings.badgeDownloadedEpisodeCount(item.episodeCount),
                    tone = AppBadgeTone.TONAL,
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "${formatFileSize(item.totalBytes)} · ${formatRelativeTime(item.latestDownloadedAt, strings)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.weight(1f),
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppCompactButton(
                        onClick = onOpenSeries,
                        label = strings.actionViewEpisodes,
                        icon = Icons.AutoMirrored.Filled.MenuBook,
                        variant = AppButtonVariant.TONAL,
                    )

                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(AppTheme.dimens.compactButtonHeight),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = strings.actionDelete,
                            tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.1f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        kb >= 1.0 -> String.format(Locale.US, "%.1f KB", kb)
        else -> "$bytes B"
    }
}
