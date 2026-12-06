package com.comics8.shared.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.comics8.shared.ui.theme.AppTheme
import com.comics8.shared.ui.theme.LocalStrings

enum class AppButtonVariant {
    PRIMARY,
    TONAL,
    SECONDARY,
}

enum class AppBadgeTone {
    PRIMARY,
    TONAL,
    SECONDARY,
    OVERLAY,
}

enum class AppBannerTone {
    INFO,
    ERROR,
}

/** Primary filled action button styled from [AppTheme]. */
@Composable
fun AppPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = AppTheme.shapes.control,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        contentPadding = contentPadding,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = modifier,
        content = content,
    )
}

/** Secondary outlined action button styled from [AppTheme]. */
@Composable
fun AppSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = AppTheme.shapes.control,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        contentPadding = contentPadding,
        border = BorderStroke(AppTheme.dimens.borderWidth, AppTheme.colors.borderStrong),
        modifier = modifier,
        content = content,
    )
}

/** Filled tonal action button styled with primary container tokens. */
@Composable
fun AppTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = AppTheme.shapes.control,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        contentPadding = contentPadding,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = modifier,
        content = content,
    )
}

/** Destructive filled action button styled with error tokens. */
@Composable
fun AppDestructiveButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = AppTheme.shapes.control,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        contentPadding = contentPadding,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
        ),
        modifier = modifier,
        content = content,
    )
}

/** Low-emphasis text action button with consistent compact corner radius. */
@Composable
fun AppTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = AppTheme.shapes.compactControl,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        contentPadding = contentPadding,
        modifier = modifier,
        content = content,
    )
}

/** Compact 32dp inline button used in list cards, toolbars, and banners. */
@Composable
fun AppCompactButton(
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    variant: AppButtonVariant = AppButtonVariant.PRIMARY,
    enabled: Boolean = true,
) {
    val compactPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
    val sizedModifier = modifier.height(AppTheme.dimens.compactButtonHeight)
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(AppTheme.dimens.compactButtonIconSize),
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (variant == AppButtonVariant.PRIMARY) FontWeight.Bold else FontWeight.SemiBold,
        )
    }
    when (variant) {
        AppButtonVariant.PRIMARY -> AppPrimaryButton(
            onClick = onClick,
            enabled = enabled,
            shape = AppTheme.shapes.compactControl,
            contentPadding = compactPadding,
            modifier = sizedModifier,
            content = content,
        )
        AppButtonVariant.TONAL -> AppTonalButton(
            onClick = onClick,
            enabled = enabled,
            shape = AppTheme.shapes.compactControl,
            contentPadding = compactPadding,
            modifier = sizedModifier,
            content = content,
        )
        AppButtonVariant.SECONDARY -> AppSecondaryButton(
            onClick = onClick,
            enabled = enabled,
            shape = AppTheme.shapes.compactControl,
            contentPadding = compactPadding,
            modifier = sizedModifier,
            content = content,
        )
    }
}

/** Outlined text input styled uniformly with [AppTheme]. */
@Composable
fun AppOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    textStyle: TextStyle = LocalTextStyle.current,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        placeholder = placeholder,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        textStyle = textStyle,
        visualTransformation = visualTransformation,
        trailingIcon = trailingIcon,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        shape = AppTheme.shapes.input,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = AppTheme.colors.borderStrong,
        ),
        modifier = modifier,
    )
}

/** Standard surface card with theme shape and hairline border. */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    shape: Shape = AppTheme.shapes.card,
    containerColor: Color = AppTheme.colors.cardSurface,
    borderColor: Color = AppTheme.colors.borderDefault,
    borderWidth: Dp = AppTheme.dimens.borderWidth,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val border = BorderStroke(borderWidth, borderColor)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = containerColor,
            border = border,
            modifier = modifier,
            content = content,
        )
    } else {
        Surface(
            shape = shape,
            color = containerColor,
            border = border,
            modifier = modifier,
            content = content,
        )
    }
}

/** Standard hairline divider across cards, sections, and menus. */
@Composable
fun AppDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        color = AppTheme.colors.divider,
    )
}

/** Semantic pill badge used across cards, settings, and lists. */
@Composable
fun AppBadge(
    text: String,
    modifier: Modifier = Modifier,
    tone: AppBadgeTone = AppBadgeTone.PRIMARY,
) {
    val containerColor = when (tone) {
        AppBadgeTone.PRIMARY -> MaterialTheme.colorScheme.primary
        AppBadgeTone.TONAL -> MaterialTheme.colorScheme.primaryContainer
        AppBadgeTone.SECONDARY -> MaterialTheme.colorScheme.secondaryContainer
        AppBadgeTone.OVERLAY -> AppTheme.colors.overlayScrimChip
    }
    val contentColor = when (tone) {
        AppBadgeTone.PRIMARY -> MaterialTheme.colorScheme.onPrimary
        AppBadgeTone.TONAL -> MaterialTheme.colorScheme.onPrimaryContainer
        AppBadgeTone.SECONDARY -> MaterialTheme.colorScheme.onSecondaryContainer
        AppBadgeTone.OVERLAY -> MaterialTheme.colorScheme.primary
    }
    val baseModifier = modifier
        .clip(AppTheme.shapes.badge)
        .background(containerColor)
        .then(
            if (tone == AppBadgeTone.OVERLAY) {
                Modifier.border(
                    width = 0.5.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                    shape = AppTheme.shapes.badge,
                )
            } else {
                Modifier
            },
        )
        .padding(horizontal = 6.dp, vertical = 2.dp)

    Box(modifier = baseModifier) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = contentColor,
        )
    }
}

/** Monochrome filter chip with consistent shape and selected colors. */
@Composable
fun AppFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            )
        },
        shape = AppTheme.shapes.control,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = modifier,
    )
}

/** Status/alert banner for inline informational or error messages. */
@Composable
fun AppStatusBanner(
    message: String,
    modifier: Modifier = Modifier,
    tone: AppBannerTone = AppBannerTone.INFO,
) {
    AppStatusBanner(modifier = modifier, tone = tone) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = if (tone == AppBannerTone.ERROR) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onPrimaryContainer
            },
        )
    }
}

/** Status/alert banner supporting custom row content (e.g. trailing action button). */
@Composable
fun AppStatusBanner(
    modifier: Modifier = Modifier,
    tone: AppBannerTone = AppBannerTone.INFO,
    content: @Composable RowScope.() -> Unit,
) {
    val containerColor = if (tone == AppBannerTone.ERROR) {
        AppTheme.colors.dangerSurface
    } else {
        AppTheme.colors.infoSurface
    }
    val borderColor = if (tone == AppBannerTone.ERROR) {
        AppTheme.colors.dangerBorder
    } else {
        AppTheme.colors.infoBorder
    }
    Surface(
        shape = AppTheme.shapes.compactControl,
        color = containerColor,
        border = BorderStroke(AppTheme.dimens.borderWidth, borderColor),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp),
            content = content,
        )
    }
}

/** Floating pill toast shared across desktop shell and reader overlay. */
@Composable
fun AppToastPill(
    message: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = AppTheme.shapes.pill,
        color = AppTheme.colors.toastSurface,
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = AppTheme.colors.toastContent,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}

/** Sub-screen scaffold with unified back navigation and TopAppBar styling. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSubScreenScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val strings = LocalStrings.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = strings.actionGoBack,
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxSize(),
        content = content,
    )
}

/** Clickable radio option row shared across settings panes and dialogs. */
@Composable
fun AppRadioOptionRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    highlightWhenSelected: Boolean = false,
) {
    val rowModifier = modifier
        .fillMaxWidth()
        .clip(AppTheme.shapes.compactControl)
        .clickable(onClick = onClick)
        .then(
            if (highlightWhenSelected && selected) {
                Modifier.background(AppTheme.colors.selectedContainer)
            } else {
                Modifier
            },
        )
        .padding(
            horizontal = if (highlightWhenSelected) 8.dp else 0.dp,
            vertical = if (highlightWhenSelected) 6.dp else 4.dp,
        )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = rowModifier,
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(
                selectedColor = MaterialTheme.colorScheme.primary,
                unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected && !highlightWhenSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Toggle switch row with consistent title/subtitle typography. */
@Composable
fun AppSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}
