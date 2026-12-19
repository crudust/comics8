package com.comics8.shared.ui.downloads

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
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.comics8.core.download.DownloadProgressState
import com.comics8.core.i18n.formatRelativeTime
import com.comics8.core.model.DownloadedToonSummary
import com.comics8.core.model.ToonItem
import com.comics8.shared.ui.components.AppBadge
import com.comics8.shared.ui.components.AppBadgeTone
import com.comics8.shared.ui.components.AppButtonVariant
import com.comics8.shared.ui.components.AppCard
import com.comics8.shared.ui.components.AppCompactButton
import com.comics8.shared.ui.components.EmptySourcePane
import com.comics8.shared.ui.components.ErrorPane
import com.comics8.shared.ui.components.LoadingPane
import com.comics8.shared.ui.icons.Download
import com.comics8.shared.ui.icons.MenuBook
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
    Column(modifier = modifier.fillMaxSize()) {
        if (state.downloadProgress.isRunning) {
            DownloadProgressBanner(
                progress = state.downloadProgress,
                onCancel = controller::cancelDownloads,
            )
        }

        when {
            state.activeSourceId == null -> {
                EmptySourcePane(
                    modifier = Modifier.weight(1f),
                    onAddSource = controller::openSourceManager,
                    onImportJs = onImportJs,
                )
            }
            state.downloadLoading && state.downloadSummaries.isEmpty() -> {
                LoadingPane(modifier = Modifier.weight(1f))
            }
            state.downloadSummaries.isEmpty() -> {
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

@Composable
private fun DownloadProgressBanner(
    progress: DownloadProgressState,
    onCancel: () -> Unit,
) {
    val strings = LocalStrings.current
    AppCard(
        containerColor = AppTheme.colors.infoSurface,
        borderColor = AppTheme.colors.infoBorder,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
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
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (progress.activeToonTitle.isNotBlank()) {
                        strings.downloadInProgressNamed(progress.activeToonTitle)
                    } else {
                        strings.downloadInProgress
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = strings.actionCancel,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            if (progress.totalImages > 0) {
                val fraction = progress.currentImage.toFloat() / progress.totalImages.toFloat()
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

            Spacer(Modifier.height(4.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (progress.totalImages > 0) {
                        strings.downloadProgressImages(progress.currentImage, progress.totalImages, progress.queueSize)
                    } else {
                        strings.downloadProgressPreparing(progress.queueSize)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
