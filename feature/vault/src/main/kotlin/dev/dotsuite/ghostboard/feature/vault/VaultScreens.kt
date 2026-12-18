package dev.dotsuite.ghostboard.feature.vault

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import dev.dotsuite.ghostboard.core.crypto.PasswordTools
import dev.dotsuite.ghostboard.core.crypto.VaultExpiry
import dev.dotsuite.ghostboard.core.crypto.VaultRecord
import dev.dotsuite.ghostboard.core.data.VaultRepository
import dev.dotsuite.ghostboard.core.ui.GhostBadge
import dev.dotsuite.ghostboard.core.ui.GhostButton
import dev.dotsuite.ghostboard.core.ui.GhostCard
import dev.dotsuite.ghostboard.core.ui.GhostColors
import dev.dotsuite.ghostboard.core.ui.GhostOutlinedButton
import dev.dotsuite.ghostboard.core.ui.GhostText
import dev.dotsuite.ghostboard.feature.lock.SecretField
import dev.dotsuite.ghostboard.feature.lock.StrengthMeter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private data class Category(val id: String, val emoji: String, @param:StringRes val label: Int)

/** The same categories as the desktop. Others from a backup are kept and shown as written. */
private val CATEGORIES = listOf(
    Category("generic", "🛡️", R.string.category_generic),
    Category("password", "🔑", R.string.category_password),
    Category("token", "🪙", R.string.category_token),
    Category("key", "🔐", R.string.category_key),
    Category("note", "📜", R.string.category_note),
)

private val MULTILINE_CATEGORIES = setOf("key", "note")

@Composable
private fun categoryLabel(id: String): String {
    val category = CATEGORIES.firstOrNull { it.id == id } ?: return id
    return "${category.emoji} ${stringResource(category.label)}"
}

@Composable
private fun expiryLabel(expiresAt: String?): String? {
    if (expiresAt == null) return null
    val zone = ZoneId.systemDefault()
    val days = VaultExpiry.daysRemaining(expiresAt, Instant.now(), zone)
    return when {
        days == null -> stringResource(R.string.expiry_unknown, expiresAt)
        VaultExpiry.isExpired(expiresAt, Instant.now(), zone) -> stringResource(R.string.expired)
        else -> stringResource(R.string.expires_in_days, days)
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
    val records by repository.records.collectAsState()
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
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.search)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().testTag("search"),
            )
            if (categories.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    categories.forEach { category ->
                        FilterChip(
                            selected = filter == category,
                            onClick = { filter = if (filter == category) null else category },
                            label = { Text(categoryLabel(category)) },
                        )
                    }
                }
            }
            if (visible.isEmpty()) {
                Text(
                    stringResource(if (records.isEmpty()) R.string.vault_empty else R.string.no_results),
                    modifier = Modifier.padding(vertical = 24.dp).testTag("empty"),
                )
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                items(visible, key = { it.id }) { record ->
                    GhostCard(modifier = Modifier.fillMaxWidth().clickable { onOpen(record.id) }.testTag("record")) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GhostBadge(categoryLabel(record.category))
                                expiryLabel(record.expiresAt)?.let {
                                    Text(it, style = GhostText.Meta.copy(color = GhostColors.Warning))
                                }
                            }
                            Text(record.title, style = GhostText.Item)
                        }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = onAdd,
            containerColor = GhostColors.GreenDark,
            contentColor = GhostColors.Green,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("add"),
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

    Scaffold(topBar = { BackBar(record.title, onClose) }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(categoryLabel(record.category))
            expiryLabel(record.expiresAt)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                SecretValue(
                    value = record.secret,
                    revealed = revealed,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { revealed = !revealed }
                        .padding(16.dp)
                        .testTag("secret_value"),
                )
            }
            Text(stringResource(R.string.tap_to_reveal), style = MaterialTheme.typography.bodySmall)
            GhostButton(
                onClick = {
                    clipboard.copy(record.secret)
                    copied = true
                },
                modifier = Modifier.fillMaxWidth().testTag("copy"),
            ) {
                Text(stringResource(R.string.copy))
            }
            if (copied) Text(stringResource(R.string.copied), style = MaterialTheme.typography.bodySmall)
            GhostOutlinedButton(onClick = onEdit, modifier = Modifier.fillMaxWidth().testTag("edit")) {
                Text(stringResource(R.string.edit))
            }
            GhostOutlinedButton(onClick = { confirmDelete = true }, danger = true, modifier = Modifier.fillMaxWidth().testTag("delete")) {
                Text(stringResource(R.string.delete))
            }
            if (record.history.isNotEmpty()) {
                Text(stringResource(R.string.previous_values), style = MaterialTheme.typography.titleSmall)
                record.history.forEach { old -> HistoryRow(old, clipboard) }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.delete_body, record.title)) },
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
        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
        modifier = modifier,
    )
}

@Composable
private fun HistoryRow(value: String, clipboard: SecureClipboard) {
    var revealed by remember { mutableStateOf(false) }
    GhostCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp)) {
            SecretValue(value, revealed, Modifier.weight(1f).clickable { revealed = !revealed }.padding(vertical = 12.dp))
            TextButton(onClick = { clipboard.copy(value) }) { Text(stringResource(R.string.copy)) }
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.title)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().testTag("edit_title"),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option ->
                    FilterChip(selected = category == option, onClick = { category = option }, label = { Text(categoryLabel(option)) })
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
                if (importedCount > 0) Text(stringResource(R.string.review_backup_codes, importedCount))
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
            TextButton(onClick = { generator = !generator }, modifier = Modifier.testTag("toggle_generator")) {
                Text(stringResource(R.string.password_generator))
            }
            if (generator) GeneratorPanel(onGenerated = { secret = it })

            Text(expiryLabel(expiresAt) ?: stringResource(R.string.no_expiry))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostOutlinedButton(onClick = { pickDate = true }) { Text(stringResource(R.string.set_expiry)) }
                if (expiresAt != null) {
                    TextButton(onClick = { expiresAt = null }) { Text(stringResource(R.string.remove_expiry)) }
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
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.generator_length, length.roundToInt()))
            Slider(
                value = length,
                onValueChange = { length = it },
                valueRange = PasswordTools.MIN_GENERATED_LENGTH.toFloat()..PasswordTools.MAX_GENERATED_LENGTH.toFloat(),
            )
            GeneratorOption(R.string.generator_upper, upper) { upper = it }
            GeneratorOption(R.string.generator_lower, lower) { lower = it }
            GeneratorOption(R.string.generator_digits, digits) { digits = it }
            GeneratorOption(R.string.generator_symbols, symbols) { symbols = it }
            GhostButton(
                onClick = { onGenerated(PasswordTools.generate(length.roundToInt(), upper, lower, digits, symbols)) },
                modifier = Modifier.fillMaxWidth().testTag("generate"),
            ) {
                Text(stringResource(R.string.generate))
            }
        }
    }
}

@Composable
private fun GeneratorOption(@StringRes label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(stringResource(label))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackBar(title: String, onBack: () -> Unit) {
    TopAppBar(
        title = { Text(title, maxLines = 1) },
        navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.testTag("back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
            }
        },
    )
}

private const val MASK = "••••••••••••"
