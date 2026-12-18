package dev.dotsuite.ghostboard.feature.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dotsuite.ghostboard.core.data.ClipItem
import dev.dotsuite.ghostboard.core.data.HistoryRepository
import dev.dotsuite.ghostboard.core.ui.GhostBadge
import dev.dotsuite.ghostboard.core.ui.GhostCard
import dev.dotsuite.ghostboard.core.ui.GhostColors
import dev.dotsuite.ghostboard.core.ui.GhostOutlinedButton
import dev.dotsuite.ghostboard.core.ui.GhostText
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

private const val COLLAPSED_LINES = 5

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(
    history: HistoryRepository,
    onCopy: (String) -> Unit,
    onSendToVault: (ClipItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items by history.items.collectAsState()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var tagFilter by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val tags = remember(items) { items.flatMap { it.tags }.distinct().sorted() }
    val visible = remember(items, query, tagFilter) {
        items.filter { item ->
            (tagFilter == null || tagFilter in item.tags) &&
                (query.isBlank() || item.text.contains(query.trim(), ignoreCase = true))
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.search_history)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().testTag("history_search"),
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.history_stats, items.size, items.count { it.pinned }),
                style = GhostText.Meta,
                modifier = Modifier.weight(1f),
            )
            if (items.any { !it.pinned }) {
                GhostOutlinedButton(
                    onClick = { confirmClear = true },
                    danger = true,
                    modifier = Modifier.testTag("clear_history"),
                ) {
                    Text(stringResource(R.string.clear_history))
                }
            }
        }
        if (tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tags.forEach { tag ->
                    FilterChip(
                        selected = tagFilter == tag,
                        onClick = { tagFilter = if (tagFilter == tag) null else tag },
                        label = { Text(isolated(tag)) },
                    )
                }
            }
        }
        if (visible.isEmpty()) {
            Text(
                stringResource(if (items.isEmpty()) R.string.history_empty else R.string.history_no_results),
                modifier = Modifier.padding(vertical = 24.dp).testTag("history_empty"),
            )
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
            items(visible, key = { it.id }) { item ->
                ClipCard(
                    item = item,
                    onCopy = { onCopy(item.text) },
                    onTogglePin = { scope.launch { history.setPinned(item.id, !item.pinned) } },
                    onSendToVault = { onSendToVault(item) },
                    onDelete = { scope.launch { history.delete(item.id) } },
                )
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.clear_history_title)) },
            text = { Text(stringResource(R.string.clear_history_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        scope.launch { history.clearUnpinned() }
                    },
                    modifier = Modifier.testTag("clear_history_confirm"),
                ) {
                    Text(stringResource(R.string.clear_history), color = GhostColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClipCard(
    item: ClipItem,
    onCopy: () -> Unit,
    onTogglePin: () -> Unit,
    onSendToVault: () -> Unit,
    onDelete: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val time = remember(item.updatedAtMs) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(item.updatedAtMs))
    }
    GhostCard(pinned = item.pinned, modifier = Modifier.fillMaxWidth().testTag("clip")) {
        Column(modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostBadge(stringResource(R.string.badge_text))
                Text(time, style = GhostText.Meta, modifier = Modifier.weight(1f))
                CardAction("📌", R.string.pin, dimmed = !item.pinned, tag = "clip_pin", onClick = onTogglePin)
                CardAction("🔐", R.string.send_to_vault, tag = "clip_vault", onClick = onSendToVault)
                CardAction("✕", R.string.delete, tag = "clip_delete", onClick = onDelete)
            }
            Text(
                text = item.text,
                style = GhostText.Item,
                maxLines = if (expanded) Int.MAX_VALUE else COLLAPSED_LINES,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(vertical = 8.dp)
                    .testTag("clip_text"),
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    item.tags.forEach { GhostBadge(isolated(it), color = GhostColors.Muted) }
                }
                TextButton(onClick = onCopy, modifier = Modifier.testTag("clip_copy")) {
                    Text(stringResource(R.string.copy))
                }
            }
        }
    }
}

@Composable
private fun CardAction(symbol: String, label: Int, dimmed: Boolean = false, tag: String, onClick: () -> Unit) {
    val description = stringResource(label)
    TextButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
        Text(
            symbol,
            color = GhostColors.Muted,
            // Emoji ignore text color, so an unpinned pin is shown by fading it.
            modifier = Modifier
                .alpha(if (dimmed) DIMMED_ALPHA else 1f)
                .semantics { contentDescription = description },
        )
    }
}

/** Keeps `#tag` in order inside an Arabic layout. */
private fun isolated(tag: String) = "\u2066$tag\u2069"

private const val DIMMED_ALPHA = 0.35f
