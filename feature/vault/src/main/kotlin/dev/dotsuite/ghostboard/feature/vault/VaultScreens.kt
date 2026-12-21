package dev.dotsuite.ghostboard.feature.vault

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dotsuite.ghostboard.core.crypto.Otp
import dev.dotsuite.ghostboard.core.crypto.PasswordTools
import dev.dotsuite.ghostboard.core.crypto.VaultExpiry
import dev.dotsuite.ghostboard.core.crypto.VaultRecord
import dev.dotsuite.ghostboard.core.data.VaultRepository
import dev.dotsuite.ghostboard.core.ui.GhostBadge
import dev.dotsuite.ghostboard.core.ui.GhostButton
import dev.dotsuite.ghostboard.core.ui.GhostCard
import dev.dotsuite.ghostboard.core.ui.GhostColors
import dev.dotsuite.ghostboard.core.ui.GhostEmptyState
import dev.dotsuite.ghostboard.core.ui.GhostIcons
import dev.dotsuite.ghostboard.core.ui.GhostOutlinedButton
import dev.dotsuite.ghostboard.core.ui.GhostSearchField
import dev.dotsuite.ghostboard.core.ui.GhostText
import dev.dotsuite.ghostboard.feature.lock.SecretField
import dev.dotsuite.ghostboard.feature.lock.StrengthMeter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private data class Category(val id: String, val icon: ImageVector, @param:StringRes val label: Int)

/** The same categories as the desktop. Others from a backup are kept and shown as written. */
private val CATEGORIES = listOf(
    Category("generic", GhostIcons.Shield, R.string.category_generic),
    Category("password", GhostIcons.Key, R.string.category_password),
    Category("token", GhostIcons.Token, R.string.category_token),
    Category("key", GhostIcons.PrivateKey, R.string.category_key),
    Category("note", GhostIcons.Note, R.string.category_note),
)

private val MULTILINE_CATEGORIES = setOf("key", "note")

private fun categoryIcon(id: String): ImageVector =
    CATEGORIES.firstOrNull { it.id == id }?.icon ?: GhostIcons.Shield

@Composable
private fun categoryName(id: String): String {
    val category = CATEGORIES.firstOrNull { it.id == id } ?: return id
    return stringResource(category.label)
}

private data class ExpiryInfo(val label: String, val color: Color)

@Composable
private fun expiryInfo(expiresAt: String?): ExpiryInfo? {
    if (expiresAt == null) return null
    val zone = ZoneId.systemDefault()
    val now = Instant.now()
    val days = VaultExpiry.daysRemaining(expiresAt, now, zone)
    return when {
        days == null -> ExpiryInfo(stringResource(R.string.expiry_unknown, expiresAt), GhostColors.Muted)
        VaultExpiry.isExpired(expiresAt, now, zone) -> ExpiryInfo(stringResource(R.string.expired), GhostColors.Danger)
        days <= 7 -> ExpiryInfo(stringResource(R.string.expires_in_days, days), GhostColors.Warning)
        else -> ExpiryInfo(stringResource(R.string.expires_in_days, days), GhostColors.GreenSoft)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VaultListScreen(
    repository: VaultRepository,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    initialFilter: String? = null,
) {
    val allRecords by repository.records.collectAsState()
    // 2FA accounts have their own tab, where they show live codes instead of their links.
    val records = remember(allRecords) { allRecords.filter { it.category != Otp.VAULT_CATEGORY } }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf<String?>(initialFilter) }
    val categories = remember(records) { records.map { it.category }.distinct().sorted() }
    val visible = remember(records, query, filter) {
        records.filter { record ->
            (filter == null || record.category == filter) &&
                (query.isBlank() || record.title.contains(query.trim(), ignoreCase = true))
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GhostSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.search),
                clearDescription = stringResource(R.string.cancel),
                modifier = Modifier.testTag("search"),
            )
            if (categories.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    categories.forEach { category ->
                        val selected = filter == category
                        FilterChip(
                            selected = selected,
                            onClick = { filter = if (selected) null else category },
                            leadingIcon = {
                                Icon(
                                    imageVector = categoryIcon(category),
                                    contentDescription = null,
                                    tint = if (selected) GhostColors.Green else GhostColors.Muted,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text(categoryName(category), fontSize = 12.sp) },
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
                    icon = if (records.isEmpty()) GhostIcons.Vault else GhostIcons.Search,
                    message = stringResource(if (records.isEmpty()) R.string.vault_empty else R.string.no_results),
                    textModifier = Modifier.testTag("empty"),
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 88.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(visible, key = { it.id }) { record ->
                        val expiry = expiryInfo(record.expiresAt)
                        GhostCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpen(record.id) }
                                .testTag("record"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(14.dp).fillMaxWidth(),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(GhostColors.GreenDark)
                                        .border(1.dp, GhostColors.GreenBorder, RoundedCornerShape(10.dp)),
                                ) {
                                    Icon(
                                        imageVector = categoryIcon(record.category),
                                        contentDescription = null,
                                        tint = GhostColors.Green,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = record.title,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = GhostColors.Text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        GhostBadge(categoryName(record.category), color = GhostColors.Muted)
                                        if (expiry != null) {
                                            GhostBadge(expiry.label, color = expiry.color)
                                        }
                                    }
                                }
                                Icon(
                                    imageVector = GhostIcons.ChevronEnd,
                                    contentDescription = null,
                                    tint = GhostColors.Meta,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = onAdd,
            containerColor = GhostColors.GreenDark,
            contentColor = GhostColors.Green,
            shape = RoundedCornerShape(16.dp),
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .border(1.dp, GhostColors.GreenBorder, RoundedCornerShape(16.dp))
                .testTag("add"),
        ) {
            Icon(Icons.Default.Add, stringResource(R.string.add_secret))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VaultDetailScreen(
    repository: VaultRepository,
    id: String,
    clipboard: SecureClipboard,
    onEdit: () -> Unit,
    onClose: () -> Unit,
) {
    val records by repository.records.collectAsState()
    val record = records.firstOrNull { it.id == id } ?: return
    val scope = rememberCoroutineScope()
    var revealed by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val expiry = expiryInfo(record.expiresAt)

    Scaffold(topBar = { BackBar(record.title, onClose) }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GhostBadge(
                    text = categoryName(record.category),
                    icon = categoryIcon(record.category),
                    color = GhostColors.GreenSoft,
                )
                if (expiry != null) {
                    GhostBadge(
                        text = expiry.label,
                        icon = GhostIcons.Calendar,
                        color = expiry.color,
                    )
                }
            }
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.secret),
                            style = MaterialTheme.typography.labelMedium,
                            color = GhostColors.Muted,
                        )
                        IconButton(
                            onClick = { revealed = !revealed },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = if (revealed) GhostIcons.EyeOff else GhostIcons.Eye,
                                contentDescription = stringResource(R.string.tap_to_reveal),
                                tint = if (revealed) GhostColors.Green else GhostColors.Muted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(GhostColors.Field)
                            .border(1.dp, GhostColors.FieldBorder, RoundedCornerShape(8.dp)),
                    ) {
                        SecretValue(
                            value = record.secret,
                            revealed = revealed,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { revealed = !revealed }
                                .padding(14.dp)
                                .testTag("secret_value"),
                        )
                    }
                    Text(
                        text = stringResource(R.string.tap_to_reveal),
                        style = MaterialTheme.typography.bodySmall,
                        color = GhostColors.Meta,
                    )
                }
            }
            GhostButton(
                onClick = {
                    clipboard.copy(record.secret)
                    copied = true
                },
                modifier = Modifier.fillMaxWidth().testTag("copy"),
            ) {
                Icon(
                    imageVector = if (copied) GhostIcons.Check else GhostIcons.Copy,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.copy))
            }
            if (copied) {
                Text(
                    text = stringResource(R.string.copied),
                    style = MaterialTheme.typography.bodySmall,
                    color = GhostColors.GreenSoft,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                GhostOutlinedButton(
                    onClick = onEdit,
                    modifier = Modifier.weight(1f).testTag("edit"),
                ) {
                    Icon(GhostIcons.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.edit))
                }
                GhostOutlinedButton(
                    onClick = { confirmDelete = true },
                    danger = true,
                    modifier = Modifier.weight(1f).testTag("delete"),
                ) {
                    Icon(GhostIcons.Trash, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.delete))
                }
            }
            if (record.history.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.previous_values),
                    style = MaterialTheme.typography.titleSmall,
                    color = GhostColors.Muted,
                    modifier = Modifier.padding(top = 6.dp),
                )
                record.history.forEach { old -> HistoryRow(old, clipboard) }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = GhostColors.CardElevated,
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.delete_body, record.title), color = GhostColors.Muted) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        scope.launch {
                            repository.delete(record.id)
                            onClose()
                        }
                    },
                    modifier = Modifier.testTag("delete_confirm"),
                ) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun SecretValue(value: String, revealed: Boolean, modifier: Modifier = Modifier) {
    Text(
        text = if (revealed) value else MASK,
        fontFamily = FontFamily.Monospace,
        color = if (revealed) GhostColors.Text else GhostColors.Muted,
        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
        modifier = modifier,
    )
}

@Composable
private fun HistoryRow(value: String, clipboard: SecureClipboard) {
    var revealed by remember { mutableStateOf(false) }
    GhostCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        ) {
            SecretValue(value, revealed, Modifier.weight(1f).clickable { revealed = !revealed }.padding(vertical = 10.dp))
            IconButton(onClick = { revealed = !revealed }) {
                Icon(
                    imageVector = if (revealed) GhostIcons.EyeOff else GhostIcons.Eye,
                    contentDescription = stringResource(R.string.tap_to_reveal),
                    tint = GhostColors.Muted,
                    modifier = Modifier.size(18.dp),
                )
            }
            TextButton(onClick = { clipboard.copy(value) }) {
                Text(stringResource(R.string.copy), color = GhostColors.Green)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun VaultEditScreen(
    repository: VaultRepository,
    id: String?,
    initialSecret: String = "",
    onDone: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val existing: VaultRecord? = remember(id) { repository.records.value.firstOrNull { it.id == id } }
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var category by remember { mutableStateOf(existing?.category ?: "generic") }
    var secret by remember { mutableStateOf(existing?.secret ?: initialSecret) }
    var expiresAt by remember { mutableStateOf(existing?.expiresAt) }
    var pickDate by remember { mutableStateOf(false) }
    var generator by remember { mutableStateOf(false) }
    var importedCount by remember { mutableStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    val options = remember { CATEGORIES.map { it.id } + listOfNotNull(existing?.category).filterNot { c -> CATEGORIES.any { it.id == c } } }

    Scaffold(topBar = { BackBar(stringResource(if (existing == null) R.string.add_secret else R.string.edit), onCancel) }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.title)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = GhostColors.Field,
                    unfocusedContainerColor = GhostColors.Field,
                    focusedBorderColor = GhostColors.GreenBorder,
                    unfocusedBorderColor = GhostColors.FieldBorder,
                    cursorColor = GhostColors.Green,
                ),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().testTag("edit_title"),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option ->
                    val selected = category == option
                    FilterChip(
                        selected = selected,
                        onClick = { category = option },
                        leadingIcon = {
                            Icon(
                                imageVector = categoryIcon(option),
                                contentDescription = null,
                                tint = if (selected) GhostColors.Green else GhostColors.Muted,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text(categoryName(option), fontSize = 12.sp) },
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
            if (id == null && initialSecret.isEmpty()) {
                BackupCodeImport(enabled = secret.isEmpty() && !saving) { codes ->
                    if (secret.isEmpty()) {
                        secret = codes.joinToString("\n")
                        category = "note"
                        importedCount = codes.size
                    }
                }
                if (importedCount > 0) {
                    Text(stringResource(R.string.review_backup_codes, importedCount), color = GhostColors.GreenSoft, style = MaterialTheme.typography.bodySmall)
                }
            }
            val multiline = category in MULTILINE_CATEGORIES
            SecretField(
                value = secret,
                onValueChange = { secret = it },
                label = stringResource(R.string.secret),
                singleLine = !multiline,
                keyboardType = if (multiline) KeyboardType.Ascii else KeyboardType.Password,
                modifier = Modifier.testTag("edit_secret"),
            )
            StrengthMeter(secret)
            GhostOutlinedButton(
                onClick = { generator = !generator },
                modifier = Modifier.fillMaxWidth().testTag("toggle_generator"),
            ) {
                Icon(GhostIcons.Sparkles, contentDescription = null, tint = GhostColors.Green, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.password_generator))
            }
            if (generator) GeneratorPanel(onGenerated = { secret = it })

            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(14.dp).fillMaxWidth(),
                ) {
                    Icon(GhostIcons.Calendar, contentDescription = null, tint = GhostColors.Muted, modifier = Modifier.size(18.dp))
                    val expiry = expiryInfo(expiresAt)
                    Text(
                        text = expiry?.label ?: stringResource(R.string.no_expiry),
                        color = expiry?.color ?: GhostColors.Muted,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { pickDate = true }) {
                        Text(stringResource(R.string.set_expiry), color = GhostColors.Green)
                    }
                    if (expiresAt != null) {
                        TextButton(onClick = { expiresAt = null }) {
                            Text(stringResource(R.string.remove_expiry), color = GhostColors.Danger)
                        }
                    }
                }
            }
            GhostButton(
                onClick = {
                    saving = true
                    scope.launch {
                        val trimmedTitle = title.trim()
                        val record = if (existing == null) {
                            repository.newRecord(trimmedTitle, category, secret, expiresAt)
                        } else {
                            val now = repository.now()
                            existing.withSecret(secret, now).copy(
                                title = trimmedTitle,
                                category = category,
                                expiresAt = expiresAt,
                                updatedAtMs = now,
                            )
                        }
                        if (repository.save(record)) onDone(record.id)
                        saving = false
                    }
                },
                enabled = !saving && title.isNotBlank() && secret.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().testTag("save"),
            ) {
                Icon(GhostIcons.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.save))
            }
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { millis ->
                        // The picker reports midnight UTC of the chosen calendar day.
                        val date = Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate()
                        expiresAt = VaultExpiry.endOfDay(LocalDate.from(date), ZoneId.systemDefault())
                    }
                    pickDate = false
                }) {
                    Text(stringResource(R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { pickDate = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) {
            DatePicker(state = state)
        }
    }
}

@Composable
private fun GeneratorPanel(onGenerated: (String) -> Unit) {
    var length by remember { mutableFloatStateOf(20f) }
    var upper by remember { mutableStateOf(true) }
    var lower by remember { mutableStateOf(true) }
    var digits by remember { mutableStateOf(true) }
    var symbols by remember { mutableStateOf(true) }
    GhostCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.generator_length, length.roundToInt()), style = MaterialTheme.typography.labelLarge)
                GhostBadge("${length.roundToInt()} chars", color = GhostColors.Green)
            }
            Slider(
                value = length,
                onValueChange = { length = it },
                valueRange = PasswordTools.MIN_GENERATED_LENGTH.toFloat()..PasswordTools.MAX_GENERATED_LENGTH.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = GhostColors.Green,
                    activeTrackColor = GhostColors.Green,
                    inactiveTrackColor = GhostColors.CardBorder,
                ),
            )
            GeneratorOption(R.string.generator_upper, upper) { upper = it }
            GeneratorOption(R.string.generator_lower, lower) { lower = it }
            GeneratorOption(R.string.generator_digits, digits) { digits = it }
            GeneratorOption(R.string.generator_symbols, symbols) { symbols = it }
            GhostButton(
                onClick = { onGenerated(PasswordTools.generate(length.roundToInt(), upper, lower, digits, symbols)) },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp).testTag("generate"),
            ) {
                Icon(GhostIcons.Sparkles, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.generate))
            }
        }
    }
}

@Composable
private fun GeneratorOption(@StringRes label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) },
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onChange,
            colors = CheckboxDefaults.colors(checkedColor = GhostColors.Green, checkmarkColor = Color(0xFF00210A)),
        )
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        title = {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = GhostColors.TopBar,
            titleContentColor = GhostColors.Text,
            navigationIconContentColor = GhostColors.Text,
        ),
        navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.testTag("back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
            }
        },
    )
}

private const val MASK = "••••••••••••"
