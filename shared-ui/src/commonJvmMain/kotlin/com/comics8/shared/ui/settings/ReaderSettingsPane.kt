package com.comics8.shared.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.comics8.core.app.AppUiState
import com.comics8.core.app.SharedAppController
import com.comics8.core.i18n.displayDescription
import com.comics8.core.i18n.displayLabel
import com.comics8.core.model.PageTapZone
import com.comics8.core.model.ReadDirection
import com.comics8.core.model.ViewMode
import com.comics8.shared.ui.components.AppDivider
import com.comics8.shared.ui.components.AppRadioOptionRow
import com.comics8.shared.ui.components.AppSwitchRow
import com.comics8.shared.ui.icons.MenuBook
import com.comics8.shared.ui.theme.LocalStrings

@Composable
fun ReaderSettingsPane(
    state: AppUiState,
    controller: SharedAppController,
    modifier: Modifier = Modifier,
    showTapZoneAndVolume: Boolean = false,
) {
    val strings = LocalStrings.current

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        SectionTitle(title = strings.sectionViewerSettings, icon = Icons.AutoMirrored.Filled.MenuBook)

        SettingCard {
            Text(
                text = strings.labelDefaultViewMode,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))

            val viewModes = listOf(ViewMode.AUTO, ViewMode.SCROLL, ViewMode.PAGE, ViewMode.SPLIT, ViewMode.DUAL)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                viewModes.forEachIndexed { index, mode ->
                    AppRadioOptionRow(
                        title = mode.displayLabel(strings),
                        subtitle = mode.displayDescription(strings),
                        selected = state.viewMode == mode,
                        onClick = { controller.setViewMode(mode) },
                    )
                    if (index < viewModes.lastIndex) {
                        AppDivider()
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            AppDivider()
            Spacer(Modifier.height(16.dp))

            Text(
                text = strings.labelReadDirection,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))

            val readDirections = listOf(ReadDirection.RIGHT_TO_LEFT, ReadDirection.LEFT_TO_RIGHT)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                readDirections.forEachIndexed { index, dir ->
                    AppRadioOptionRow(
                        title = dir.displayLabel(strings),
                        subtitle = dir.displayDescription(strings),
                        selected = state.readDirection == dir,
                        onClick = { controller.setReadDirection(dir) },
                    )
                    if (index < readDirections.lastIndex) {
                        AppDivider()
                    }
                }
            }
        }

        if (showTapZoneAndVolume) {
            SettingCard {
                Text(
                    text = strings.labelPageTapZone,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = strings.descPageTapZone,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))

                val tapZoneOptions = listOf(
                    PageTapZone.FOLLOW_DIRECTION,
                    PageTapZone.RIGHT_NEXT,
                    PageTapZone.LEFT_NEXT,
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tapZoneOptions.forEachIndexed { index, zone ->
                        AppRadioOptionRow(
                            title = zone.displayLabel(strings),
                            subtitle = zone.displayDescription(strings),
                            selected = state.pageTapZone == zone,
                            onClick = { controller.setPageTapZone(zone) },
                        )
                        if (index < tapZoneOptions.lastIndex) {
                            AppDivider()
                        }
                    }
                }
            }

            SettingCard {
                AppSwitchRow(
                    title = strings.labelVolumePageTurn,
                    subtitle = strings.descVolumePageTurn,
                    checked = state.volumePageTurnEnabled,
                    onCheckedChange = { controller.setVolumePageTurnEnabled(it) },
                )
            }
        }
    }
}
