package top.focess.keystead.client.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import top.focess.keystead.client.InspectorSecretValue
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import top.focess.keystead.client.PersonalVaultRecord
import top.focess.keystead.client.RecordComparisonStatus
import top.focess.keystead.client.i18n.Strings
import top.focess.keystead.model.SecretType
import top.focess.keystead.service.EncryptedSyncRecord

internal data class SyncFieldDiff(val name: String, val local: String, val server: String, val changed: Boolean)

internal data class SyncComparisonItem(
    val secretId: String,
    val title: String,
    val secretType: String,
    val status: RecordComparisonStatus,
    val fields: List<SyncFieldDiff>,
    val serverRecord: EncryptedSyncRecord,
)

internal fun PersonalVaultRecord.toEncryptedSyncRecord(): EncryptedSyncRecord =
    EncryptedSyncRecord(
        fingerprint,
        secretId,
        revision,
        secretType,
        encryptedProfile,
        envelope,
        deleted,
        contentKey,
    )

internal fun buildSyncDiff(local: Map<String, String>, server: Map<String, String>): List<SyncFieldDiff> {
    val names = (local.keys + server.keys).sorted()
    return names.map { name ->
        val l = local[name].orEmpty()
        val s = server[name].orEmpty()
        SyncFieldDiff(name, l, s, l != s)
    }
}

internal fun syncComparisonTypeLabel(type: String, strings: Strings): String =
    runCatching { SecretType.valueOf(type) }.getOrNull()?.let(strings::secretTypeLabel) ?: type

internal fun syncComparisonFieldValue(
    fieldName: String,
    value: String,
    deletionRecord: Boolean,
    strings: Strings,
): String {
    // Only tombstone markers are UI state. A secret whose text is "true" remains unchanged.
    if (deletionRecord && fieldName == "deleted") {
        value.toBooleanStrictOrNull()?.let { return strings.recordStateValue(it) }
    }
    return value.ifBlank { "—" }
}

internal fun privateSyncField(type: String, name: String, deletion: Boolean): Boolean =
    when {
        name == "title" -> false
        deletion && name == "deleted" -> false
        type == SecretType.LOGIN_PASSWORD.name && name in setOf("url", "username") -> false
        else -> true
    }

@Composable
internal fun SyncCompareDialog(
    items: List<SyncComparisonItem>,
    accept: Map<String, Boolean>,
    onAcceptChange: (String, Boolean) -> Unit,
    onAcceptSelected: () -> Unit,
    onCancel: () -> Unit,
    strings: Strings,
) {
    val count = items.count { accept[it.secretId] == true }
    val scroll = rememberLazyListState()
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth().heightIn(max = 620.dp),
            color = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(strings.compareSyncTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    if (items.isEmpty()) strings.compareSyncEmpty else strings.syncReviewHint,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (items.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            val select = count != items.size
                            items.forEach { onAcceptChange(it.secretId, select) }
                        }) { Text(if (count == items.size) strings.clearRecordSelection else strings.selectAllRecords) }
                        Spacer(Modifier.weight(1f))
                        Text("$count / ${items.size}", style = MaterialTheme.typography.labelLarge)
                    }
                    Box(Modifier.weight(1f, fill = false)) {
                        LazyColumn(
                            state = scroll,
                            modifier = Modifier.fillMaxWidth().padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(items, key = { it.secretId }) { item ->
                                ComparisonCard(
                                    item, accept[item.secretId] == true,
                                    { onAcceptChange(item.secretId, it) }, strings,
                                )
                            }
                        }
                        VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onCancel) { Text(strings.cancel) }
                    Spacer(Modifier.width(10.dp))
                    if (items.isNotEmpty()) {
                        Button(onClick = onAcceptSelected, enabled = count > 0) {
                            Text("${strings.compareAcceptSelected} ($count)")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComparisonCard(item: SyncComparisonItem, selected: Boolean, onSelect: (Boolean) -> Unit, strings: Strings) {
    val colors = MaterialTheme.colorScheme
    val deleted = item.serverRecord.deleted()
    val privateFields = item.fields.any { privateSyncField(item.secretType, it.name, deleted) }
    var reveal by remember(item.secretId) { mutableStateOf(false) }
    LaunchedEffect(reveal) {
        if (reveal) {
            delay(30_000)
            reveal = false
        }
    }
    Surface(
        color = if (selected) colors.primaryContainer.copy(alpha = 0.36f) else colors.surfaceVariant.copy(alpha = 0.5f),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(selected, onSelect)
                Column(Modifier.weight(1f)) {
                    Text(item.title, fontWeight = FontWeight.SemiBold)
                    val status = if (deleted) strings.syncDelete else strings.recordComparisonStatus(item.status)
                    Text(
                        "${syncComparisonTypeLabel(item.secretType, strings)} · $status",
                        color = if (deleted) colors.error else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (privateFields) TextButton(onClick = { reveal = !reveal }) {
                    Text(if (reveal) strings.hide else strings.reveal)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(strings.syncField, Modifier.weight(0.7f), style = MaterialTheme.typography.labelMedium)
                Text(strings.localBadge, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Text(strings.serverBadge, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            }
            HorizontalDivider()
            for (field in item.fields.sortedByDescending { it.changed }) {
                val masked = !reveal && privateSyncField(item.secretType, field.name, deleted)
                fun display(value: String): String =
                    if (masked && value.isNotEmpty()) InspectorSecretValue.MASKED
                    else syncComparisonFieldValue(field.name, value, deleted, strings)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        strings.secretFieldLabel(field.name),
                        modifier = Modifier.weight(0.7f),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (field.changed) FontWeight.Bold else FontWeight.Normal,
                    )
                    Text(display(field.local), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Text(
                        display(field.server),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (field.changed) colors.primary else colors.onSurfaceVariant,
                        fontWeight = if (field.changed) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}
