package top.focess.keystead.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.focess.keystead.client.ExtensionBrowser
import top.focess.keystead.client.i18n.LocalStrings

@Composable
internal fun ExtensionSetupDialog(
    folder: String,
    vaultOpen: Boolean,
    onCopy: (String) -> Boolean,
    onOpenBrowser: suspend (ExtensionBrowser) -> Boolean,
    onOpenFolder: suspend () -> Boolean,
    onPair: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var launching by remember { mutableStateOf(false) }
    var launchFailed by remember { mutableStateOf(false) }
    var folderFailed by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf<String?>(null) }
    var copyFailed by remember { mutableStateOf(false) }

    fun copy(value: String) {
        copyFailed = !onCopy(value)
        copied = if (copyFailed) null else value
    }
    LaunchedEffect(copied) {
        if (copied != null) {
            delay(2200)
            copied = null
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(max = 680.dp), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(strings.browserSetup, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold)
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, strings.closeSetup) }
                }
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SetupStep(1, strings.openExtensions) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            for (target in ExtensionBrowser.entries) {
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Button(
                                        onClick = {
                                            launching = true
                                            launchFailed = false
                                            scope.launch {
                                                try {
                                                    launchFailed = !onOpenBrowser(target)
                                                } finally {
                                                    launching = false
                                                }
                                            }
                                        },
                                        enabled = !launching,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(if (target == ExtensionBrowser.CHROME) strings.openChrome else strings.openEdge)
                                    }
                                    TextButton(onClick = { copy(target.address) }) {
                                        if (copied == target.address) {
                                            Text(strings.copiedToClipboard)
                                        } else {
                                            Icon(CopyIcon, strings.copy, Modifier.size(15.dp))
                                            Text(target.address, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                        if (launchFailed) Text(strings.browserOpenFailed, color = colors.error, style = MaterialTheme.typography.bodySmall)
                    }
                    HorizontalDivider()
                    SetupStep(2, strings.loadExtension) {
                        Text(strings.browserSetupGuide, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        SetupPath(folder)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { copy(folder) }) {
                                Text(if (copied == folder) strings.copiedToClipboard else strings.browserPath)
                            }
                            TextButton(onClick = { scope.launch { folderFailed = !onOpenFolder() } }) {
                                Text(strings.browserFolder)
                            }
                        }
                        if (folderFailed) Text(strings.browserFailure, color = colors.error)
                    }
                    HorizontalDivider()
                    SetupStep(3, strings.pairExtension) {
                        Text(
                            if (vaultOpen) strings.browserSetupPair else strings.browserLocked,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                if (copyFailed) Text(strings.browserFailure, color = colors.error)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(strings.closeSetup) }
                    if (vaultOpen) {
                        Button(onClick = onPair, modifier = Modifier.padding(start = 12.dp)) { Text(strings.browserPair) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupStep(number: Int, title: String, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(26.dp).background(colors.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Text(number.toString(), color = colors.onPrimaryContainer, style = MaterialTheme.typography.labelLarge)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}
