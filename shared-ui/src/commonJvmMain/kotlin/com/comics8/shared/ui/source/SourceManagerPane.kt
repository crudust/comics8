package com.comics8.shared.ui.source

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key as composeKey
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.comics8.core.app.AppUiState
import com.comics8.core.app.SharedAppController
import com.comics8.core.i18n.displayLabel
import com.comics8.core.i18n.displayTitle
import com.comics8.core.source.ComicSource
import com.comics8.core.source.SourceType
import com.comics8.core.source.WorkId
import com.comics8.core.source.network.NetworkLibrarySource
import com.comics8.core.source.resolveSourceType
import com.comics8.shared.ui.PlatformBackHandler
import com.comics8.shared.ui.components.AppButtonVariant
import com.comics8.shared.ui.components.AppCard
import com.comics8.shared.ui.components.AppCompactButton
import com.comics8.shared.ui.components.AppDialog
import com.comics8.shared.ui.components.AppDivider
import com.comics8.shared.ui.components.AppSecondaryButton
import com.comics8.shared.ui.components.AppSubScreenScaffold
import com.comics8.shared.ui.components.icon
import com.comics8.shared.ui.icons.ArrowForwardIos
import com.comics8.shared.ui.icons.DragHandle
import com.comics8.shared.ui.icons.Public
import com.comics8.shared.ui.icons.Storage
import com.comics8.shared.ui.settings.SectionTitle
import com.comics8.shared.ui.theme.AppTheme
import com.comics8.shared.ui.theme.LocalStrings
import kotlin.math.roundToInt

@Composable
fun SourceManagerPane(
    state: AppUiState,
    controller: SharedAppController,
    onImportJs: () -> Unit,
    onPickLocalFolder: () -> Unit,
    onRemoveLocalFolder: (String) -> Unit,
    libraryRootLabel: (String) -> String = { it },
    showNotificationToggle: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    var selectedSourceForDetail by remember { mutableStateOf<ComicSource?>(null) }
    var showAddOptions by remember { mutableStateOf(false) }

    val selectedDetail = selectedSourceForDetail
    if (selectedDetail != null) {
        val currentSource = state.installedSources.firstOrNull { it.id == selectedDetail.id }
            ?: selectedDetail
        PlatformBackHandler {
            selectedSourceForDetail = null
        }
        SourceDetailSettingsPane(
            source = currentSource,
            state = state,
            controller = controller,
            onBack = { selectedSourceForDetail = null },
            onPickLocalFolder = onPickLocalFolder,
            onRemoveLocalFolder = onRemoveLocalFolder,
            libraryRootLabel = libraryRootLabel,
            showNotificationToggle = showNotificationToggle,
            modifier = modifier,
        )
        return
    }

    val sources = state.installedSources
    val (localSource, networkStorageSources, onlineSources) = remember(sources) {
        val storage = sources.filter { it.resolveSourceType().isStorage }
        val local = storage.firstOrNull { it.id == WorkId.LOCAL_SOURCE || it.resolveSourceType() == SourceType.LOCAL }
        val networkStorage = storage.filterNot { it == local }
        val online = sources.filterNot { it.resolveSourceType().isStorage }
        Triple(local, networkStorage, online)
    }

    AppSubScreenScaffold(
        title = strings.navSourceManager,
        onBack = controller::closeSourceManager,
        actions = {
            AppCompactButton(
                onClick = { showAddOptions = true },
                label = strings.actionAddSource,
                icon = Icons.Default.Add,
                variant = AppButtonVariant.PRIMARY,
                modifier = Modifier.padding(end = 8.dp),
            )
        },
        modifier = modifier,
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                SectionTitle(title = strings.sectionStorageSources, icon = Icons.Default.Storage)
            }

            if (localSource != null) {
                item(key = localSource.id) {
                    val subtitle = if (state.libraryRoots.isEmpty()) {
                        strings.noRegisteredFolders
                    } else {
                        strings.connectedFolderCount(state.libraryRoots.size)
                    }

                    SourceItemCard(
                        icon = SourceType.LOCAL.icon(),
                        title = localSource.displayTitle(strings),
                        subtitle = subtitle,
                        onClick = { selectedSourceForDetail = localSource },
                    )
                }
            }

            if (networkStorageSources.isNotEmpty()) {
                item {
                    ReorderableItemColumn(
                        items = networkStorageSources,
                        key = { it.id },
                        onReorder = controller::reorderStorageSources,
                    ) { source, dragModifier, isDragging ->
                        val sType = source.resolveSourceType()
                        val icon = sType.icon()
                        val subtitle = when (sType) {
                            SourceType.SMB -> {
                                val netSource = source as? NetworkLibrarySource
                                if (netSource != null) {
                                    strings.subtitleSmbPath(netSource.config.host, netSource.config.share)
                                } else {
                                    strings.subtitleSmbDefault
                                }
                            }
                            SourceType.WEBDAV -> {
                                val netSource = source as? NetworkLibrarySource
                                if (netSource != null) {
                                    strings.subtitleWebDavUrl(netSource.config.url.ifBlank { netSource.config.host })
                                } else {
                                    strings.subtitleWebDavDefault
                                }
                            }
                            else -> sType.displayLabel(strings)
                        }

                        SourceItemCard(
                            icon = icon,
                            title = source.displayTitle(strings),
                            subtitle = subtitle,
                            onClick = { selectedSourceForDetail = source },
                            dragHandleModifier = dragModifier,
                            isDragging = isDragging,
                        )
                    }
                }
            }

            item {
                Spacer(Modifier.height(4.dp))
                SectionTitle(title = strings.sectionOnlineSources, icon = Icons.Default.Public)
            }
            if (onlineSources.isEmpty()) {
                item {
                    EmptySectionCard(
                        text = strings.emptyOnlineSources,
                        actionText = strings.actionAddJsSource,
                        onAction = {
                            showAddOptions = false
                            onImportJs()
                        },
                    )
                }
            } else {
                item {
                    ReorderableItemColumn(
                        items = onlineSources,
                        key = { it.id },
                        onReorder = controller::reorderOnlineSources,
                    ) { source, dragModifier, isDragging ->
                        val sType = source.resolveSourceType()
                        val icon = sType.icon()
                        val subtitle = sType.displayLabel(strings)

                        SourceItemCard(
                            icon = icon,
                            title = source.displayTitle(strings),
                            subtitle = subtitle,
                            onClick = { selectedSourceForDetail = source },
                            dragHandleModifier = dragModifier,
                            isDragging = isDragging,
                        )
                    }
                }
            }
        }
    }

    if (showAddOptions) {
        SourceAddOptionsDialog(
            onDismiss = { showAddOptions = false },
            onAddLocalFolder = {
                showAddOptions = false
                onPickLocalFolder()
            },
            onAddSmb = {
                showAddOptions = false
                controller.openAddSmb()
            },
            onAddWebDav = {
                showAddOptions = false
                controller.openAddWebDav()
            },
            onAddJs = {
                showAddOptions = false
                onImportJs()
            },
        )
    }
}

@Composable
private fun <T : Any> ReorderableItemColumn(
    items: List<T>,
    key: (T) -> Any,
    onReorder: (fromIndex: Int, toIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 10.dp,
    itemContent: @Composable (item: T, dragHandleModifier: Modifier, isDragging: Boolean) -> Unit,
) {
    var draggedIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableStateOf(0f) }
    var itemHeightPx by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val spacingPx = with(density) { spacing.toPx() }

    val currentDragged = draggedIndex
    val totalItemHeight = if (itemHeightPx > 0f) itemHeightPx + spacingPx else with(density) { 68.dp.toPx() }

    val targetIndex = if (currentDragged != null && totalItemHeight > 0f) {
        (currentDragged + (dragOffsetY / totalItemHeight).roundToInt()).coerceIn(0, items.lastIndex)
    } else {
        currentDragged
    }

    val latestItems by rememberUpdatedState(items)
    val latestOnReorder by rememberUpdatedState(onReorder)

    Column(
        verticalArrangement = Arrangement.spacedBy(spacing),
        modifier = modifier.fillMaxWidth(),
    ) {
        items.forEachIndexed { index, item ->
            val itemKey = key(item)
            composeKey(itemKey) {
                val isDragging = index == currentDragged
                val latestIndex by rememberUpdatedState(index)

                val visualOffset by animateFloatAsState(
                    targetValue = when {
                        currentDragged == null -> 0f
                        isDragging -> dragOffsetY
                        targetIndex != null && currentDragged < targetIndex && index in (currentDragged + 1)..targetIndex -> -totalItemHeight
                        targetIndex != null && currentDragged > targetIndex && index in targetIndex until currentDragged -> totalItemHeight
                        else -> 0f
                    },
                    animationSpec = if (isDragging) spring(stiffness = Spring.StiffnessHigh) else spring(stiffness = Spring.StiffnessMediumLow),
                    label = "dnd_offset_$itemKey",
                )

                val zIndex = if (isDragging) 10f else 1f

                val dragHandleModifier = Modifier.pointerInput(itemKey) {
                    detectDragGestures(
                        onDragStart = {
                            draggedIndex = latestIndex
                            dragOffsetY = 0f
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            dragOffsetY += dragAmount.y
                        },
                        onDragEnd = {
                            val from = draggedIndex
                            val offset = dragOffsetY
                            val height = if (itemHeightPx > 0f) itemHeightPx + spacingPx else (68f * density.density)
                            val lastIdx = latestItems.lastIndex
                            draggedIndex = null
                            dragOffsetY = 0f
                            if (from != null && height > 0f && lastIdx >= 0) {
                                val delta = (offset / height).roundToInt()
                                val to = (from + delta).coerceIn(0, lastIdx)
                                if (from != to) {
                                    latestOnReorder(from, to)
                                }
                            }
                        },
                        onDragCancel = {
                            draggedIndex = null
                            dragOffsetY = 0f
                        },
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(zIndex)
                        .graphicsLayer {
                            translationY = visualOffset
                            if (isDragging) {
                                shadowElevation = 8.dp.toPx()
                                shape = RoundedCornerShape(12.dp)
                                clip = false
                            }
                        }
                        .onGloballyPositioned { coords ->
                            if (!isDragging && coords.size.height > 0) {
                                itemHeightPx = coords.size.height.toFloat()
                            }
                        },
                ) {
                    itemContent(item, dragHandleModifier, isDragging)
                }
            }
        }
    }
}

@Composable
private fun SourceItemCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    dragHandleModifier: Modifier? = null,
    isDragging: Boolean = false,
) {
    val strings = LocalStrings.current
    AppCard(
        containerColor = if (isDragging) AppTheme.colors.cardSurface.copy(alpha = 0.95f) else AppTheme.colors.cardSurface,
        borderColor = if (isDragging) MaterialTheme.colorScheme.primary else AppTheme.colors.borderDefault,
        borderWidth = if (isDragging) AppTheme.dimens.selectedBorderWidth else AppTheme.dimens.borderWidth,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            val handleBoxModifier = if (dragHandleModifier != null) {
                Modifier
                    .then(dragHandleModifier)
                    .clip(RoundedCornerShape(6.dp))
                    .padding(end = 8.dp, top = 4.dp, bottom = 4.dp)
            } else {
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .padding(end = 8.dp, top = 4.dp, bottom = 4.dp)
            }

            Box(
                modifier = handleBoxModifier,
                contentAlignment = Alignment.Center,
            ) {
                val handleTint = when {
                    dragHandleModifier == null -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
                    isDragging -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                }
                Icon(
                    imageVector = Icons.Default.DragHandle,
                    contentDescription = if (dragHandleModifier == null) strings.labelFixed else strings.actionReorder,
                    tint = handleTint,
                    modifier = Modifier.size(20.dp),
                )
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(AppTheme.shapes.control)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .border(
                        width = AppTheme.dimens.borderWidth,
                        color = AppTheme.colors.borderDefault,
                        shape = AppTheme.shapes.control,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.width(8.dp))

            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
                contentDescription = strings.actionGoToSettings,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun EmptySectionCard(
    text: String,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    AppCard(
        containerColor = AppTheme.colors.cardSurfaceSubtle,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (actionText != null && onAction != null) {
                    Spacer(Modifier.height(8.dp))
                    AppCompactButton(
                        onClick = onAction,
                        label = actionText,
                        icon = Icons.Default.Add,
                        variant = AppButtonVariant.SECONDARY,
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceAddOptionsDialog(
    onDismiss: () -> Unit,
    onAddLocalFolder: () -> Unit,
    onAddSmb: () -> Unit,
    onAddWebDav: () -> Unit,
    onAddJs: () -> Unit,
) {
    val strings = LocalStrings.current
    AppDialog(
        onDismissRequest = onDismiss,
        title = strings.titleAddSource,
        subtitle = strings.promptSelectSourceType,
        confirmButton = {
            AppSecondaryButton(onClick = onDismiss) {
                Text(strings.actionClose)
            }
        },
    ) {
        Column {
            Text(
                text = strings.categoryFileStorage,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
            AddOptionItem(
                icon = SourceType.LOCAL.icon(),
                title = strings.sourceLocalFolder,
                description = strings.sourceLocalFolderDesc,
                onClick = onAddLocalFolder,
            )
            AddOptionItem(
                icon = SourceType.SMB.icon(),
                title = strings.sourceSmb,
                description = strings.sourceSmbDesc,
                onClick = onAddSmb,
            )
            AddOptionItem(
                icon = SourceType.WEBDAV.icon(),
                title = strings.sourceWebDav,
                description = strings.sourceWebDavDesc,
                onClick = onAddWebDav,
            )

            Spacer(Modifier.height(8.dp))
            AppDivider()
            Spacer(Modifier.height(8.dp))

            Text(
                text = strings.categoryOnlineExtensions,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
            AddOptionItem(
                icon = SourceType.JS.icon(),
                title = strings.sourceJsExtension,
                description = strings.sourceJsExtensionDesc,
                onClick = onAddJs,
            )
        }
    }
}

@Composable
private fun AddOptionItem(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppTheme.shapes.control)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(AppTheme.shapes.compactControl)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
