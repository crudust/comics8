package com.comics8.shared.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.comics8.core.app.SharedAppController
import com.comics8.shared.ui.LocalPlatformUiBridge
import com.comics8.shared.ui.components.AppBannerTone
import com.comics8.shared.ui.components.AppCard
import com.comics8.shared.ui.components.AppDialog
import com.comics8.shared.ui.components.AppOutlinedTextField
import com.comics8.shared.ui.components.AppPrimaryButton
import com.comics8.shared.ui.components.AppSecondaryButton
import com.comics8.shared.ui.components.AppStatusBanner
import com.comics8.shared.ui.components.AppTextButton
import com.comics8.shared.ui.components.StyledDropdownMenu
import com.comics8.shared.ui.components.StyledDropdownMenuItem
import com.comics8.shared.ui.icons.CloudSync
import com.comics8.shared.ui.icons.ContentCopy
import com.comics8.shared.ui.icons.Devices
import com.comics8.shared.ui.theme.AppTheme
import com.comics8.shared.ui.theme.LocalStrings
import kotlinx.coroutines.delay

@Composable
fun SectionTitle(title: String, icon: ImageVector) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun SettingCard(
    modifier: Modifier = Modifier,
    padding: Dp = AppTheme.dimens.cardPadding,
    spacedBy: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    AppCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(padding),
            verticalArrangement = if (spacedBy > 0.dp) Arrangement.spacedBy(spacedBy) else Arrangement.Top,
            content = content,
        )
    }
}

@Composable
fun SettingsCategoryCard(
    title: String,
    summary: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AppCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(AppTheme.dimens.cardPadding),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (summary.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun <T> SettingDropdownRow(
    title: String,
    subtitle: String? = null,
    selectedOption: T,
    options: List<T>,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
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

        Box {
            Surface(
                shape = AppTheme.shapes.compactControl,
                color = AppTheme.colors.fieldBackground,
                border = BorderStroke(AppTheme.dimens.borderWidth, AppTheme.colors.borderStrong),
                modifier = Modifier
                    .clip(AppTheme.shapes.compactControl)
                    .clickable { expanded = true },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = optionLabel(selectedOption),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            StyledDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                options.forEach { opt ->
                    StyledDropdownMenuItem(
                        text = optionLabel(opt),
                        selected = opt == selectedOption,
                        onClick = {
                            onSelect(opt)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun PairingCodeDialog(
    controller: SharedAppController,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    val bridge = LocalPlatformUiBridge.current
    var code by remember { mutableStateOf("") }
    var timeLeftSeconds by remember { mutableStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isCopied by remember { mutableStateOf(false) }

    fun loadCode() {
        isLoading = true
        errorMessage = null
        isCopied = false
        controller.requestPairingCode { result ->
            isLoading = false
            if (result.success && result.code.isNotBlank()) {
                code = result.code
                timeLeftSeconds = result.expiresInSeconds
            } else {
                errorMessage = result.message ?: strings.msgPairingCodeIssueFailed
            }
        }
    }

    LaunchedEffect(Unit) {
        loadCode()
    }

    LaunchedEffect(timeLeftSeconds) {
        if (timeLeftSeconds > 0) {
            delay(1000L)
            timeLeftSeconds--
        }
    }

    AppDialog(
        onDismissRequest = onDismiss,
        title = strings.titlePairNewDevice,
        icon = Icons.Default.Devices,
        confirmButton = {
            AppPrimaryButton(onClick = { loadCode() }, enabled = !isLoading) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(AppTheme.dimens.buttonIconSize),
                )
                Spacer(Modifier.width(6.dp))
                Text(strings.actionIssueNewCode)
            }
        },
        dismissButton = {
            AppSecondaryButton(onClick = onDismiss) {
                Text(strings.actionClose)
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = strings.hintPairingCodeGuide,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val currentError = errorMessage
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else if (currentError != null) {
                AppStatusBanner(
                    message = currentError,
                    tone = AppBannerTone.ERROR,
                )
            } else {
                val formattedCode = if (code.length == 6) "${code.substring(0, 3)} ${code.substring(3)}" else code

                AppCard(
                    containerColor = AppTheme.colors.selectedContainer,
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Text(
                            text = formattedCode,
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                            letterSpacing = 4.sp,
                        )
                        Spacer(Modifier.height(6.dp))
                        val minutes = timeLeftSeconds / 60
                        val seconds = timeLeftSeconds % 60
                        val timerText = if (timeLeftSeconds > 0) {
                            strings.labelPairingTimeLeft(minutes, seconds)
                        } else {
                            strings.errorPairingCodeExpired
                        }
                        Text(
                            text = timerText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (timeLeftSeconds > 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppTextButton(
                        onClick = {
                            bridge.copyToClipboard("Pairing Code", code)
                            bridge.showToast(strings.msgCopiedToClipboard)
                            isCopied = true
                        },
                    ) {
                        Icon(
                            imageVector = if (isCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(AppTheme.dimens.buttonIconSize),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isCopied) strings.msgCopiedToClipboard else strings.actionCopyCode,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ConnectDeviceDialog(
    controller: SharedAppController,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    val bridge = LocalPlatformUiBridge.current
    var pairingCodeInput by remember { mutableStateOf("") }
    var recoveryKeyInput by remember { mutableStateOf("") }
    var useRecoveryKeyMode by remember { mutableStateOf(false) }
    var isConnecting by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    AppDialog(
        onDismissRequest = onDismiss,
        title = if (useRecoveryKeyMode) strings.titleConnectWithMasterKey else strings.titleImportExistingData,
        icon = Icons.Default.CloudSync,
        confirmButton = {
            AppPrimaryButton(
                onClick = {
                    isConnecting = true
                    statusMessage = null
                    isError = false
                    if (!useRecoveryKeyMode) {
                        controller.confirmPairingCode(pairingCodeInput) { result ->
                            isConnecting = false
                            if (result.success) {
                                bridge.showToast(strings.msgDataImportSuccess)
                                onDismiss()
                            } else {
                                isError = true
                                statusMessage = result.message ?: strings.msgDataImportFailed
                            }
                        }
                    } else {
                        val key = recoveryKeyInput.trim()
                        if (key.isNotBlank()) {
                            controller.restoreWithMasterKey(key) { result ->
                                isConnecting = false
                                if (result.success) {
                                    bridge.showToast(strings.msgDataImportSuccess)
                                    onDismiss()
                                } else {
                                    isError = true
                                    statusMessage = result.message.ifBlank { strings.msgDataImportFailed }
                                }
                            }
                        } else {
                            isConnecting = false
                            isError = true
                            statusMessage = strings.msgInvalidMasterKey
                        }
                    }
                },
                enabled = !isConnecting && (if (!useRecoveryKeyMode) pairingCodeInput.length == 6 else recoveryKeyInput.isNotBlank()),
            ) {
                if (isConnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(AppTheme.dimens.buttonIconSize),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(strings.statusConnecting)
                } else {
                    Text(strings.actionImportData)
                }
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!useRecoveryKeyMode) {
                Text(
                    text = strings.hintInput6DigitCode,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                AppOutlinedTextField(
                    value = pairingCodeInput,
                    onValueChange = { input ->
                        pairingCodeInput = input.filter { ch -> ch.isDigit() }.take(6)
                    },
                    placeholder = { Text(strings.placeholder6DigitCode, style = MaterialTheme.typography.bodyMedium) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppTextButton(onClick = { useRecoveryKeyMode = true }) {
                        Text(strings.actionSwitchToMasterKeyMode, style = MaterialTheme.typography.labelSmall)
                    }
                }
            } else {
                Text(
                    text = strings.hintMasterKeyGuide,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                AppOutlinedTextField(
                    value = recoveryKeyInput,
                    onValueChange = { recoveryKeyInput = it.trim().uppercase() },
                    placeholder = { Text(strings.placeholderMasterKey, style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AppTextButton(onClick = { useRecoveryKeyMode = false }) {
                        Text(strings.actionSwitchToPairingCodeMode, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            val currentStatus = statusMessage
            if (currentStatus != null) {
                AppStatusBanner(
                    message = currentStatus,
                    tone = if (isError) AppBannerTone.ERROR else AppBannerTone.INFO,
                )
            }
        }
    }
}
