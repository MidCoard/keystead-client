package top.focess.keystead.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.focess.keystead.client.SecretListItem
import top.focess.keystead.client.i18n.LocalStrings
import top.focess.keystead.client.quickMatches

@Composable
internal fun QuickAccessContent(
    logins: List<SecretListItem>,
    busy: Boolean,
    onCopy: (SecretListItem, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    var text by remember { mutableStateOf("") }
    val rows = remember(logins, text) { quickMatches(logins, text) }
    var selected by remember(rows) { mutableStateOf(0) }
    val state = rememberLazyListState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(selected, rows) {
        if (rows.isNotEmpty() && state.layoutInfo.visibleItemsInfo.none { it.index == selected }) {
            state.scrollToItem(selected)
        }
    }
    Surface(shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.widthIn(max = 580.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(strings.quickAccess, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, strings.dismiss) }
            }
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                placeholder = { Text(strings.search) }, leadingIcon = { Icon(Icons.Default.Search, null) },
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || rows.isEmpty()) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionDown -> selected = (selected + 1) % rows.size
                        Key.DirectionUp -> selected = (selected + rows.size - 1) % rows.size
                        Key.Enter, Key.NumPadEnter -> if (!busy) onCopy(rows[selected], event.isShiftPressed)
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                },
            )
            if (rows.isEmpty()) Text(strings.noMatches)
            LazyColumn(state = state, modifier = Modifier.heightIn(max = 310.dp)) {
                itemsIndexed(rows, key = { _, row -> row.id }) { i, row ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .background(
                                if (i == selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surface,
                                MaterialTheme.shapes.medium,
                            ).padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(row.username.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { onCopy(row, true) }, enabled = !busy && !row.username.isNullOrEmpty()) {
                            Text(strings.quickUsername)
                        }
                        TextButton(onClick = { onCopy(row, false) }, enabled = !busy) { Text(strings.quickPassword) }
                    }
                }
            }
            Text("↵  ${strings.quickPassword}     ⇧ ↵  ${strings.quickUsername}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
