package dev.dotsuite.ghostboard.feature.lock

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.dotsuite.ghostboard.core.crypto.ShamirRecovery
import dev.dotsuite.ghostboard.core.crypto.ShardCombineError
import dev.dotsuite.ghostboard.core.crypto.ShardCombineResult
import dev.dotsuite.ghostboard.core.crypto.VaultBackup
import dev.dotsuite.ghostboard.core.crypto.VaultBackupBundle
import dev.dotsuite.ghostboard.core.crypto.VaultBackupError
import dev.dotsuite.ghostboard.core.crypto.VaultBackupException
import dev.dotsuite.ghostboard.core.data.LockManager
import dev.dotsuite.ghostboard.core.ui.GhostBadge
import dev.dotsuite.ghostboard.core.ui.GhostButton
import dev.dotsuite.ghostboard.core.ui.GhostCard
import dev.dotsuite.ghostboard.core.ui.GhostColors
import dev.dotsuite.ghostboard.core.ui.GhostIcons
import dev.dotsuite.ghostboard.core.ui.GhostOutlinedButton
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * First-launch disaster recovery flow: restores a `.vault` backup (v1, v2, or dual-unlock DGBR)
 * from the phone, USB flash drive, or laptop before creating an empty Vault.
 */
@Composable
fun RestoreBackupScreen(
    lockManager: LockManager,
    onCancel: () -> Unit,
    onRestored: () -> Unit = {},
    onScanRecoveryQr: (((String) -> Unit) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var fileBytes by remember { mutableStateOf<ByteArray?>(null) }
    var shardsMode by remember { mutableStateOf(false) }
    var credential by remember { mutableStateOf("") }
    var shard1 by remember { mutableStateOf("") }
    var shard2 by remember { mutableStateOf("") }
    var unlockedBundle by remember { mutableStateOf<VaultBackupBundle?>(null) }
    var busy by remember { mutableStateOf(false) }
    var errorRes by remember { mutableStateOf<Int?>(null) }

    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        errorRes = null
        unlockedBundle = null
        scope.launch {
            val bytes = readLimitedBackup(context, uri)
            if (bytes == null) {
                errorRes = R.string.restore_err_read
                fileBytes = null
            } else {
                fileBytes = bytes
            }
            busy = false
        }
    }

    fun tryUnlockBackup() {
        val bytes = fileBytes ?: return
        if (busy) return
        val secretToUse = if (shardsMode) {
            if (shard1.isBlank() || shard2.isBlank()) return
            when (val combined = ShamirRecovery.combine(shard1, shard2)) {
                is ShardCombineResult.Failure -> {
                    errorRes = when (combined.error) {
                        ShardCombineError.DUPLICATE_INDEX -> R.string.shard_err_duplicate
                        ShardCombineError.INVALID_SHARD, ShardCombineError.INCOMPATIBLE_SET -> R.string.shard_err_invalid
                    }
                    return
                }
                is ShardCombineResult.Success -> {
                    val display = combined.key.display()
                    combined.key.clear()
                    display
                }
            }
        } else {
            if (credential.isBlank()) return
            credential
        }
        busy = true
        errorRes = null
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                try {
                    Result.success(VaultBackup.openBundle(bytes, secretToUse))
                } catch (e: VaultBackupException) {
                    Result.failure(e)
                } catch (e: OutOfMemoryError) {
                    Result.failure(e)
                }
            }
            result.onSuccess { bundle ->
                unlockedBundle = bundle
                credential = ""
                shard1 = ""
                shard2 = ""
            }.onFailure { err ->
                errorRes = when (err) {
                    is VaultBackupException -> when (err.error) {
                        VaultBackupError.AUTH_FAILED -> R.string.restore_err_auth
                        VaultBackupError.BAD_MAGIC, VaultBackupError.TRUNCATED -> R.string.restore_err_format
                        VaultBackupError.UNSUPPORTED_VERSION -> R.string.restore_err_version
                        VaultBackupError.TOO_LARGE -> R.string.restore_err_large
                        VaultBackupError.INVALID_PAYLOAD -> R.string.restore_err_damaged
                    }
                    is OutOfMemoryError -> R.string.out_of_memory
                    else -> R.string.restore_err_read
                }
            }
            busy = false
        }
    }

    LockColumn {
        Spacer(Modifier.height(8.dp))
        InlineScreenHeader(
            icon = GhostIcons.Backup,
            title = stringResource(R.string.restore_title),
            subtitle = stringResource(R.string.restore_body),
        )

        if (unlockedBundle == null) {
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GhostOutlinedButton(
                        onClick = { openDocument.launch(arrayOf("*/*")) },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().testTag("restore_pick_file"),
                    ) {
                        Icon(GhostIcons.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.restore_choose_file))
                    }
                    fileBytes?.let { bytes ->
                        GhostBadge(
                            text = stringResource(R.string.restore_file_selected, (bytes.size / 1024).coerceAtLeast(1)),
                            icon = GhostIcons.Check,
                            color = GhostColors.GreenSoft,
                        )
                        if (!shardsMode) {
                            SecretField(
                                value = credential,
                                onValueChange = {
                                    credential = it
                                    errorRes = null
                                },
                                label = stringResource(R.string.restore_key_label),
                                enabled = !busy,
                                isError = errorRes != null,
                                imeAction = ImeAction.Done,
                                onImeAction = ::tryUnlockBackup,
                                modifier = Modifier.testTag("restore_credential"),
                            )
                            if (onScanRecoveryQr != null) {
                                GhostOutlinedButton(
                                    onClick = {
                                        onScanRecoveryQr { scanned ->
                                            if (ShamirRecovery.isValidShard(scanned)) {
                                                shardsMode = true
                                                shard1 = scanned
                                            } else {
                                                credential = scanned
                                            }
                                            errorRes = null
                                        }
                                    },
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth().testTag("restore_scan_qr"),
                                ) {
                                    Icon(GhostIcons.QrCode, contentDescription = null, tint = GhostColors.Green, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.scan_recovery_qr))
                                }
                            }
                        } else {
                            ShardInputField(
                                value = shard1,
                                onValueChange = { shard1 = it; errorRes = null },
                                label = stringResource(R.string.shard_first_label),
                                enabled = !busy,
                                onScanQr = onScanRecoveryQr,
                                modifier = Modifier.testTag("restore_shard_1"),
                            )
                            ShardInputField(
                                value = shard2,
                                onValueChange = { shard2 = it; errorRes = null },
                                label = stringResource(R.string.shard_second_label),
                                enabled = !busy,
                                onScanQr = onScanRecoveryQr,
                                modifier = Modifier.testTag("restore_shard_2"),
                            )
                        }
                        GhostButton(
                            onClick = ::tryUnlockBackup,
                            enabled = !busy && if (shardsMode) (shard1.isNotBlank() && shard2.isNotBlank()) else credential.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().testTag("restore_unlock"),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(color = GhostColors.Green, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(stringResource(R.string.restore_unlock_btn))
                        }
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(
                                onClick = {
                                    shardsMode = !shardsMode
                                    errorRes = null
                                },
                                enabled = !busy,
                            ) {
                                Text(
                                    text = stringResource(if (shardsMode) R.string.shards_mode_single else R.string.shards_mode_toggle),
                                    color = GhostColors.GreenSoft,
                                )
                            }
                        }
                    }
                    errorRes?.let { res ->
                        Text(stringResource(res), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else {
            val bundle = unlockedBundle!!
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GhostBadge(
                        text = stringResource(R.string.restore_ready, bundle.items.size, bundle.pinnedClips.size),
                        icon = GhostIcons.Check,
                        color = GhostColors.Green,
                    )
                    Text(
                        text = stringResource(R.string.restore_set_password),
                        style = MaterialTheme.typography.bodyMedium,
                        color = GhostColors.Muted,
                    )
                    NewPasswordForm(
                        submitLabel = stringResource(R.string.restore_finish_btn),
                        enabled = !busy,
                        errorText = errorRes?.let { stringResource(it) },
                        onSubmit = { newPassword ->
                            busy = true
                            errorRes = null
                            scope.launch {
                                val ok = lockManager.setUpAndRestore(newPassword, bundle)
                                if (ok) {
                                    onRestored()
                                } else {
                                    errorRes = R.string.out_of_memory
                                }
                                busy = false
                            }
                        },
                    )
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextButton(onClick = onCancel, enabled = !busy) {
                Text(stringResource(R.string.back), color = GhostColors.Muted)
            }
        }
    }
}

private suspend fun readLimitedBackup(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
    try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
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
