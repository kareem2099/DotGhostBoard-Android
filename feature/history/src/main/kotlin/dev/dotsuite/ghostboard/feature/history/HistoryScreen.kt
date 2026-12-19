package dev.dotsuite.ghostboard.feature.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dotsuite.ghostboard.core.data.ClipItem
import dev.dotsuite.ghostboard.core.data.HistoryRepository
import dev.dotsuite.ghostboard.core.ui.GhostBadge
import dev.dotsuite.ghostboard.core.ui.GhostCard
import dev.dotsuite.ghostboard.core.ui.GhostColors
import dev.dotsuite.ghostboard.core.ui.GhostEmptyState
import dev.dotsuite.ghostboard.core.ui.GhostIcons
import dev.dotsuite.ghostboard.core.ui.GhostSearchField
import dev.dotsuite.ghostboard.core.ui.GhostText
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay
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
    val pinnedCount = remember(items) { items.count { it.pinned } }
    val visible = remember(items, query, tagFilter) {
        items.filter { item ->
            (tagFilter == null || tagFilter in item.tags) &&
                (query.isBlank() || item.text.contains(query.trim(), ignoreCase = true))
        }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GhostSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.search_history),
            clearDescription = stringResource(R.string.cancel),
            modifier = Modifier.testTag("history_search"),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = stringResource(R.string.history_stats, items.size),
                    style = GhostText.Meta,
                )
                if (pinnedCount > 0) {
                    Icon(
                        imageVector = GhostIcons.PinFilled,
                        contentDescription = null,
                        tint = GhostColors.Pin,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = pinnedCount.toString(),
                        style = GhostText.Meta.copy(color = GhostColors.Pin),
                    )
                }
            }
            if (items.any { !it.pinned }) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = GhostColors.DangerDark,
                    border = BorderStroke(1.dp, GhostColors.DangerBorder),
                    modifier = Modifier
                        .clickable { confirmClear = true }
                        .testTag("clear_history"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(GhostIcons.Trash, contentDescription = null, tint = GhostColors.Danger, modifier = Modifier.size(14.dp))
                        Text(
                            text = stringResource(R.string.clear_history),
                            color = GhostColors.Danger,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
        if (tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tags.forEach { tag ->
                    val selected = tagFilter == tag
                    FilterChip(
                        selected = selected,
                        onClick = { tagFilter = if (selected) null else tag },
                        label = { Text(isolated(tag), fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = GhostColors.Card,
                            labelColor = GhostColors.Muted,
                            selectedContainerColor = GhostColors.GreenDark,
                            selectedLabelColor = GhostColors.Green,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = GhostColors.CardBorder,
                            selectedBorderColor = GhostColors.GreenBorder,
                        ),
                    )
                }
            }
        }
        if (visible.isEmpty()) {
            GhostEmptyState(
                icon = if (items.isEmpty()) GhostIcons.Clipboard else GhostIcons.Search,
                message = stringResource(if (items.isEmpty()) R.string.history_empty else R.string.history_no_results),
                textModifier = Modifier.testTag("history_empty"),
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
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
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = GhostColors.CardElevated,
            title = { Text(stringResource(R.string.clear_history_title)) },
            text = { Text(stringResource(R.string.clear_history_body), color = GhostColors.Muted) },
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
    var justCopied by remember { mutableStateOf(false) }
    LaunchedEffect(justCopied) {
        if (justCopied) {
            delay(1500)
            justCopied = false
        }
    }
    val time = remember(item.updatedAtMs) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(item.updatedAtMs))
    }
    GhostCard(pinned = item.pinned, modifier = Modifier.fillMaxWidth().testTag("clip")) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostBadge(stringResource(R.string.badge_text))
                Text(time, style = GhostText.Meta, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                CardIconAction(
                    icon = if (item.pinned) GhostIcons.PinFilled else GhostIcons.Pin,
                    label = R.string.pin,
                    tint = if (item.pinned) GhostColors.Pin else GhostColors.Muted,
                    tag = "clip_pin",
                    onClick = onTogglePin,
                )
                CardIconAction(
                    icon = GhostIcons.Vault,
                    label = R.string.send_to_vault,
                    tint = GhostColors.GreenSoft,
                    tag = "clip_vault",
                    onClick = onSendToVault,
                )
                CardIconAction(
                    icon = GhostIcons.Close,
                    label = R.string.delete,
                    tint = GhostColors.Muted,
                    tag = "clip_delete",
                    onClick = onDelete,
                )
            }
            Text(
                text = item.text,
                style = GhostText.Item,
                maxLines = if (expanded) Int.MAX_VALUE else COLLAPSED_LINES,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(top = 6.dp, bottom = 10.dp, end = 8.dp)
                    .testTag("clip_text"),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(end = 6.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    item.tags.forEach { GhostBadge(isolated(it), color = GhostColors.Muted) }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (justCopied) GhostColors.GreenDark else GhostColors.Button,
                    border = BorderStroke(1.dp, if (justCopied) GhostColors.GreenBorder else GhostColors.ButtonBorder),
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .clickable {
                            onCopy()
                            justCopied = true
                        }
                        .testTag("clip_copy"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = if (justCopied) GhostIcons.Check else GhostIcons.Copy,
                            contentDescription = null,
                            tint = GhostColors.Green,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = stringResource(if (justCopied) R.string.copied_short else R.string.copy),
                            color = GhostColors.Green,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CardIconAction(
    icon: ImageVector,
    label: Int,
    tint: Color,
    tag: String,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(36.dp).testTag(tag),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = stringResource(label),
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** Keeps `#tag` in order inside an Arabic layout. */
private fun isolated(tag: String) = "\u2066$tag\u2069"
