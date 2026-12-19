package com.comics8.shared.ui.series

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.comics8.core.app.AppUiState
import com.comics8.core.app.SharedAppController
import com.comics8.core.model.EpisodeItem
import com.comics8.core.model.UpdateDates
import com.comics8.shared.ui.ComicImage
import com.comics8.shared.ui.components.AppBadge
import com.comics8.shared.ui.components.AppBadgeTone
import com.comics8.shared.ui.components.AppCard
import com.comics8.shared.ui.components.ErrorPane
import com.comics8.shared.ui.components.LoadingPane
import com.comics8.shared.ui.components.PageBar
import com.comics8.shared.ui.icons.Download
import com.comics8.shared.ui.icons.DownloadDone
import com.comics8.shared.ui.theme.AppTheme
import com.comics8.shared.ui.theme.LocalStrings

@Composable
fun SeriesPane(
    state: AppUiState,
    controller: SharedAppController,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val strings = LocalStrings.current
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

    val distinctEpisodes = remember(state.episodes) { state.episodes.distinctBy { it.wrId } }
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
                            EpisodeCard(
                                episode = ep,
                                highlighted = ep.wrId == state.highlightedEpisodeId,
                                isDownloaded = ep.wrId in state.downloadedWrIds,
                                isDownloading = state.downloadProgress.currentTask?.episode?.wrId == ep.wrId,
                                refreshEpoch = state.refreshEpoch,
                                onClick = { controller.openEpisode(ep) },
                                onDownload = if (state.writesDownloads) {
                                    { controller.startDownloadEpisode(ep) }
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
}

@Composable
fun EpisodeCard(
    episode: EpisodeItem,
    onClick: () -> Unit,
    onDownload: (() -> Unit)?,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    isDownloaded: Boolean = false,
    isDownloading: Boolean = false,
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
            if (onDownload != null) {
                IconButton(
                    onClick = onDownload,
                    enabled = !isDownloaded && !isDownloading,
                    modifier = Modifier.size(36.dp),
                ) {
                    when {
                        isDownloading -> CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        isDownloaded -> Icon(
                            imageVector = Icons.Filled.DownloadDone,
                            contentDescription = strings.labelDownloaded,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        else -> Icon(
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
