package dev.dotsuite.ghostboard.feature.vault

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.dotsuite.ghostboard.core.crypto.KeyHierarchy
import dev.dotsuite.ghostboard.core.crypto.VaultBackup
import dev.dotsuite.ghostboard.core.crypto.VaultBackupError
import dev.dotsuite.ghostboard.core.crypto.VaultBackupException
import dev.dotsuite.ghostboard.core.data.GhostHost
import dev.dotsuite.ghostboard.core.data.ImportResult
import dev.dotsuite.ghostboard.core.data.LockManager
import dev.dotsuite.ghostboard.core.data.VaultRepository
import dev.dotsuite.ghostboard.core.ui.GhostBadge
import dev.dotsuite.ghostboard.core.ui.GhostCard
import dev.dotsuite.ghostboard.core.ui.GhostColors
import dev.dotsuite.ghostboard.core.ui.GhostIcons
import dev.dotsuite.ghostboard.core.ui.GhostOutlinedButton
import dev.dotsuite.ghostboard.core.ui.GhostSectionHeader
import dev.dotsuite.ghostboard.feature.lock.BiometricAuthenticator
import dev.dotsuite.ghostboard.feature.lock.NewPasswordForm
import dev.dotsuite.ghostboard.feature.lock.SecretField
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val BACKUP_MIME_TYPE = "application/octet-stream"
private val RETENTION_OPTIONS = listOf(50, 200, 1000)

@Composable
internal fun SettingsScreen(
    host: GhostHost,
    lockManager: LockManager,
    repository: VaultRepository,
    authenticator: BiometricAuthenticator,
    versionName: String,
    onChangePassword: () -> Unit,
    onNewRecoveryKit: () -> Unit,
    onClose: () -> Unit,
) {
    val unreadable by repository.unreadableCount.collectAsState()
    Scaffold(topBar = { BackBar(stringResource(R.string.settings), onClose) }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (unreadable > 0) {
                Text(stringResource(R.string.unreadable_items, unreadable), color = MaterialTheme.colorScheme.error)
            }

            // Security section
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GhostSectionHeader(GhostIcons.Shield, stringResource(R.string.section_security))
                    BiometricRow(lockManager, authenticator)
                    Text(stringResource(R.string.full_unlock_note), style = MaterialTheme.typography.bodySmall, color = GhostColors.Muted)
                    Text(stringResource(R.string.auto_lock_note), style = MaterialTheme.typography.bodySmall, color = GhostColors.Muted)
                    GhostOutlinedButton(onClick = onChangePassword, modifier = Modifier.fillMaxWidth().testTag("change_password")) {
                        Icon(GhostIcons.Key, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.change_password))
                    }
                    GhostOutlinedButton(onClick = onNewRecoveryKit, modifier = Modifier.fillMaxWidth().testTag("new_recovery_kit")) {
                        Icon(GhostIcons.Shield, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.new_recovery_kit))
                    }
                }
            }

            // Keyboard & capture section
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GhostSectionHeader(GhostIcons.Keyboard, stringResource(R.string.section_keyboard))
                    KeyboardSettings(host)
                }
            }

            // Backup section
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GhostSectionHeader(GhostIcons.Backup, stringResource(R.string.section_backup))
                    Text(stringResource(R.string.backup_note), style = MaterialTheme.typography.bodySmall, color = GhostColors.Muted)
                    BackupButtons(repository)
                }
            }

            // About section
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        GhostSectionHeader(GhostIcons.Info, stringResource(R.string.section_about))
                        GhostBadge(stringResource(R.string.version, versionName), color = GhostColors.GreenSoft)
                    }
                    PrivacyPolicy()
                    Text(stringResource(R.string.limits_note), style = MaterialTheme.typography.bodySmall, color = GhostColors.Muted)
                }
            }
        }
    }
}

@Composable
private fun PrivacyPolicy() {
    val context = LocalContext.current
    val url = stringResource(R.string.privacy_url)
    var open by remember { mutableStateOf(false) }
    GhostOutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Icon(GhostIcons.Shield, contentDescription = null, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.privacy_title))
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        containerColor = GhostColors.CardElevated,
        title = { Text(stringResource(R.string.privacy_title)) },
        text = { Text(stringResource(R.string.privacy_summary), Modifier.verticalScroll(rememberScrollState()), color = GhostColors.Muted) },
        confirmButton = {
            TextButton(onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: android.content.ActivityNotFoundException) {
                    android.widget.Toast.makeText(context, url, android.widget.Toast.LENGTH_LONG).show()
                }
            }) { Text(stringResource(R.string.privacy_online), color = GhostColors.Green) }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun KeyboardSettings(host: GhostHost) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings = host.settings
    var capture by remember { mutableStateOf(settings.captureEnabled) }
    var offers by remember { mutableStateOf(settings.offerPasswords) }
    var retention by remember { mutableStateOf(settings.retentionCount) }
    var skipped by remember { mutableStateOf(settings.neverOfferPackages.size) }
    var notificationsEnabled by remember {
        mutableStateOf(context.getSystemService(NotificationManager::class.java).areNotificationsEnabled())
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsEnabled = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Text(stringResource(R.string.keyboard_note), style = MaterialTheme.typography.bodySmall, color = GhostColors.Muted)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        GhostOutlinedButton(
            onClick = { context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
            modifier = Modifier.weight(1f).testTag("keyboard_enable"),
        ) {
            Text(stringResource(R.string.keyboard_enable), maxLines = 1)
        }
        GhostOutlinedButton(
            onClick = { context.getSystemService(InputMethodManager::class.java).showInputMethodPicker() },
            modifier = Modifier.weight(1f).testTag("keyboard_choose"),
        ) {
            Text(stringResource(R.string.keyboard_choose), maxLines = 1)
        }
    }
    SwitchRow(R.string.capture_enabled, capture, "capture_switch") {
        capture = it
        settings.captureEnabled = it
    }
    SwitchRow(R.string.offer_passwords, offers, "offer_switch") {
        offers = it
        settings.offerPasswords = it
    }
    Text(stringResource(R.string.offer_passwords_note), style = MaterialTheme.typography.bodySmall, color = GhostColors.Muted)
    if (offers && !notificationsEnabled) {
        Text(stringResource(R.string.offer_notifications_off), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        GhostOutlinedButton(
            onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.offer_notifications_enable))
        }
    }
    if (skipped > 0) {
        TextButton(onClick = {
            settings.neverOfferPackages = emptySet()
            skipped = 0
        }) {
            Text(stringResource(R.string.never_offer_reset, skipped), color = GhostColors.Green)
        }
    }
    Text(stringResource(R.string.retention_label), style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RETENTION_OPTIONS.forEach { option ->
            val selected = retention == option
            FilterChip(
                selected = selected,
                onClick = {
                    retention = option
                    settings.retentionCount = option
                },
                label = { Text(option.toString()) },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = GhostColors.Field,
                    labelColor = GhostColors.Muted,
                    selectedContainerColor = GhostColors.GreenDark,
                    selectedLabelColor = GhostColors.Green,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    borderColor = GhostColors.FieldBorder,
                    selectedBorderColor = GhostColors.GreenBorder,
                ),
            )
        }
    }
}

@Composable
private fun SwitchRow(label: Int, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(label), modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF00210A),
                checkedTrackColor = GhostColors.Green,
                uncheckedThumbColor = GhostColors.Muted,
                uncheckedTrackColor = GhostColors.Field,
                uncheckedBorderColor = GhostColors.FieldBorder,
            ),
            modifier = Modifier.testTag(tag),
        )
    }
}

@Composable
private fun BiometricRow(lockManager: LockManager, authenticator: BiometricAuthenticator) {
    val scope = rememberCoroutineScope()
    val available = remember { authenticator.isAvailable() }
    var enabled by remember { mutableStateOf(lockManager.biometricEnabled()) }
    var failed by remember { mutableStateOf(false) }
    val title = stringResource(R.string.biometric_enroll_title)
    val cancel = stringResource(R.string.cancel)

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Icon(GhostIcons.Fingerprint, contentDescription = null, tint = GhostColors.Muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.biometric_unlock), modifier = Modifier.weight(1f))
        Switch(
            checked = enabled,
            enabled = available,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF00210A),
                checkedTrackColor = GhostColors.Green,
                uncheckedThumbColor = GhostColors.Muted,
                uncheckedTrackColor = GhostColors.Field,
                uncheckedBorderColor = GhostColors.FieldBorder,
            ),
            modifier = Modifier.testTag("biometric_switch"),
            onCheckedChange = { turnOn ->
                failed = false
                if (turnOn) {
                    scope.launch {
                        val cipher = lockManager.biometricEnrollCipher()
                        val authorized = cipher?.let { authenticator.authenticate(it, title, cancel) }
                        if (authorized != null && lockManager.completeBiometricEnroll(authorized)) {
                            enabled = true
                        } else {
                            failed = true
                        }
                    }
                } else {
                    lockManager.disableBiometric()
                    enabled = false
                }
            },
        )
    }
    if (!available) Text(stringResource(R.string.biometric_unavailable), style = MaterialTheme.typography.bodySmall, color = GhostColors.Meta)
    if (failed) Text(stringResource(R.string.biometric_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun BackupButtons(repository: VaultRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<BackupMessage?>(null) }
    var busy by remember { mutableStateOf(false) }
    var exportDialog by remember { mutableStateOf(false) }
    var exportPassphrase by remember { mutableStateOf<String?>(null) }
    var importBytes by remember { mutableStateOf<ByteArray?>(null) }

    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BACKUP_MIME_TYPE),
    ) { uri ->
        val passphrase = exportPassphrase
        exportPassphrase = null
        if (uri == null || passphrase == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            message = exportTo(context, uri, repository, passphrase)
            busy = false
        }
    }
    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val bytes = readLimited(context, uri)
            if (bytes == null) message = BackupMessage.ReadFailed else importBytes = bytes
            busy = false
        }
    }

    GhostOutlinedButton(
        onClick = { exportDialog = true },
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().testTag("export"),
    ) {
        Text(stringResource(R.string.export_backup))
    }
    GhostOutlinedButton(
        onClick = { openDocument.launch(arrayOf("*/*")) },
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().testTag("import"),
    ) {
        Text(stringResource(R.string.import_backup))
    }
    if (busy) CircularProgressIndicator(color = GhostColors.Green, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
    message?.let { BackupMessageText(it) }

    if (exportDialog) {
        ExportDialog(
            onDismiss = { exportDialog = false },
            onConfirm = { passphrase ->
                exportDialog = false
                exportPassphrase = passphrase
                createDocument.launch("dotghostboard-${LocalDate.now()}.vault")
            },
        )
    }
    importBytes?.let { bytes ->
        ImportDialog(
            onDismiss = { importBytes = null },
            onConfirm = { passphrase ->
                importBytes = null
                busy = true
                scope.launch {
                    message = importFrom(bytes, passphrase, repository)
                    busy = false
                }
            },
        )
    }
}

private sealed interface BackupMessage {
    data object Exported : BackupMessage
    data class Imported(val result: ImportResult) : BackupMessage
    data object WrongPassphrase : BackupMessage
    data object NotABackup : BackupMessage
    data object Unsupported : BackupMessage
    data object TooLarge : BackupMessage
    data object Damaged : BackupMessage
    data object ReadFailed : BackupMessage
    data object WriteFailed : BackupMessage
    data object Locked : BackupMessage
    data object OutOfMemory : BackupMessage
}

@Composable
private fun BackupMessageText(message: BackupMessage) {
    val text = when (message) {
        BackupMessage.Exported -> stringResource(R.string.export_done)
        is BackupMessage.Imported -> stringResource(R.string.import_done, message.result.imported, message.result.skipped)
        BackupMessage.WrongPassphrase -> stringResource(R.string.backup_wrong_passphrase)
        BackupMessage.NotABackup -> stringResource(R.string.backup_not_vault)
        BackupMessage.Unsupported -> stringResource(R.string.backup_unsupported)
        BackupMessage.TooLarge -> stringResource(R.string.backup_too_large)
        BackupMessage.Damaged -> stringResource(R.string.backup_damaged)
        BackupMessage.ReadFailed -> stringResource(R.string.backup_read_failed)
        BackupMessage.WriteFailed -> stringResource(R.string.backup_write_failed)
        BackupMessage.Locked -> stringResource(R.string.backup_locked)
        BackupMessage.OutOfMemory -> stringResource(R.string.backup_out_of_memory)
    }
    val isError = message !is BackupMessage.Exported && message !is BackupMessage.Imported
    Text(
        text,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.testTag("backup_message"),
    )
}

private suspend fun exportTo(
    context: Context,
    uri: Uri,
    repository: VaultRepository,
    passphrase: String,
): BackupMessage = withContext(Dispatchers.Default) {
    try {
        val bytes = VaultBackup.create(repository.exportItems(), passphrase)
        withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No output stream")
            stream.use { it.write(bytes) }
        }
        BackupMessage.Exported
    } catch (error: VaultBackupException) {
        if (error.error == VaultBackupError.TOO_LARGE) BackupMessage.TooLarge else BackupMessage.WriteFailed
    } catch (_: IOException) {
        BackupMessage.WriteFailed
    } catch (_: OutOfMemoryError) {
        BackupMessage.OutOfMemory
    }
}

private suspend fun importFrom(
    bytes: ByteArray,
    passphrase: String,
    repository: VaultRepository,
): BackupMessage = withContext(Dispatchers.Default) {
    try {
        val items = VaultBackup.open(bytes, passphrase)
        repository.import(items)?.let(BackupMessage::Imported) ?: BackupMessage.Locked
    } catch (error: VaultBackupException) {
        when (error.error) {
            VaultBackupError.AUTH_FAILED -> BackupMessage.WrongPassphrase
            VaultBackupError.BAD_MAGIC, VaultBackupError.TRUNCATED -> BackupMessage.NotABackup
            VaultBackupError.UNSUPPORTED_VERSION -> BackupMessage.Unsupported
            VaultBackupError.TOO_LARGE -> BackupMessage.TooLarge
            VaultBackupError.INVALID_PAYLOAD -> BackupMessage.Damaged
        }
    } catch (_: OutOfMemoryError) {
        BackupMessage.OutOfMemory
    }
}

/** @return the file content, or null if unreadable. An oversized file is rejected on open. */
private suspend fun readLimited(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
    try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER_SIZE)
            while (output.size() <= VaultBackup.MAX_PACKAGE_BYTES) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

@Composable
private fun ExportDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var passphrase by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GhostColors.CardElevated,
        title = { Text(stringResource(R.string.export_backup)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.export_body), color = GhostColors.Muted)
                SecretField(passphrase, { passphrase = it }, stringResource(R.string.backup_passphrase), Modifier.testTag("export_passphrase"), imeAction = ImeAction.Next)
                SecretField(confirm, { confirm = it }, stringResource(R.string.backup_passphrase_confirm), Modifier.testTag("export_confirm"), imeAction = ImeAction.Done)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(passphrase) },
                enabled = KeyHierarchy.isAcceptablePassword(passphrase) && passphrase == confirm,
                modifier = Modifier.testTag("export_submit"),
            ) {
                Text(stringResource(R.string.export_choose_file))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ImportDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var passphrase by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GhostColors.CardElevated,
        title = { Text(stringResource(R.string.import_backup)) },
        text = {
            SecretField(
                passphrase,
                { passphrase = it },
                stringResource(R.string.backup_passphrase),
                Modifier.testTag("import_passphrase"),
                imeAction = ImeAction.Done,
                onImeAction = { if (passphrase.isNotEmpty()) onConfirm(passphrase) },
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(passphrase) },
                enabled = passphrase.isNotEmpty(),
                modifier = Modifier.testTag("import_submit"),
            ) {
                Text(stringResource(R.string.import_action))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChangePasswordScreen(lockManager: LockManager, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    Scaffold(topBar = { BackBar(stringResource(R.string.change_password), onDone) }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SecretField(
                        value = current,
                        onValueChange = { current = it },
                        label = stringResource(R.string.current_password),
                        enabled = !busy,
                        isError = failed,
                        imeAction = ImeAction.Next,
                        modifier = Modifier.testTag("current_password"),
                    )
                    NewPasswordForm(
                        submitLabel = stringResource(R.string.change_password),
                        enabled = !busy,
                        errorText = if (failed) stringResource(R.string.change_password_failed) else null,
                        onSubmit = { new ->
                            busy = true
                            failed = false
                            scope.launch {
                                if (lockManager.changePassword(current, new)) onDone() else failed = true
                                busy = false
                            }
                        },
                    )
                }
            }
        }
    }
}

private const val BUFFER_SIZE = 64 * 1024
