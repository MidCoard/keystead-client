package top.focess.keystead.client.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import top.focess.keystead.client.AutoLockTimeout
import top.focess.keystead.client.BrowserDevice
import top.focess.keystead.client.BrowserDeviceState
import top.focess.keystead.client.ExtensionBrowser
import top.focess.keystead.client.SettingsPresentation
import top.focess.keystead.client.SettingsScope
import top.focess.keystead.client.i18n.AppLocale
import top.focess.keystead.client.i18n.LocalStrings

private enum class SettingsTab { GENERAL, STORAGE }

@Composable
internal fun SettingsPanel(
    vaultFile: String,
    presentation: SettingsPresentation,
    locale: AppLocale,
    onLocaleChange: (AppLocale) -> Unit,
    autoLockTimeout: AutoLockTimeout = AutoLockTimeout.default,
    onAutoLockTimeoutChange: (AutoLockTimeout) -> Unit = {},
    settingsScope: SettingsScope,
    onSettingsScopeChange: (SettingsScope) -> Unit,
    configFilePath: String,
    pairingPending: Boolean,
    browserDevices: Map<UUID, BrowserDevice>,
    onRetryBrowser: (UUID) -> Unit,
    extensionFolder: String?,
    preparingExtension: Boolean,
    onPrepareExtension: () -> Unit,
    onDismissExtension: () -> Unit,
    onCopySetupText: (String) -> Boolean,
    onOpenBrowser: suspend (ExtensionBrowser) -> Boolean,
    onOpenExtension: suspend () -> Boolean,
    onPairBrowser: () -> Unit,
    onDisconnectBrowser: (UUID) -> Unit,
    onDeleteVaultFile: () -> Unit,
) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    var tab by remember { mutableStateOf(SettingsTab.GENERAL) }
    val connectionStatus = when {
        pairingPending -> strings.browserWaiting
        !presentation.vaultOpen -> strings.browserLocked
        browserDevices.values.any { it.state == BrowserDeviceState.AUTHORIZED } -> strings.browserConnected
        else -> null
    }
    DestinationCard {
        DestinationHeading(KeysteadDestination.SETTINGS)
        ChoiceBar(SettingsTab.entries, tab, { tab = it }) {
            if (it == SettingsTab.GENERAL) strings.generalSettings else strings.vaultStorage
        }
        if (tab == SettingsTab.GENERAL) {
            SettingGroup(strings.browserTitle, strings.browserHelp) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onPrepareExtension, enabled = !preparingExtension) { Text(strings.browserSetup) }
                    OutlinedButton(onClick = onPairBrowser, enabled = presentation.vaultOpen) { Text(strings.browserPair) }
                }
                connectionStatus?.let {
                    Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                browserDevices.entries.sortedByDescending { it.value.grant?.created }.forEach { (id, device) ->
                    val (grant, state) = device
                    val busy = state == BrowserDeviceState.RESTORING || state == BrowserDeviceState.REVOKING
                    val date = grant?.let {
                        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
                            .format(Instant.ofEpochMilli(it.created))
                    }
                    Surface(
                        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                        color = colors.surfaceVariant,
                    ) {
                        Row(Modifier.padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                                Text(
                                    listOfNotNull(grant?.browser, id.toString().take(8)).joinToString(" · "),
                                    fontWeight = FontWeight.SemiBold,
                                )
                                val label = when (state) {
                                    BrowserDeviceState.AUTHORIZED -> strings.browserAuthorized
                                    BrowserDeviceState.RESTORING -> strings.browserRestoring
                                    BrowserDeviceState.CONNECTION_UNAVAILABLE -> strings.browserUnavailable
                                    BrowserDeviceState.REVOKING -> strings.browserRevoking
                                    BrowserDeviceState.REVOKE_FAILED -> strings.browserRevokeFailed
                                    BrowserDeviceState.STORAGE_UNAVAILABLE ->
                                        if (System.getProperty("os.name").startsWith("Mac", true)) strings.browserKeychain
                                        else strings.browserStorage
                                }
                                Text(
                                    listOfNotNull(label, date).joinToString(" · "),
                                    color = if (state == BrowserDeviceState.AUTHORIZED) colors.secondary else colors.tertiary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (state.canRetry) {
                                TextButton(onClick = { onRetryBrowser(id) }) { Text(strings.browserRetry) }
                            }
                            TextButton(onClick = { onDisconnectBrowser(id) }, enabled = !busy) {
                                Text(strings.browserDisconnect, color = colors.error)
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
            SettingGroup(strings.groupLanguage, strings.languageHelp) {
                ChoiceBar(AppLocale.entries, locale, onLocaleChange) { it.nativeName }
            }
            HorizontalDivider()
            SettingGroup(strings.groupAutoLock, strings.autoLockHelp) {
                ChoiceBar(AutoLockTimeout.entries, autoLockTimeout, onAutoLockTimeoutChange) {
                    strings.autoLockMinutes(it.minutes)
                }
            }
        } else {
            SettingGroup(strings.configLocationLabel, strings.configLocationHelp) {
                ChoiceBar(SettingsScope.entries, settingsScope, onSettingsScopeChange) {
                    if (it == SettingsScope.GLOBAL) strings.configLocationGlobal else strings.configLocationVaultLocal
                }
                SetupPath(strings.configLocationPath(configFilePath))
            }
            HorizontalDivider()
            SettingGroup(strings.groupVaultFile, strings.deleteVaultFileHelp) {
                SetupPath(strings.sessionVaultFile(vaultFile))
                OutlinedButton(
                    onClick = onDeleteVaultFile,
                    enabled = presentation.canDeleteVaultFile,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                ) { Text(strings.deleteVaultFile) }
            }
            HorizontalDivider()
            SettingGroup(strings.groupAbout, strings.aboutText) {}
        }
    }
    if (extensionFolder != null) {
        ExtensionSetupDialog(
            folder = extensionFolder,
            vaultOpen = presentation.vaultOpen,
            onCopy = onCopySetupText,
            onOpenBrowser = onOpenBrowser,
            onOpenFolder = onOpenExtension,
            onPair = {
                onDismissExtension()
                onPairBrowser()
            },
            onDismiss = onDismissExtension,
        )
    }
}

@Composable
private fun SettingGroup(title: String, help: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(help, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

@Composable
internal fun SetupPath(text: String) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant) {
        SelectionContainer {
            Text(text, Modifier.padding(12.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
    }
}
