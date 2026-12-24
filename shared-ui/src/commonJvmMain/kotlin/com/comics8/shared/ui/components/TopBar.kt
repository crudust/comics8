package com.comics8.shared.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.comics8.core.app.AppScreen
import com.comics8.core.app.AppUiState
import com.comics8.core.app.SharedAppController
import com.comics8.core.i18n.displayLabel
import com.comics8.core.i18n.displaySearchPlaceholder
import com.comics8.core.i18n.displaySourceTitle
import com.comics8.core.i18n.displayTitle
import com.comics8.core.i18n.getSourceOrNull
import com.comics8.core.model.EpisodeSortOrder
import com.comics8.core.model.ReadDirection
import com.comics8.core.model.ViewMode
import com.comics8.core.source.ComicSource
import com.comics8.core.source.SourceType
import com.comics8.core.source.resolveSourceType
import com.comics8.shared.ui.icons.AutoAwesome
import com.comics8.shared.ui.icons.ContentCut
import com.comics8.shared.ui.icons.Description
import com.comics8.shared.ui.icons.Download
import com.comics8.shared.ui.icons.History
import com.comics8.shared.ui.icons.MenuBook
import com.comics8.shared.ui.icons.StarBorder
import com.comics8.shared.ui.icons.Storage
import com.comics8.shared.ui.icons.SwapVert
import com.comics8.shared.ui.icons.SystemUpdate
import com.comics8.shared.ui.theme.AppTheme
import com.comics8.shared.ui.theme.LocalStrings

@Composable
fun TopBar(
    state: AppUiState,
    controller: SharedAppController,
    modifier: Modifier = Modifier,
    inOverlay: Boolean = false,
    compactMode: Boolean = false,
) {
    val strings = LocalStrings.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (inOverlay) {
                    Modifier
                        .background(AppTheme.colors.overlayBar)
                        .then(if (compactMode) Modifier.statusBarsPadding() else Modifier)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = if (compactMode) 12.dp else 16.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val backDesc = if (compactMode) strings.actionGoBack else strings.actionBack
            if (state.screen in BackNavigableTopBarScreens) {
                IconButton(onClick = { controller.goBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = backDesc)
                }
            }

            if (state.screen == AppScreen.Browse) {
                SourceTitleDropdown(
                    activeSourceId = state.activeSourceId,
                    sources = state.installedSources,
                    onSelect = controller::setActiveSource,
                    onOpenSourceManager = controller::openSourceManager,
                    onOpenSettings = { controller.openSettings() },
                    titleStyle = if (compactMode) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
            } else {
                val titleText = when (state.screen) {
                    AppScreen.Reader -> state.currentEpisode?.title.orEmpty().ifBlank { strings.navReader }
                    AppScreen.Series -> state.series?.title.orEmpty()
                    AppScreen.History -> strings.navHistory
                    AppScreen.Downloads -> {
                        val label = state.sourceRegistry.displaySourceTitle(state.activeSourceId, strings)
                        strings.navStorageNamed(label)
                    }
                    AppScreen.Settings -> strings.navSettings
                    AppScreen.SourceManager -> strings.navSourceManager
                    AppScreen.Browse -> ""
                }
                Text(
                    text = titleText,
                    style = if (compactMode) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            if (state.updateState.hasUpdate) {
                IconButton(onClick = controller::openUpdateDialog) {
                    Icon(
                        imageVector = Icons.Filled.SystemUpdate,
                        contentDescription = strings.labelUpdateNotification,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (state.screen == AppScreen.Browse) {
                if (state.writesDownloads) {
                    val pendingCount = state.downloadQueue.pendingCount
                    val failedCount = state.downloadQueue.failedCount
                    IconButton(onClick = controller::openDownloads) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = strings.navDownloads,
                                tint = when {
                                    pendingCount > 0 -> MaterialTheme.colorScheme.primary
                                    failedCount > 0 -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onBackground
                                },
                            )
                            if (pendingCount > 0 || failedCount > 0) {
                                val badgeBg = if (pendingCount > 0) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                                val badgeFg = if (pendingCount > 0) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onError
                                }
                                val count = if (pendingCount > 0) pendingCount else failedCount
                                val label = if (count > 99) "99+" else count.toString()
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .background(badgeBg, RoundedCornerShape(8.dp))
                                        .widthIn(min = 14.dp)
                                        .padding(horizontal = 3.dp),
                                ) {
                                    Text(
                                        text = label,
                                        color = badgeFg,
                                        fontSize = 9.sp,
                                        lineHeight = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
                IconButton(onClick = controller::openHistory) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = strings.navHistory,
                    )
                }
                IconButton(
                    onClick = controller::toggleSearchBar,
                    enabled = state.activeSourceId != null,
                ) {
                    Icon(
                        imageVector = if (state.searchExpanded) Icons.Default.Close else Icons.Default.Search,
                        contentDescription = if (state.searchExpanded) strings.actionSearchClose else strings.actionSearch,
                    )
                }
            }

            if (state.screen == AppScreen.History) {
                if (state.historyItems.isNotEmpty()) {
                    IconButton(onClick = controller::clearAllHistory) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = strings.actionClearAllHistory,
                        )
                    }
                }
            }

            if (state.screen == AppScreen.Series) {
                val hist = state.seriesHistory
                val buttonPadding = PaddingValues(horizontal = if (compactMode) 8.dp else 10.dp, vertical = 4.dp)
                val iconGap = if (compactMode) 2.dp else 4.dp
                AppTextButton(
                    onClick = if (hist != null) controller::resumeSeries else controller::openFirstEpisode,
                    shape = AppTheme.shapes.compactControl,
                    contentPadding = buttonPadding,
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(iconGap))
                    Text(
                        text = if (hist != null) {
                            strings.actionResumeSeriesWithProgress(state.progressLabel(hist))
                        } else {
                            strings.actionStartFromBeginning
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (state.writesDownloads) {
                    IconButton(onClick = controller::openDownloadOptions) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = strings.titleOfflineDownload,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                var showSortMenu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(
                            imageVector = Icons.Default.SwapVert,
                            contentDescription = strings.actionSortEpisodes,
                        )
                    }
                    StyledDropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false },
                    ) {
                        val sortEntries = listOf(
                            EpisodeSortOrder.DEFAULT to strings.sortDefault,
                            EpisodeSortOrder.NAME_ASC to strings.sortNameAsc,
                            EpisodeSortOrder.NAME_DESC to strings.sortNameDesc,
                            EpisodeSortOrder.DATE_DESC to strings.sortDateDesc,
                            EpisodeSortOrder.DATE_ASC to strings.sortDateAsc,
                        )
                        sortEntries.forEach { (order, orderLabel) ->
                            StyledDropdownMenuItem(
                                text = orderLabel,
                                selected = state.episodeSortOrder == order,
                                onClick = {
                                    controller.setEpisodeSortOrder(order)
                                    showSortMenu = false
                                },
                            )
                        }
                    }
                }
            }

            if (state.screen == AppScreen.Series || (state.screen == AppScreen.Reader && state.series != null)) {
                IconButton(onClick = { controller.toggleFavorite() }) {
                    Icon(
                        imageVector = if (state.seriesFavorited) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (state.seriesFavorited) strings.actionRemoveFavorite else strings.actionAddFavorite,
                        tint = if (state.seriesFavorited) {
                            AppTheme.colors.favorite
                        } else {
                            MaterialTheme.colorScheme.onBackground
                        },
                    )
                }
            }

            IconButton(
                onClick = { controller.refresh() },
                enabled = state.activeSourceId != null,
            ) {
                Icon(Icons.Default.Refresh, contentDescription = strings.actionRefresh)
            }
        }

        if (state.screen == AppScreen.Reader) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compactMode) 6.dp else 8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (compactMode) 4.dp else 6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .clip(AppTheme.shapes.compactControl)
                        .background(AppTheme.colors.cardSurfaceSubtle)
                        .padding(2.dp),
                ) {
                    val viewModeEntries = listOf(
                        Triple(ViewMode.AUTO, Icons.Default.AutoAwesome, strings.viewModeAuto to strings.viewModeAutoShort),
                        Triple(ViewMode.SCROLL, Icons.Default.SwapVert, strings.viewModeScroll to strings.viewModeScrollShort),
                        Triple(ViewMode.PAGE, Icons.Default.Description, strings.viewModeSingle to strings.viewModeSingleShort),
                        Triple(ViewMode.SPLIT, Icons.Default.ContentCut, strings.viewModeSplit to strings.viewModeSplitShort),
                        Triple(ViewMode.DUAL, Icons.AutoMirrored.Filled.MenuBook, strings.viewModeDual to strings.viewModeDualShort),
                    )
                    viewModeEntries.forEach { (mode, icon, labels) ->
                        val selected = state.viewMode == mode
                        if (compactMode) {
                            IconButton(
                                onClick = { controller.setViewMode(mode) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = labels.first,
                                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            ReaderOptionChip(
                                selected = selected,
                                onClick = { controller.setViewMode(mode) },
                                icon = icon,
                                label = labels.second,
                            )
                        }
                    }
                }

                if (state.effectiveViewMode != ViewMode.SCROLL) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .clip(AppTheme.shapes.compactControl)
                            .background(AppTheme.colors.cardSurfaceSubtle)
                            .padding(2.dp),
                    ) {
                        val rtlLabel = if (compactMode) "RL" else strings.readDirectionRTLShort
                        val ltrLabel = if (compactMode) "LR" else strings.readDirectionLTRShort
                        ReaderOptionChip(
                            selected = state.readDirection == ReadDirection.RIGHT_TO_LEFT,
                            onClick = { controller.setReadDirection(ReadDirection.RIGHT_TO_LEFT) },
                            label = rtlLabel,
                            selectedContainer = if (compactMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                            selectedContent = if (compactMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondary,
                            compact = compactMode,
                        )
                        ReaderOptionChip(
                            selected = state.readDirection == ReadDirection.LEFT_TO_RIGHT,
                            onClick = { controller.setReadDirection(ReadDirection.LEFT_TO_RIGHT) },
                            label = ltrLabel,
                            selectedContainer = if (compactMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                            selectedContent = if (compactMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondary,
                            compact = compactMode,
                        )
                    }
                }

                if (compactMode) {
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = controller::openViewerOptions,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = strings.sectionViewerSettings,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        if (state.screen == AppScreen.Browse) {
            AnimatedVisibility(visible = state.searchExpanded) {
                SearchBar(state = state, controller = controller)
            }
            if (state.isSearch) {
                Text(
                    text = strings.searchResultCount(state.items.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            val chipScrollState = rememberScrollState()
            val catalogsList = state.browseTabs
            LaunchedEffect(state.tab, catalogsList) {
                val idx = catalogsList.indexOf(state.tab)
                if (idx >= 0) {
                    chipScrollState.animateScrollTo((idx * 75).coerceAtLeast(0))
                }
            }
            if (compactMode || !state.isSearch) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (!compactMode) Modifier.padding(top = 8.dp) else Modifier)
                        .horizontalScroll(chipScrollState),
                ) {
                    catalogsList.forEach { tab ->
                        val isSelected = !state.isSearch && state.tab == tab
                        AppFilterChip(
                            selected = isSelected,
                            onClick = { controller.selectTab(tab) },
                            label = tab.displayLabel(strings),
                        )
                    }
                }
            }
        }

        val currentError = state.error
        if (currentError != null && state.items.isNotEmpty() && state.screen == AppScreen.Browse) {
            Text(
                text = currentError,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
fun SearchBar(
    state: AppUiState,
    controller: SharedAppController,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(state.searchExpanded) {
        if (state.searchExpanded) {
            runCatching { requester.requestFocus() }
        }
    }
    Column(modifier = modifier.fillMaxWidth()) {
        AppOutlinedTextField(
            value = state.searchInput,
            onValueChange = controller::updateSearchInput,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .focusRequester(requester),
            singleLine = true,
            placeholder = {
                Text(state.sourceRegistry.getSourceOrNull(state.activeSourceId).displaySearchPlaceholder(strings))
            },
            trailingIcon = {
                if (state.searchInput.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            controller.updateSearchInput("")
                            if (state.isSearch) state.tab?.let(controller::selectTab)
                        },
                    ) {
                        Icon(Icons.Default.Close, contentDescription = strings.actionSearchClear)
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    focus.clearFocus()
                    controller.submitSearch()
                },
            ),
        )
        state.searchSuggestions.forEach { item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { controller.applySearchSuggestion(item) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = item.tag,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${item.ns} · ${item.count}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ReaderOptionChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    icon: ImageVector? = null,
    selectedContainer: Color = MaterialTheme.colorScheme.primary,
    selectedContent: Color = MaterialTheme.colorScheme.onPrimary,
    compact: Boolean = false,
) {
    val contentColor = if (selected) selectedContent else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .clip(AppTheme.shapes.badge)
            .background(if (selected) selectedContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = if (compact) 6.dp else 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected || compact) FontWeight.Bold else FontWeight.Normal,
                color = contentColor,
            )
        }
    }
}

@Composable
private fun SourceTitleDropdown(
    activeSourceId: String?,
    sources: List<ComicSource>,
    onSelect: (String) -> Unit,
    onOpenSourceManager: () -> Unit,
    onOpenSettings: () -> Unit,
    titleStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    var expanded by remember { mutableStateOf(false) }
    val activeSource = sources.firstOrNull { it.id == activeSourceId }
    val label = activeSource.displayTitle(strings)
    val activeIcon = (activeSource?.resolveSourceType() ?: SourceType.LOCAL).icon()

    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(AppTheme.shapes.compactControl)
                .clickable { expanded = true }
                .padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            Icon(
                imageVector = activeIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = titleStyle,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = strings.promptSelectSource,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        StyledDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            if (sources.isNotEmpty()) {
                sources.forEach { source ->
                    val isSelected = source.id == activeSourceId
                    StyledDropdownMenuItem(
                        text = source.displayTitle(strings),
                        selected = isSelected,
                        leadingIcon = source.resolveSourceType().icon(),
                        selectedContentDescription = strings.labelSelected,
                        onClick = {
                            onSelect(source.id)
                            expanded = false
                        },
                    )
                }
                AppDivider(modifier = Modifier.padding(vertical = 4.dp))
            }
            StyledDropdownMenuItem(
                text = strings.navSourceManager,
                selected = false,
                leadingIcon = Icons.Default.Storage,
                onClick = {
                    expanded = false
                    onOpenSourceManager()
                },
            )
            StyledDropdownMenuItem(
                text = strings.navSettings,
                selected = false,
                leadingIcon = Icons.Default.Settings,
                onClick = {
                    expanded = false
                    onOpenSettings()
                },
            )
        }
    }
}

private val BackNavigableTopBarScreens = setOf(
    AppScreen.Reader,
    AppScreen.Series,
    AppScreen.History,
    AppScreen.Downloads,
)
