package com.comics8.shared.ui.history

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.comics8.core.app.AppUiState
import com.comics8.core.app.SharedAppController
import com.comics8.core.i18n.formatRelativeTime
import com.comics8.core.storage.ReadHistoryRecord
import com.comics8.shared.ui.components.AppBadge
import com.comics8.shared.ui.components.AppBadgeTone
import com.comics8.shared.ui.components.AppButtonVariant
import com.comics8.shared.ui.components.AppCard
import com.comics8.shared.ui.components.AppCompactButton
import com.comics8.shared.ui.components.EmptySourcePane
import com.comics8.shared.ui.components.ErrorPane
import com.comics8.shared.ui.components.LoadingPane
import com.comics8.shared.ui.icons.MenuBook
import com.comics8.shared.ui.theme.AppTheme
import com.comics8.shared.ui.theme.LocalStrings

@Composable
fun HistoryPane(
    state: AppUiState,
    controller: SharedAppController,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    onImportJs: (() -> Unit)? = null,
) {
    val strings = LocalStrings.current
    when {
        state.activeSourceId == null -> {
            EmptySourcePane(
                modifier = modifier,
                onAddSource = controller::openSourceManager,
                onImportJs = onImportJs,
            )
        }
        state.historyLoading && state.historyItems.isEmpty() -> {
            LoadingPane(modifier = modifier)
        }
        state.historyItems.isEmpty() -> {
            ErrorPane(
                message = strings.emptyHistory,
                actionLabel = strings.navBackToList,
                onRetry = controller::closeHistory,
                modifier = modifier,
            )
        }
        else -> {
            val distinctHistory = remember(state.historyItems) {
                state.historyItems.distinctBy { it.workId().storageKey() }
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
                modifier = modifier.fillMaxSize(),
            ) {
                items(distinctHistory, key = { it.workId().storageKey() }) { item ->
                    HistoryItemCard(
                        item = item,
                        progressText = state.progressLabel(item),
                        onOpenSeries = { controller.openSeriesFromHistory(item) },
                        onContinue = { controller.continueHistoryEpisode(item) },
                        onDelete = { controller.deleteHistory(item.workId()) },
                    )
                }
            }
        }
    }
}

@Composable
fun HistoryItemCard(
    item: ReadHistoryRecord,
    progressText: String,
    onOpenSeries: () -> Unit,
    onContinue: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    AppCard(
        containerColor = AppTheme.colors.cardSurfaceSubtle,
        borderColor = AppTheme.colors.borderSubtle,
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
                    text = item.lastEpisodeTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.hasNew) {
                    Spacer(Modifier.width(6.dp))
                    AppBadge("NEW")
                }
                Spacer(Modifier.width(6.dp))
                AppBadge(
                    text = progressText,
                    tone = AppBadgeTone.TONAL,
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = formatRelativeTime(item.lastReadAt, strings),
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
                        label = strings.actionTableOfContents,
                        icon = Icons.AutoMirrored.Filled.MenuBook,
                        variant = AppButtonVariant.TONAL,
                    )

                    AppCompactButton(
                        onClick = onContinue,
                        label = strings.actionResume,
                        icon = Icons.Default.PlayArrow,
                        variant = AppButtonVariant.PRIMARY,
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
