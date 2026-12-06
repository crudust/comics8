package com.comics8.shared.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.comics8.core.model.EpisodeItem
import com.comics8.core.model.ToonItem
import com.comics8.shared.ui.icons.Download
import com.comics8.shared.ui.theme.LocalStrings

private enum class DownloadMode {
    ALL,
    UNREAD,
    AFTER_ORDER,
}

@Composable
fun DownloadOptionsDialog(
    series: ToonItem,
    episodes: List<EpisodeItem>,
    catalogLoading: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (List<EpisodeItem>) -> Unit,
) {
    val strings = LocalStrings.current
    var selectedMode by remember { mutableStateOf(DownloadMode.UNREAD) }
    var afterOrderInput by remember { mutableStateOf("1") }

    val unreadEpisodes = remember(episodes) { episodes.filter { !it.isRead } }
    val countLabel = if (catalogLoading) strings.loadingSimple else strings.downloadTotalEpisodes(episodes.size)
    val unreadLabel = if (catalogLoading) strings.loadingSimple else strings.downloadUnreadCount(unreadEpisodes.size)

    AppDialog(
        onDismissRequest = onDismiss,
        title = strings.titleOfflineDownload,
        icon = Icons.Default.Download,
        subtitle = series.title,
        confirmButton = {
            AppPrimaryButton(
                enabled = !catalogLoading && episodes.isNotEmpty(),
                onClick = {
                    val targetList = when (selectedMode) {
                        DownloadMode.ALL -> episodes
                        DownloadMode.UNREAD -> unreadEpisodes
                        DownloadMode.AFTER_ORDER -> {
                            val startNum = afterOrderInput.toIntOrNull() ?: 1
                            // In descending list (index 0 is newest, index size-1 is oldest):
                            // 1st episode has order 1 (at index size-1).
                            episodes.filterIndexed { index, _ ->
                                val order = episodes.size - index
                                order >= startNum
                            }
                        }
                    }
                    onConfirm(targetList)
                },
            ) {
                Text(strings.actionStartDownload, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            AppSecondaryButton(onClick = onDismiss) {
                Text(strings.actionCancel)
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (catalogLoading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 8.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.loadingAllEpisodes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            AppRadioOptionRow(
                title = strings.downloadOptionAll,
                subtitle = countLabel,
                selected = selectedMode == DownloadMode.ALL,
                highlightWhenSelected = true,
                onClick = { selectedMode = DownloadMode.ALL },
            )

            AppRadioOptionRow(
                title = strings.downloadOptionUnread,
                subtitle = unreadLabel,
                selected = selectedMode == DownloadMode.UNREAD,
                highlightWhenSelected = true,
                onClick = { selectedMode = DownloadMode.UNREAD },
            )

            AppRadioOptionRow(
                title = strings.downloadOptionAfterOrder,
                subtitle = strings.downloadOptionAfterOrderDesc,
                selected = selectedMode == DownloadMode.AFTER_ORDER,
                highlightWhenSelected = true,
                onClick = { selectedMode = DownloadMode.AFTER_ORDER },
            )

            if (selectedMode == DownloadMode.AFTER_ORDER) {
                Spacer(Modifier.height(4.dp))
                AppOutlinedTextField(
                    value = afterOrderInput,
                    onValueChange = { input ->
                        if (input.all { it.isDigit() }) {
                            afterOrderInput = input
                        }
                    },
                    label = {
                        Text(
                            if (catalogLoading) {
                                strings.labelDownloadStartOrder
                            } else {
                                strings.labelDownloadStartOrderRange(episodes.size)
                            },
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                )
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = strings.noticeSequentialDownload,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}
