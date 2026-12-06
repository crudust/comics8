package com.comics8.shared.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.comics8.shared.ui.theme.AppTheme

/** Standardized dialog title header with optional leading icon and subtitle. */
@Composable
fun AppDialogHeader(
    title: String,
    icon: ImageVector? = null,
    subtitle: String? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(AppTheme.dimens.dialogIconSize),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Standardized modal dialog container enforcing [AppTheme] shape, surface, and header layout. */
@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    title: String,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    isDestructive: Boolean = false,
    dismissButton: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val iconTint = if (isDestructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            AppDialogHeader(
                title = title,
                icon = icon,
                subtitle = subtitle,
                iconTint = iconTint,
            )
        },
        text = content,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        shape = AppTheme.shapes.dialog,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** Confirmation/alert dialog with standardized primary/destructive and secondary actions. */
@Composable
fun AppConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    icon: ImageVector? = null,
    dismissLabel: String? = null,
    isDestructive: Boolean = false,
) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = title,
        icon = icon,
        isDestructive = isDestructive,
        confirmButton = {
            if (isDestructive) {
                AppDestructiveButton(onClick = onConfirm) {
                    Text(confirmLabel, fontWeight = FontWeight.Bold)
                }
            } else {
                AppPrimaryButton(onClick = onConfirm) {
                    Text(confirmLabel, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = if (dismissLabel != null) {
            {
                AppSecondaryButton(onClick = onDismiss) {
                    Text(dismissLabel)
                }
            }
        } else {
            null
        },
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
