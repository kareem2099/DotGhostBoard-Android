package dev.dotsuite.ghostboard.feature.vault

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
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
import dev.dotsuite.ghostboard.core.data.AuditEntry
import dev.dotsuite.ghostboard.core.data.AuditEventType
import dev.dotsuite.ghostboard.core.data.BackupHealth
import dev.dotsuite.ghostboard.core.data.GhostHost
import dev.dotsuite.ghostboard.core.data.GhostSettings
import dev.dotsuite.ghostboard.core.data.HistoryRepository
import dev.dotsuite.ghostboard.core.data.ImageResult
import dev.dotsuite.ghostboard.core.data.ImportResult
import dev.dotsuite.ghostboard.core.data.LockManager
import dev.dotsuite.ghostboard.core.data.SavedImage
import dev.dotsuite.ghostboard.core.data.VaultRepository
import dev.dotsuite.ghostboard.core.data.VerifyBackupResult
import dev.dotsuite.ghostboard.core.ui.GhostBadge
import dev.dotsuite.ghostboard.core.ui.GhostButton
import dev.dotsuite.ghostboard.core.ui.GhostCard
import dev.dotsuite.ghostboard.core.ui.GhostColors
import dev.dotsuite.ghostboard.core.ui.GhostIcons
import dev.dotsuite.ghostboard.core.ui.GhostNotice
import dev.dotsuite.ghostboard.core.ui.GhostOutlinedButton
import dev.dotsuite.ghostboard.core.ui.GhostSectionHeader
import dev.dotsuite.ghostboard.core.ui.GhostText
import dev.dotsuite.ghostboard.feature.lock.BiometricAuthenticator
import dev.dotsuite.ghostboard.feature.lock.NewPasswordForm
import dev.dotsuite.ghostboard.feature.lock.SecretField
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val BACKUP_MIME_TYPE = "application/octet-stream"
private val RETENTION_OPTIONS = listOf(50, 200, 1000)

@Composable
internal fun SettingsScreen(
    host: GhostHost,
    lockManager: LockManager,
    repository: VaultRepository,
    history: HistoryRepository,
    authenticator: BiometricAuthenticator,
    versionName: String,
    onChangePassword: () -> Unit,
    onNewRecoveryKit: () -> Unit,
    onScanRecoveryQr: (((String) -> Unit) -> Unit)? = null,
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
                    val unseenFailures by host.auditLog.unseenFailures.collectAsState()
                    if (unseenFailures > 0) {
                        GhostNotice(stringResource(R.string.intrusion_alert, unseenFailures))
                    }
                    BiometricRow(lockManager, authenticator)
                    Text(stringResource(R.string.full_unlock_note), style = MaterialTheme.typography.bodySmall, color = GhostColors.Muted)
                    Text(stringResource(R.string.auto_lock_note), style = MaterialTheme.typography.bodySmall, color = GhostColors.Muted)
                    var autoWipe by remember { mutableStateOf(host.settings.autoWipeEnabled) }
                    SwitchRow(R.string.auto_wipe_title, autoWipe, "auto_wipe_switch") {
                        autoWipe = it
                        host.settings.autoWipeEnabled = it
                    }
                    Text(stringResource(R.string.auto_wipe_note), style = MaterialTheme.typography.bodySmall, color = GhostColors.Muted)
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
                    SecurityAuditLogButton(host)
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

            // Backup & Disaster Recovery section
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GhostSectionHeader(GhostIcons.Backup, stringResource(R.string.section_backup))
                    BackupHealthBanner(host)
                    Text(stringResource(R.string.backup_note), style = MaterialTheme.typography.bodySmall, color = GhostColors.Muted)
                    AutoBackupMirrorSection(host)
                    HorizontalDivider(color = GhostColors.CardBorder)
                    BackupButtons(host, lockManager, repository, history, onScanRecoveryQr)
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
private fun BackupHealthBanner(host: GhostHost) {
    val status by host.autoBackup.status.collectAsState()
    val timeLabel = remember(status.lastBackupAtMs) {
        if (status.lastBackupAtMs > 0L) {
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(status.lastBackupAtMs))
        } else {
            null
        }
    }
    when (status.health) {
        BackupHealth.MIRROR_SYNCED, BackupHealth.MANUAL_CURRENT -> {
            val label = stringResource(
                if (status.health == BackupHealth.MIRROR_SYNCED) R.string.backup_health_synced else R.string.backup_health_current,
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(GhostColors.GreenDark)
                    .border(1.dp, GhostColors.GreenBorder, RoundedCornerShape(10.dp))
                    .padding(12.dp),
            ) {
                GhostBadge(label, icon = GhostIcons.Check, color = GhostColors.Green)
                if (timeLabel != null) {
                    Text(stringResource(R.string.backup_last_time, timeLabel), style = GhostText.Meta, color = GhostColors.GreenSoft)
                }
                status.fingerprint?.let { fp ->
                    Text(stringResource(R.string.backup_fingerprint, fp), style = GhostText.Meta, color = GhostColors.Muted)
                }
            }
        }
        BackupHealth.SYNCING -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(GhostColors.Field)
                    .border(1.dp, GhostColors.FieldBorder, RoundedCornerShape(10.dp))
                    .padding(12.dp),
            ) {
                CircularProgressIndicator(color = GhostColors.Green, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Text(stringResource(R.string.backup_health_syncing), style = MaterialTheme.typography.bodySmall, color = GhostColors.GreenSoft)
            }
        }
        BackupHealth.FOLDER_UNAVAILABLE -> GhostNotice(stringResource(R.string.backup_health_unavailable))
        BackupHealth.OUTDATED -> GhostNotice(stringResource(R.string.backup_health_outdated))
        BackupHealth.NEVER_BACKED_UP -> GhostNotice(stringResource(R.string.backup_health_never))
    }
}

@Composable
private fun AutoBackupMirrorSection(host: GhostHost) {
    val status by host.autoBackup.status.collectAsState()
    val scope = rememberCoroutineScope()
    var verifying by remember { mutableStateOf(false) }
    var verifyResult by remember { mutableStateOf<VerifyBackupResult?>(null) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            verifyResult = null
            host.autoBackup.connectFolder(uri)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.auto_backup_title), style = MaterialTheme.typography.labelLarge, color = GhostColors.Text)
        Text(stringResource(R.string.auto_backup_desc), style = MaterialTheme.typography.bodySmall, color = GhostColors.Muted)
        if (!status.hasFolder) {
            GhostButton(
                onClick = { pickFolder.launch(null) },
                modifier = Modifier.fillMaxWidth().testTag("auto_backup_choose"),
            ) {
                Icon(GhostIcons.Backup, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.auto_backup_choose))
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(GhostColors.Field)
                    .border(1.dp, GhostColors.FieldBorder, RoundedCornerShape(10.dp))
                    .padding(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.auto_backup_folder, status.folderLabel.orEmpty()),
                    style = GhostText.Item,
                    color = GhostColors.GreenSoft,
                )
                SwitchRow(R.string.auto_backup_include_pinned, status.includePinned, "auto_backup_pinned_switch") {
                    host.autoBackup.setIncludePinned(it)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    GhostButton(
                        onClick = {
                            verifyResult = null
                            scope.launch { host.autoBackup.syncNow() }
                        },
                        enabled = status.health != BackupHealth.SYNCING && !verifying,
                        modifier = Modifier.weight(1f).testTag("auto_backup_sync"),
                    ) {
                        Text(stringResource(R.string.auto_backup_sync_now))
                    }
                    GhostOutlinedButton(
                        onClick = {
                            verifying = true
                            verifyResult = null
                            scope.launch {
                                verifyResult = host.autoBackup.verifyMirrorNow()
                                verifying = false
                            }
                        },
                        enabled = status.health != BackupHealth.SYNCING && !verifying,
                        modifier = Modifier.weight(1f).testTag("auto_backup_verify"),
                    ) {
                        Text(stringResource(R.string.auto_backup_verify))
                    }
                }
                verifyResult?.let { result ->
                    when (result) {
                        is VerifyBackupResult.Verified -> Text(
                            text = stringResource(R.string.verify_ok, result.secretCount, result.pinnedCount, result.fingerprint),
                            style = MaterialTheme.typography.bodySmall,
                            color = GhostColors.GreenSoft,
                        )
                        VerifyBackupResult.TamperedOrCorrupt -> Text(
                            text = stringResource(R.string.verify_tampered),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        VerifyBackupResult.Missing -> Text(
                            text = stringResource(R.string.verify_missing),
                            style = MaterialTheme.typography.bodySmall,
                            color = GhostColors.Warning,
                        )
                        VerifyBackupResult.Locked -> Unit
                    }
                }
                GhostOutlinedButton(
                    onClick = {
                        verifyResult = null
                        host.autoBackup.disconnectFolder()
                    },
                    danger = true,
                    modifier = Modifier.fillMaxWidth().testTag("auto_backup_disconnect"),
                ) {
                    Text(stringResource(R.string.auto_backup_disconnect))
                }
            }
        }
    }
}

@Composable
private fun SecurityAuditLogButton(host: GhostHost) {
    var open by remember { mutableStateOf(false) }
    val entries by host.auditLog.entries.collectAsState()
    GhostOutlinedButton(
        onClick = {
            host.auditLog.acknowledgeFailures()
            open = true
        },
        modifier = Modifier.fillMaxWidth().testTag("security_audit_log"),
    ) {
        Icon(GhostIcons.Info, contentDescription = null, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.audit_log_button))
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            containerColor = GhostColors.CardElevated,
            title = { Text(stringResource(R.string.audit_log_title)) },
            text = {
                if (entries.isEmpty()) {
                    Text(stringResource(R.string.audit_log_empty), color = GhostColors.Muted)
                } else {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        entries.forEach { entry -> AuditRow(entry) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { open = false }) { Text(stringResource(R.string.ok), color = GhostColors.Green) }
            },
        )
    }
}

@Composable
private fun AuditRow(entry: AuditEntry) {
    val labelRes = when (entry.type) {
        AuditEventType.UNLOCK_PASSWORD -> R.string.audit_unlock_pw
        AuditEventType.UNLOCK_BIOMETRIC -> R.string.audit_unlock_bio
        AuditEventType.UNLOCK_FAILED -> R.string.audit_unlock_fail
        AuditEventType.RECOVERY_USED -> R.string.audit_recovery
        AuditEventType.PASSWORD_CHANGED -> R.string.audit_pw_changed
        AuditEventType.RECOVERY_KIT_ROTATED -> R.string.audit_kit_rotated
        AuditEventType.BACKUP_SYNCED -> R.string.audit_backup_synced
        AuditEventType.BACKUP_VERIFIED -> R.string.audit_backup_verified
        AuditEventType.BACKUP_EXPORTED -> R.string.audit_backup_exported
        AuditEventType.AUTO_WIPE_TRIGGERED -> R.string.audit_auto_wipe
    }
    val tint = when (entry.type) {
        AuditEventType.UNLOCK_FAILED, AuditEventType.AUTO_WIPE_TRIGGERED -> GhostColors.Danger
        AuditEventType.RECOVERY_USED -> GhostColors.Warning
        AuditEventType.BACKUP_VERIFIED, AuditEventType.BACKUP_SYNCED -> GhostColors.GreenSoft
        else -> GhostColors.Text
    }
    val time = remember(entry.timestampMs) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.timestampMs))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = if (entry.detail != null) "${stringResource(labelRes)} · ${entry.detail}" else stringResource(labelRes),
            style = MaterialTheme.typography.bodySmall,
            color = tint,
        )
        Text(time, style = GhostText.Meta)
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
    KeyboardLanguages(host)
    SavedImagesSettings(host)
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

/**
 * Saving copied images, adding some from the photo picker, and deleting them all. The photo
 * picker hands over only the images chosen, so the app needs no access to the photo library.
 */
@Composable
private fun SavedImagesSettings(host: GhostHost) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = host.settings
    var saving by remember { mutableStateOf(settings.saveImages) }
    var confirmClear by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val gallery by host.lockManager.images.collectAsState()
    val images by remember(gallery) { gallery?.images ?: MutableStateFlow(emptyList<SavedImage>()) }.collectAsState()

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICKED_IMAGES)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            var added = 0
            var skipped = 0
            for (uri in uris) {
                val bytes = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            val output = ByteArrayOutputStream()
                            val buffer = ByteArray(BUFFER_SIZE)
                            val limit = LockManager.MAX_IMAGE_BYTES + 1
                            while (output.size() < limit) {
                                val read = input.read(buffer, 0, minOf(buffer.size, limit - output.size()))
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
                when (bytes?.let { host.lockManager.storeImage(it) }) {
                    ImageResult.SAVED -> added++
                    ImageResult.ALREADY_SAVED -> Unit
                    else -> skipped++
                }
            }
            message = context.getString(R.string.images_added, added) +
                if (skipped > 0) " " + context.getString(R.string.images_skipped, skipped) else ""
        }
    }

    SwitchRow(R.string.save_images, saving, "save_images_switch") {
        saving = it
        settings.saveImages = it
    }
    Text(stringResource(R.string.save_images_note), style = MaterialTheme.typography.bodySmall, color = GhostColors.Muted)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        GhostOutlinedButton(
            onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            modifier = Modifier.weight(1f).testTag("images_add"),
        ) {
            Text(stringResource(R.string.images_add), maxLines = 1)
        }
        GhostOutlinedButton(
            onClick = { confirmClear = true },
            enabled = images.isNotEmpty(),
            modifier = Modifier.weight(1f).testTag("images_clear"),
        ) {
            Text(stringResource(R.string.images_clear, images.size), maxLines = 1)
        }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = GhostColors.Green) }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.images_clear_title)) },
            text = { Text(stringResource(R.string.images_clear_body, images.size)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch { host.lockManager.clearImages() }
                }) {
                    Text(stringResource(R.string.images_clear_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** Each language's name in that language, as people look for it. */
private val KEYBOARD_LANGUAGE_NAMES = mapOf(
    "en" to "English",
    "ar" to "العربية",
    "ru" to "Русский",
    "fr" to "Français",
    "de" to "Deutsch",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyboardLanguages(host: GhostHost) {
    val settings = host.settings
    var chosen by remember { mutableStateOf(settings.keyboardLanguages) }
    Text(stringResource(R.string.keyboard_languages), style = MaterialTheme.typography.labelLarge)
    Text(stringResource(R.string.keyboard_languages_note), style = MaterialTheme.typography.bodySmall, color = GhostColors.Muted)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GhostSettings.KEYBOARD_LANGUAGES.forEach { code ->
            val selected = code in chosen
            FilterChip(
                selected = selected,
                // The keyboard needs at least one language, so the last one stays on.
                onClick = {
                    val next = if (selected) chosen - code else chosen + code
                    if (next.isNotEmpty()) {
                        settings.keyboardLanguages = next
                        chosen = settings.keyboardLanguages
                    }
                },
                label = { Text(KEYBOARD_LANGUAGE_NAMES[code] ?: code) },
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
                modifier = Modifier.testTag("keyboard_language_$code"),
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

private sealed interface ExportRequest {
    data class Standard(val passphrase: String) : ExportRequest
    data class Recovery(val includePinned: Boolean) : ExportRequest
}

@Composable
private fun BackupButtons(
    host: GhostHost,
    lockManager: LockManager,
    repository: VaultRepository,
    history: HistoryRepository,
    onScanRecoveryQr: (((String) -> Unit) -> Unit)?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<BackupMessage?>(null) }
    var busy by remember { mutableStateOf(false) }
    var exportDialog by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<ExportRequest?>(null) }
    var importBytes by remember { mutableStateOf<ByteArray?>(null) }

    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BACKUP_MIME_TYPE),
    ) { uri ->
        val req = pendingExport
        pendingExport = null
        if (uri == null || req == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val (result, fp) = when (req) {
                is ExportRequest.Standard -> exportStandardTo(context, uri, repository, req.passphrase)
                is ExportRequest.Recovery -> exportRecoveryTo(context, uri, lockManager, req.includePinned)
            }
            if (result == BackupMessage.Exported) host.autoBackup.markManualBackupDone(fp)
            message = result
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
            onConfirm = { request ->
                exportDialog = false
                pendingExport = request
                val suffix = if (request is ExportRequest.Recovery) "-recovery" else ""
                createDocument.launch("dotghostboard-${LocalDate.now()}$suffix.vault")
            },
        )
    }
    importBytes?.let { bytes ->
        ImportDialog(
            onDismiss = { importBytes = null },
            onScanRecoveryQr = onScanRecoveryQr,
            onConfirm = { passphrase ->
                importBytes = null
                busy = true
                scope.launch {
                    message = importFrom(bytes, passphrase, repository, history)
                    busy = false
                }
            },
        )
    }
}

private sealed interface BackupMessage {
    data object Exported : BackupMessage
    data class Imported(val result: ImportResult, val pinnedImported: Int = 0) : BackupMessage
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
        is BackupMessage.Imported -> if (message.pinnedImported > 0) {
            stringResource(R.string.import_done_with_clips, message.result.imported, message.pinnedImported, message.result.skipped)
        } else {
            stringResource(R.string.import_done, message.result.imported, message.result.skipped)
        }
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

private suspend fun exportStandardTo(
    context: Context,
    uri: Uri,
    repository: VaultRepository,
    passphrase: String,
): Pair<BackupMessage, String?> = withContext(Dispatchers.Default) {
    try {
        val bytes = VaultBackup.create(repository.exportItems(), passphrase)
        withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No output stream")
            stream.use { it.write(bytes) }
        }
        BackupMessage.Exported to VaultBackup.shortFingerprint(bytes)
    } catch (error: VaultBackupException) {
        (if (error.error == VaultBackupError.TOO_LARGE) BackupMessage.TooLarge else BackupMessage.WriteFailed) to null
    } catch (_: IOException) {
        BackupMessage.WriteFailed to null
    } catch (_: OutOfMemoryError) {
        BackupMessage.OutOfMemory to null
    }
}

private suspend fun exportRecoveryTo(
    context: Context,
    uri: Uri,
    lockManager: LockManager,
    includePinned: Boolean,
): Pair<BackupMessage, String?> = withContext(Dispatchers.Default) {
    try {
        val bytes = lockManager.createRecoveryBackupV3(includePinned) ?: return@withContext BackupMessage.Locked to null
        withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No output stream")
            stream.use { it.write(bytes) }
        }
        BackupMessage.Exported to VaultBackup.shortFingerprint(bytes)
    } catch (error: VaultBackupException) {
        (if (error.error == VaultBackupError.TOO_LARGE) BackupMessage.TooLarge else BackupMessage.WriteFailed) to null
    } catch (_: IOException) {
        BackupMessage.WriteFailed to null
    } catch (_: OutOfMemoryError) {
        BackupMessage.OutOfMemory to null
    }
}

private suspend fun importFrom(
    bytes: ByteArray,
    passphrase: String,
    repository: VaultRepository,
    history: HistoryRepository,
): BackupMessage = withContext(Dispatchers.Default) {
    try {
        val bundle = VaultBackup.openBundle(bytes, passphrase)
        val result = repository.import(bundle.items) ?: return@withContext BackupMessage.Locked
        val pinnedImported = if (bundle.pinnedClips.isNotEmpty()) history.importPinnedClips(bundle.pinnedClips) else 0
        BackupMessage.Imported(result, pinnedImported)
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
private fun ExportDialog(onDismiss: () -> Unit, onConfirm: (ExportRequest) -> Unit) {
    var recoveryMode by remember { mutableStateOf(false) }
    var includePinned by remember { mutableStateOf(true) }
    var passphrase by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GhostColors.CardElevated,
        title = { Text(stringResource(R.string.export_backup)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(
                        selected = !recoveryMode,
                        onClick = { recoveryMode = false },
                        label = { Text(stringResource(R.string.export_mode_standard)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = GhostColors.GreenDark,
                            selectedLabelColor = GhostColors.Green,
                        ),
                    )
                    FilterChip(
                        selected = recoveryMode,
                        onClick = { recoveryMode = true },
                        label = { Text(stringResource(R.string.export_mode_recovery)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = GhostColors.GreenDark,
                            selectedLabelColor = GhostColors.Green,
                        ),
                    )
                }
                if (!recoveryMode) {
                    Text(stringResource(R.string.export_body), color = GhostColors.Muted, style = MaterialTheme.typography.bodySmall)
                    SecretField(passphrase, { passphrase = it }, stringResource(R.string.backup_passphrase), Modifier.testTag("export_passphrase"), imeAction = ImeAction.Next)
                    SecretField(confirm, { confirm = it }, stringResource(R.string.backup_passphrase_confirm), Modifier.testTag("export_confirm"), imeAction = ImeAction.Done)
                } else {
                    Text(stringResource(R.string.export_recovery_body), color = GhostColors.Muted, style = MaterialTheme.typography.bodySmall)
                    SwitchRow(R.string.auto_backup_include_pinned, includePinned, "export_include_pinned") { includePinned = it }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (recoveryMode) onConfirm(ExportRequest.Recovery(includePinned))
                    else onConfirm(ExportRequest.Standard(passphrase))
                },
                enabled = recoveryMode || (KeyHierarchy.isAcceptablePassword(passphrase) && passphrase == confirm),
                modifier = Modifier.testTag("export_submit"),
            ) {
                Text(stringResource(R.string.export_choose_file))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ImportDialog(
    onDismiss: () -> Unit,
    onScanRecoveryQr: (((String) -> Unit) -> Unit)?,
    onConfirm: (String) -> Unit,
) {
    var passphrase by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GhostColors.CardElevated,
        title = { Text(stringResource(R.string.import_backup)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SecretField(
                    passphrase,
                    { passphrase = it },
                    stringResource(R.string.import_passphrase_hint),
                    Modifier.testTag("import_passphrase"),
                    imeAction = ImeAction.Done,
                    onImeAction = { if (passphrase.isNotEmpty()) onConfirm(passphrase) },
                )
                if (onScanRecoveryQr != null) {
                    GhostOutlinedButton(
                        onClick = { onScanRecoveryQr { scanned -> passphrase = scanned } },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(GhostIcons.QrCode, contentDescription = null, tint = GhostColors.Green, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.scan_qr_button))
                    }
                }
            }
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
private const val MAX_PICKED_IMAGES = 20
