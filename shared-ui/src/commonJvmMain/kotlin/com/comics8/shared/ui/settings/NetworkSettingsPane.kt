package com.comics8.shared.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.comics8.core.app.AppUiState
import com.comics8.core.app.SharedAppController
import com.comics8.core.model.ProxyType
import com.comics8.shared.ui.components.AppDivider
import com.comics8.shared.ui.components.AppFilterChip
import com.comics8.shared.ui.components.AppOutlinedTextField
import com.comics8.shared.ui.components.AppRadioOptionRow
import com.comics8.shared.ui.components.AppSecondaryButton
import com.comics8.shared.ui.icons.Language
import com.comics8.shared.ui.theme.AppTheme
import com.comics8.shared.ui.theme.LocalStrings

@Composable
fun NetworkSettingsPane(
    state: AppUiState,
    controller: SharedAppController,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val net = state.networkSettings
    var customHost by remember(net.customProxy.host) { mutableStateOf(net.customProxy.host) }
    var customPort by remember(net.customProxy.port) { mutableStateOf(net.customProxy.port.toString()) }
    var customUser by remember(net.customProxy.username) { mutableStateOf(net.customProxy.username) }
    var customPass by remember(net.customProxy.password) { mutableStateOf(net.customProxy.password) }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        SectionTitle(title = strings.sectionNetwork, icon = Icons.Default.Language)

        SettingCard(spacedBy = 8.dp) {
            AppRadioOptionRow(
                title = strings.labelProxyDirect,
                subtitle = strings.descProxyDirect,
                selected = net.proxyType == ProxyType.DIRECT,
                onClick = { controller.setProxyType(ProxyType.DIRECT) },
            )

            AppDivider()

            AppRadioOptionRow(
                title = strings.labelProxyServer,
                subtitle = strings.descProxyServer,
                selected = net.proxyType == ProxyType.SERVER,
                onClick = { controller.setProxyType(ProxyType.SERVER) },
            )

            AppDivider()

            val isCustom = net.proxyType == ProxyType.CUSTOM_HTTP || net.proxyType == ProxyType.CUSTOM_SOCKS
            AppRadioOptionRow(
                title = strings.labelProxyCustom,
                subtitle = strings.descProxyCustom,
                selected = isCustom,
                onClick = {
                    if (!isCustom) controller.setProxyType(ProxyType.CUSTOM_HTTP)
                },
            )

            if (isCustom) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 4.dp),
                ) {
                    Text(
                        text = strings.labelProxyProtocol,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        AppFilterChip(
                            selected = net.proxyType == ProxyType.CUSTOM_HTTP,
                            onClick = { controller.setProxyType(ProxyType.CUSTOM_HTTP) },
                            label = "HTTP",
                        )
                        AppFilterChip(
                            selected = net.proxyType == ProxyType.CUSTOM_SOCKS,
                            onClick = { controller.setProxyType(ProxyType.CUSTOM_SOCKS) },
                            label = "SOCKS5",
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        AppOutlinedTextField(
                            value = customHost,
                            onValueChange = {
                                customHost = it
                                val portInt = customPort.toIntOrNull() ?: net.customProxy.port
                                controller.setCustomProxy(net.customProxy.copy(host = it.trim(), port = portInt))
                            },
                            label = { Text(strings.labelProxyHost) },
                            placeholder = { Text("127.0.0.1") },
                            singleLine = true,
                            modifier = Modifier.weight(2f),
                        )
                        AppOutlinedTextField(
                            value = customPort,
                            onValueChange = {
                                customPort = it.filter { c -> c.isDigit() }
                                val portInt = customPort.toIntOrNull()
                                if (portInt != null && portInt in 1..65535) {
                                    controller.setCustomProxy(net.customProxy.copy(host = customHost.trim(), port = portInt))
                                }
                            },
                            label = { Text(strings.labelProxyPort) },
                            placeholder = { Text("1080") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        AppOutlinedTextField(
                            value = customUser,
                            onValueChange = {
                                customUser = it
                                controller.setCustomProxy(net.customProxy.copy(username = it.trim()))
                            },
                            label = { Text(strings.labelProxyUser) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        AppOutlinedTextField(
                            value = customPass,
                            onValueChange = {
                                customPass = it
                                controller.setCustomProxy(net.customProxy.copy(password = it))
                            },
                            label = { Text(strings.labelProxyPassword) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            AppDivider()

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                val proxyTestMsg = state.proxyTestResult
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.actionTestProxy,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (proxyTestMsg != null) {
                        Text(
                            text = proxyTestMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (state.proxyTestSuccess) {
                                true -> MaterialTheme.colorScheme.primary
                                false -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
                AppSecondaryButton(
                    onClick = { controller.testProxyConnection(strings) },
                    enabled = !state.proxyTesting,
                ) {
                    if (state.proxyTesting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(AppTheme.dimens.buttonIconSize),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(strings.actionTestConnection)
                    }
                }
            }
        }
    }
}
