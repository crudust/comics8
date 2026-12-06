package com.comics8.shared.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.comics8.core.source.SourceType
import com.comics8.core.source.network.NetworkProtocol
import com.comics8.core.source.network.NetworkSourceConfig
import com.comics8.shared.ui.theme.LocalStrings

@Composable
fun NetworkSourceDialog(
    draft: NetworkSourceConfig,
    testing: Boolean,
    testMessage: String?,
    testSucceeded: Boolean,
    onChange: (NetworkSourceConfig) -> Unit,
    onTest: () -> Unit,
    onRegister: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    val isSmb = draft.protocol == NetworkProtocol.SMB
    AppDialog(
        onDismissRequest = onDismiss,
        title = if (isSmb) strings.titleAddSmb else strings.titleAddWebDav,
        icon = if (isSmb) SourceType.SMB.icon() else SourceType.WEBDAV.icon(),
        confirmButton = {
            AppPrimaryButton(onClick = onRegister, enabled = testSucceeded && !testing) {
                Text(strings.actionRegister)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppSecondaryButton(onClick = onTest, enabled = !testing) {
                    Text(strings.actionTestConnection)
                }
                AppTextButton(onClick = onDismiss) {
                    Text(strings.actionCancel)
                }
            }
        },
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.verticalScroll(rememberScrollState()),
        ) {
            NetworkDialogField(strings.labelName, draft.name) { onChange(draft.copy(name = it)) }
            if (isSmb) {
                NetworkDialogField(strings.labelServerAddress, draft.host, strings.placeholderServerAddressExample) {
                    onChange(draft.copy(host = it))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppOutlinedTextField(
                        value = if (draft.port == 0) "" else draft.port.toString(),
                        onValueChange = { value ->
                            if (value.all(Char::isDigit)) onChange(draft.copy(port = value.toIntOrNull() ?: 0))
                        },
                        label = { Text(strings.labelPort) },
                        singleLine = true,
                        modifier = Modifier.weight(0.35f),
                    )
                    AppOutlinedTextField(
                        value = draft.share,
                        onValueChange = { onChange(draft.copy(share = it)) },
                        label = { Text(strings.labelShareName) },
                        singleLine = true,
                        modifier = Modifier.weight(0.65f),
                    )
                }
                NetworkDialogField(strings.labelFolderPathOptional, draft.path, strings.placeholderComicsExample) {
                    onChange(draft.copy(path = it))
                }
                NetworkDialogField(strings.labelDomainOptional, draft.domain) { onChange(draft.copy(domain = it)) }
            } else {
                NetworkDialogField(strings.labelWebDavUrl, draft.url, "https://example.com/dav/comics/") {
                    onChange(draft.copy(url = it))
                }
            }
            NetworkDialogField(strings.labelUsernameOptional, draft.username) { onChange(draft.copy(username = it)) }
            AppOutlinedTextField(
                value = draft.password,
                onValueChange = { onChange(draft.copy(password = it)) },
                label = { Text(strings.labelPasswordOptional) },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (testing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = strings.statusCheckingConnection,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (testMessage != null) {
                AppStatusBanner(
                    message = testMessage,
                    tone = if (testSucceeded) AppBannerTone.INFO else AppBannerTone.ERROR,
                )
            }
        }
    }
}

@Composable
private fun NetworkDialogField(
    label: String,
    value: String,
    placeholder: String = "",
    onChange: (String) -> Unit,
) {
    AppOutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = if (placeholder.isBlank()) null else ({ Text(placeholder) }),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}
