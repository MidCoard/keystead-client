package top.focess.keystead.client.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.focess.keystead.client.SyncRecordSelection
import top.focess.keystead.client.SyncRecordChoice
import top.focess.keystead.client.ConflictAssessment
import top.focess.keystead.client.PersonalVaultRecordInventory
import top.focess.keystead.client.RecordComparisonEntry
import top.focess.keystead.client.RecordComparisonStatus
import top.focess.keystead.client.ServerAvailability
import top.focess.keystead.client.SyncFormModel
import top.focess.keystead.client.i18n.LocalStrings
import top.focess.keystead.model.SecretType

@Composable
internal fun SyncPanel(
    busy: Boolean = false,
    vaultOpen: Boolean,
    authenticated: Boolean,
    serverAvailability: ServerAvailability,
    username: String,
    onOpenAccount: () -> Unit,
    onCheckServer: () -> Unit,
    onPull: () -> Unit,
    onUploadSelected: (Set<String>) -> Unit,
    onRequestRemoveSelected: (Set<String>) -> Unit,
    onRefreshRecords: () -> Unit,
    onPullAndRetry: () -> Unit,
    onDismissConflict: () -> Unit,
    conflictAssessment: ConflictAssessment?,
    recordInventory: PersonalVaultRecordInventory?,
    localRecordTitles: Map<String, String>,
) {
    val strings = LocalStrings.current
    val serverAvailable = serverAvailability.isOnline
    val serverReady = SyncFormModel.canUseServer(authenticated, serverAvailable)

    val canSync = vaultOpen && serverReady && recordInventory?.vaultMismatch != true && !busy
    val entries = recordInventory?.comparisons.orEmpty()
    val downloads = entries.count { it.canReviewDownload }
    DestinationCard(Modifier.widthIn(max = 1100.dp).fillMaxWidth().fillMaxHeight()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(strings.serverSync, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (authenticated) {
                    Text(
                        strings.signedInAs(username),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (authenticated) {
                OutlinedButton(onClick = onRefreshRecords, enabled = !busy && serverReady) {
                    Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.refresh)
                }
                Button(onClick = onPull, enabled = canSync && downloads > 0) {
                    Text("${strings.syncReview} ($downloads)")
                }
            }
        }
        ActionProgress(busy)
        if (!serverAvailable) ConnectedAvailabilityNotice(serverAvailability, onCheckServer)
        if (!authenticated) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                Icon(SyncIcon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                Text(strings.syncNotSignedInHelp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = onOpenAccount) { Text(strings.signIn) }
            }
            return@DestinationCard
        }
        conflictAssessment?.let { assessment ->
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        assessment.title,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        assessment.message,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    assessment.warning?.let {
                        Text(
                            it,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (assessment.canAutoRecover) {
                            Button(
                                onClick = onPullAndRetry,
                                enabled = canSync,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(strings.pullAndRetry)
                            }
                        } else {
                            Button(
                                onClick = onPull,
                                enabled = canSync,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(strings.pullLatest)
                            }
                        }
                        OutlinedButton(
                            onClick = onDismissConflict,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(strings.dismiss)
                        }
                    }
                }
            }
        }

        if (recordInventory == null) {
            if (serverReady && !busy) Text(strings.syncStart)
            return@DestinationCard
        }
        RecordInventory(
            inventory = recordInventory,
            actionsEnabled = canSync,
            serverActionsEnabled = serverReady && !busy,
            localRecordTitles = localRecordTitles,
            onUploadSelected = onUploadSelected,
            onRequestRemoveSelected = onRequestRemoveSelected,
        )
    }
}

private enum class RecordFilter { ALL, DIFFERENCES, MATCHED }

@Composable
private fun ColumnScope.RecordInventory(
    inventory: PersonalVaultRecordInventory,
    actionsEnabled: Boolean,
    serverActionsEnabled: Boolean,
    localRecordTitles: Map<String, String>,
    onUploadSelected: (Set<String>) -> Unit,
    onRequestRemoveSelected: (Set<String>) -> Unit,
) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val entries = inventory.comparisons
    if (entries == null) {
        Text(strings.unlockVaultToCompare)
        return
    }
    val titles = remember(inventory, localRecordTitles) { inventory.serverTitles + localRecordTitles }
    val matched = entries.count { it.status == RecordComparisonStatus.MATCHED }
    var filter by remember { mutableStateOf(RecordFilter.ALL) }
    var search by remember { mutableStateOf("") }
    val filtered = remember(entries, titles, filter, search) {
        val term = search.trim()
        entries.filter { entry ->
            val same = entry.status == RecordComparisonStatus.MATCHED
            val visible = when (filter) {
                RecordFilter.ALL -> true
                RecordFilter.DIFFERENCES -> !same
                RecordFilter.MATCHED -> same
            }
            visible && (term.isEmpty() || titles[entry.secretId]?.contains(term, ignoreCase = true) == true ||
                entry.recordHash.contains(term, ignoreCase = true))
        }.sortedWith(compareBy({ it.status == RecordComparisonStatus.MATCHED }, { titles[it.secretId]?.lowercase() }))
    }
    val choices = remember(filtered, inventory.vaultMismatch) {
        filtered.map { entry ->
            SyncRecordChoice(
                entry.secretId,
                canUpload = !inventory.vaultMismatch && entry.canUpload,
                canRemoveFromServer = entry.serverRevision != null,
            )
        }
    }
    var selection by remember(inventory, filter, search) { mutableStateOf(SyncRecordSelection()) }
    val upload = remember(selection, choices) { selection.uploadableIds(choices) }
    val scroll = rememberLazyListState()
    LaunchedEffect(filter, search) { scroll.scrollToItem(0) }
    if (inventory.vaultMismatch) {
        Surface(color = colors.errorContainer, shape = MaterialTheme.shapes.small) {
            Text(
                strings.personalVaultMismatch(inventory.serverFingerprint.orEmpty(), inventory.localFingerprint.orEmpty()),
                modifier = Modifier.padding(12.dp),
                color = colors.onErrorContainer,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    if (inventory.invalidRemoteRecords > 0) {
        Text(strings.invalidRemoteHistory(inventory.invalidRemoteRecords), color = colors.error)
    }
    if (inventory.legacyRemoteRecords > 0) {
        Text(strings.legacyRemoteHistory(inventory.legacyRemoteRecords), color = colors.onSurfaceVariant)
    }
    if (entries.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(strings.syncEmpty) }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        RecordFilter.entries.forEach { mode ->
            val label = when (mode) {
                RecordFilter.ALL -> "${strings.all}  ${entries.size}"
                RecordFilter.DIFFERENCES -> "${strings.syncChanges}  ${entries.size - matched}"
                RecordFilter.MATCHED -> "${strings.recordComparisonStatus(RecordComparisonStatus.MATCHED)}  $matched"
            }
            KeysteadChoiceChip(selected = mode == filter, onClick = { filter = mode }) { Text(label) }
        }
        Spacer(Modifier.weight(1f))
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            singleLine = true,
            modifier = Modifier.widthIn(max = 256.dp),
            shape = MaterialTheme.shapes.medium,
            leadingIcon = { Icon(Icons.Default.Search, null) },
            placeholder = { Text(strings.syncSearch, style = MaterialTheme.typography.bodyMedium) },
            trailingIcon = {
                if (search.isNotEmpty()) {
                    IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, strings.clear) }
                }
            },
        )
    }
    Surface(color = colors.surfaceVariant, shape = MaterialTheme.shapes.small) {
        Row(
            Modifier.fillMaxWidth().padding(start = 48.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(strings.syncRecord, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            Text(strings.localBadge, Modifier.width(80.dp), style = MaterialTheme.typography.labelMedium)
            Text(strings.serverBadge, Modifier.width(80.dp), style = MaterialTheme.typography.labelMedium)
            Text(strings.syncStatus, Modifier.width(210.dp), style = MaterialTheme.typography.labelMedium)
        }
    }
    Box(Modifier.fillMaxSize().weight(1f)) {
        if (filtered.isEmpty()) {
            Text(
                if (search.isBlank() && matched == entries.size) strings.syncAllMatched else strings.noMatches,
                Modifier.align(Alignment.Center),
                color = colors.onSurfaceVariant,
            )
        }
        val groups = remember(filtered) { filtered.groupBy { it.secretType } }
        LazyColumn(Modifier.fillMaxSize().padding(end = 10.dp), state = scroll) {
            val types = SecretType.entries.map { it.name }
            for (type in types + (groups.keys - types.toSet()).sorted()) {
                val records = groups[type] ?: continue
                item("type-$type") {
                    Text(
                        "${secretTypeLabel(type)}  ·  ${records.size}",
                        Modifier.padding(start = 12.dp, top = 12.dp, bottom = 6.dp),
                        color = colors.primary,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                items(records, key = { it.secretId }) { entry ->
                    RecordRow(
                        entry = entry,
                        title = titles[entry.secretId] ?: "${secretTypeLabel(type)} · ${entry.recordHash.take(8)}",
                        otherVault = inventory.vaultMismatch && entry.serverRevision != null,
                        selected = entry.secretId in upload,
                        canSelect = actionsEnabled,
                        onToggle = { selection = selection.toggle(entry.secretId) },
                        onRemove = { onRequestRemoveSelected(setOf(entry.secretId)) },
                        canRemove = serverActionsEnabled,
                    )
                }
            }
            if (filtered.isNotEmpty() && inventory.remoteHistory.isNotEmpty()) {
                item("history") {
                    val count = entries.count { it.serverRevision != null }
                    Text(
                        strings.remoteRecordSummary(inventory.remoteHistory.size, count),
                        Modifier.padding(top = 16.dp),
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    inventory.serverFingerprint?.let {
                        SelectionContainer { Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
    HorizontalDivider(color = colors.outlineVariant)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            when {
                inventory.vaultMismatch -> strings.otherVaultBadge
                matched == entries.size -> strings.syncUpToDate
                upload.isNotEmpty() -> strings.syncUploadWarning
                choices.any { it.canUpload } -> strings.syncUploadHint
                filtered.any { it.canReviewDownload } -> strings.syncDownloadHint
                else -> ""
            },
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        if (upload.isNotEmpty()) {
            TextButton(onClick = { selection = selection.clear() }) { Text(strings.clearRecordSelection) }
        }
        Button(onClick = { onUploadSelected(upload) }, enabled = actionsEnabled && upload.isNotEmpty()) {
            Text(strings.uploadSelectedRecords(upload.size))
        }
    }
}

@Composable
private fun RecordRow(
    entry: RecordComparisonEntry,
    title: String,
    otherVault: Boolean,
    selected: Boolean,
    canSelect: Boolean,
    onToggle: () -> Unit,
    canRemove: Boolean,
    onRemove: () -> Unit,
) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    val accent = when (entry.status) {
        RecordComparisonStatus.MATCHED -> colors.secondary
        RecordComparisonStatus.LOCAL_ONLY, RecordComparisonStatus.LOCAL_NEWER -> colors.primary
        RecordComparisonStatus.SERVER_ONLY, RecordComparisonStatus.SERVER_NEWER -> colors.tertiary
        else -> colors.error
    }
    Surface(
        color = if (selected) colors.primaryContainer.copy(alpha = 0.44f) else colors.surface,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (entry.canUpload && !otherVault) {
                Checkbox(selected, { onToggle() }, enabled = canSelect, modifier = Modifier.width(48.dp))
            } else Spacer(Modifier.width(48.dp))
            Text(
                title, Modifier.weight(1f).clickable { expanded = !expanded }.padding(vertical = 14.dp, horizontal = 2.dp),
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium,
            )
            Revision(entry.localRevision, entry.localDeleted)
            Revision(entry.serverRevision, entry.serverDeleted)
            Box(Modifier.width(166.dp)) {
                Surface(shape = MaterialTheme.shapes.small, color = accent.copy(alpha = 0.10f)) {
                    Text(
                        if (otherVault) strings.otherVaultBadge else strings.recordComparisonStatus(entry.status),
                        Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        color = if (otherVault) colors.error else accent,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            IconButton(onClick = { expanded = !expanded }, modifier = Modifier.width(44.dp)) {
                Icon(
                    if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    if (expanded) strings.hideSyncDetails else strings.showSyncDetails,
                )
            }
        }
    }
    if (expanded) {
        Column(Modifier.fillMaxWidth().padding(start = 48.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, fontWeight = FontWeight.SemiBold)
                    HashEvidenceRow(strings.recordIdentifierHash, entry.recordHash)
                    if (entry.localRevision != null) {
                        HashEvidenceRow(
                            "${strings.localBadge} · ${strings.revisionLabel}",
                            entry.localRevision.toString(),
                        )
                        HashEvidenceRow(
                            "${strings.localBadge} · ${strings.recordStateLabel}",
                            strings.recordStateValue(entry.localDeleted),
                        )
                        HashEvidenceRow(
                            strings.localProfileCiphertextHash,
                            entry.localProfileCiphertextHash,
                        )
                        HashEvidenceRow(
                            strings.localEnvelopeCiphertextHash,
                            entry.localEnvelopeCiphertextHash,
                        )
                    }
                    if (entry.serverRevision != null) {
                        HashEvidenceRow(
                            "${strings.serverBadge} · ${strings.revisionLabel}",
                            entry.serverRevision.toString(),
                        )
                        HashEvidenceRow(
                            "${strings.serverBadge} · ${strings.recordStateLabel}",
                            strings.recordStateValue(entry.serverDeleted),
                        )
                        Text(
                            strings.serverSequence(entry.serverSequence),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        HashEvidenceRow(
                            strings.serverAdvertisedContentHash,
                            entry.serverAdvertisedContentHash,
                        )
                        HashEvidenceRow(strings.serverComputedContentHash, entry.serverContentHash)
                        HashEvidenceRow(
                            strings.serverProfileCiphertextHash,
                            entry.serverProfileCiphertextHash,
                        )
                        HashEvidenceRow(
                            strings.serverEnvelopeCiphertextHash,
                            entry.serverEnvelopeCiphertextHash,
                        )
                    }
                }
            }
            if (entry.serverRevision != null) {
                TextButton(onClick = onRemove, enabled = canRemove, colors = ButtonDefaults.textButtonColors(contentColor = colors.error)) {
                    Text(strings.removeServerCopy)
                }
            }
        }
    }
    HorizontalDivider(color = colors.outlineVariant)
}

@Composable
private fun Revision(revision: Long?, deleted: Boolean?) {
    Text(
        if (deleted == true) LocalStrings.current.recordStateValue(true) else revision?.let { "v$it" } ?: "—",
        Modifier.width(80.dp),
        color = if (deleted == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun HashEvidenceRow(label: String, value: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            value ?: "—",
            modifier = Modifier.fillMaxWidth(),
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun secretTypeLabel(value: String): String {
    val strings = LocalStrings.current
    val type = runCatching { SecretType.valueOf(value) }.getOrNull()
    return type?.let(strings::secretTypeLabel) ?: value
}
