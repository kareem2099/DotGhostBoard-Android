package dev.dotsuite.ghostboard.feature.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dotsuite.ghostboard.core.crypto.GuardianShard
import dev.dotsuite.ghostboard.core.crypto.KeyHierarchy
import dev.dotsuite.ghostboard.core.crypto.ShamirRecovery
import dev.dotsuite.ghostboard.core.crypto.ShardCombineError
import dev.dotsuite.ghostboard.core.crypto.ShardCombineResult
import dev.dotsuite.ghostboard.core.data.LockManager
import dev.dotsuite.ghostboard.core.data.PendingRecoveryKit
import dev.dotsuite.ghostboard.core.data.RecoveryResult
import dev.dotsuite.ghostboard.core.data.UnlockResult
import dev.dotsuite.ghostboard.core.ui.GhostBadge
import dev.dotsuite.ghostboard.core.ui.GhostButton
import dev.dotsuite.ghostboard.core.ui.GhostCard
import dev.dotsuite.ghostboard.core.ui.GhostColors
import dev.dotsuite.ghostboard.core.ui.GhostIcons
import dev.dotsuite.ghostboard.core.ui.GhostNotice
import dev.dotsuite.ghostboard.core.ui.GhostOutlinedButton
import dev.dotsuite.ghostboard.core.ui.GhostText
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun NewPasswordForm(
    submitLabel: String,
    enabled: Boolean,
    errorText: String?,
    onSubmit: (String) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val tooShort = password.isNotEmpty() && !KeyHierarchy.isAcceptablePassword(password)
    val mismatch = confirm.isNotEmpty() && password != confirm
    val canSubmit = enabled && KeyHierarchy.isAcceptablePassword(password) && password == confirm

    SecretField(
        value = password,
        onValueChange = { password = it },
        label = stringResource(R.string.new_password),
        enabled = enabled,
        isError = tooShort,
        imeAction = ImeAction.Next,
        supportingText = if (!tooShort) stringResource(R.string.password_too_short, KeyHierarchy.MIN_PASSWORD_LENGTH) else null,
        modifier = Modifier.testTag("new_password"),
    )
    StrengthMeter(password)
    SecretField(
        value = confirm,
        onValueChange = { confirm = it },
        label = stringResource(R.string.confirm_password),
        enabled = enabled,
        isError = mismatch,
        imeAction = ImeAction.Done,
        onImeAction = { if (canSubmit) onSubmit(password) },
        modifier = Modifier.testTag("confirm_password"),
    )
    if (tooShort) ErrorText(stringResource(R.string.password_too_short, KeyHierarchy.MIN_PASSWORD_LENGTH))
    if (mismatch) ErrorText(stringResource(R.string.passwords_do_not_match))
    errorText?.let { ErrorText(it) }
    GhostButton(
        onClick = { onSubmit(password) },
        enabled = canSubmit,
        modifier = Modifier.fillMaxWidth().testTag("submit_password"),
    ) {
        if (!enabled) {
            CircularProgressIndicator(
                color = GhostColors.Green,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(submitLabel)
    }
}

@Composable
fun SetupScreen(
    lockManager: LockManager,
    onRestoreBackup: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LockColumn {
        Spacer(Modifier.height(8.dp))
        BrandHero(
            title = stringResource(R.string.setup_title),
            subtitle = stringResource(R.string.setup_body),
        )
        GhostNotice(stringResource(R.string.setup_warning))
        GhostCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(18.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                NewPasswordForm(
                    submitLabel = stringResource(R.string.create_vault),
                    enabled = !busy,
                    errorText = if (failed) stringResource(R.string.out_of_memory) else null,
                    onSubmit = { password ->
                        busy = true
                        failed = false
                        scope.launch {
                            failed = !lockManager.setUp(password)
                            busy = false
                        }
                    },
                )
            }
        }
        if (onRestoreBackup != null) {
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.restore_entry_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = GhostColors.Muted,
                    )
                    GhostOutlinedButton(
                        onClick = onRestoreBackup,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().testTag("restore_backup"),
                    ) {
                        Icon(GhostIcons.Backup, contentDescription = null, tint = GhostColors.Green, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.restore_entry_cta))
                    }
                }
            }
        }
    }
}

@Composable
fun UnlockScreen(lockManager: LockManager, authenticator: BiometricAuthenticator, onForgotPassword: () -> Unit) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<UnlockError?>(null) }
    var attemptsLeft by remember { mutableStateOf(lockManager.remainingAttemptsBeforeWipe()) }
    var waitUntilMs by remember { mutableLongStateOf(0L) }
    var waitSeconds by remember { mutableLongStateOf(0L) }
    val biometric = remember { lockManager.biometricUnlockAvailable() && authenticator.isAvailable() }
    val promptTitle = stringResource(R.string.biometric_prompt_title)
    val promptNegative = stringResource(R.string.use_password)

    fun submitUnlock() {
        if (busy || password.isEmpty() || waitSeconds != 0L) return
        busy = true
        error = null
        scope.launch {
            when (val result = lockManager.unlockWithPassword(password)) {
                UnlockResult.Success, UnlockResult.Wiped -> Unit
                UnlockResult.WrongPassword -> {
                    error = UnlockError.WRONG_PASSWORD
                    attemptsLeft = lockManager.remainingAttemptsBeforeWipe()
                }
                UnlockResult.OutOfMemory -> error = UnlockError.OUT_OF_MEMORY
                is UnlockResult.Wait -> {
                    waitUntilMs = System.currentTimeMillis() + result.millis
                    attemptsLeft = lockManager.remainingAttemptsBeforeWipe()
                }
            }
            busy = false
        }
    }

    fun promptBiometric() {
        scope.launch {
            val cipher = lockManager.biometricUnlockCipher()
            if (cipher == null) {
                error = UnlockError.BIOMETRIC_CHANGED
                return@launch
            }
            val authorized = authenticator.authenticate(cipher, promptTitle, promptNegative) ?: return@launch
            busy = true
            if (!lockManager.completeBiometricUnlock(authorized)) error = UnlockError.BIOMETRIC_CHANGED
            busy = false
        }
    }

    LaunchedEffect(Unit) {
        if (biometric) promptBiometric()
    }
    LaunchedEffect(waitUntilMs) {
        while (true) {
            waitSeconds = ((waitUntilMs - System.currentTimeMillis() + 999) / 1000).coerceAtLeast(0)
            if (waitSeconds == 0L) break
            delay(250)
        }
    }

    LockColumn {
        Spacer(Modifier.height(28.dp))
        BrandHero(
            statusBadge = stringResource(R.string.unlock_title),
        )
        GhostCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(18.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SecretField(
                    value = password,
                    onValueChange = { password = it },
                    label = stringResource(R.string.password),
                    enabled = !busy,
                    isError = error == UnlockError.WRONG_PASSWORD,
                    imeAction = ImeAction.Done,
                    onImeAction = ::submitUnlock,
                    modifier = Modifier.testTag("unlock_password"),
                )
                when (error) {
                    UnlockError.WRONG_PASSWORD -> ErrorText(stringResource(R.string.wrong_password))
                    UnlockError.OUT_OF_MEMORY -> ErrorText(stringResource(R.string.out_of_memory))
                    UnlockError.BIOMETRIC_CHANGED -> ErrorText(stringResource(R.string.biometric_changed))
                    null -> Unit
                }
                if (waitSeconds > 0) ErrorText(stringResource(R.string.retry_wait, waitSeconds))
                attemptsLeft?.let { left ->
                    GhostNotice(stringResource(R.string.wipe_warning_attempts, left))
                }
                GhostButton(
                    onClick = ::submitUnlock,
                    enabled = !busy && password.isNotEmpty() && waitSeconds == 0L,
                    modifier = Modifier.fillMaxWidth().testTag("unlock_submit"),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            color = GhostColors.Green,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(stringResource(R.string.unlock))
                }
                if (biometric) {
                    GhostOutlinedButton(
                        onClick = ::promptBiometric,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().testTag("unlock_biometric"),
                    ) {
                        Icon(GhostIcons.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.unlock_with_biometric))
                    }
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextButton(onClick = onForgotPassword, modifier = Modifier.testTag("forgot_password")) {
                Text(stringResource(R.string.forgot_password), color = GhostColors.Muted)
            }
        }
    }
}

private enum class UnlockError { WRONG_PASSWORD, OUT_OF_MEMORY, BIOMETRIC_CHANGED }

@Composable
fun RecoveryEntryScreen(
    lockManager: LockManager,
    onCancel: () -> Unit,
    onScanRecoveryQr: (((String) -> Unit) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var shardsMode by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var shard1 by remember { mutableStateOf("") }
    var shard2 by remember { mutableStateOf("") }
    var shardErrorRes by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<RecoveryResult?>(null) }

    fun submit() {
        if (busy) return
        if (shardsMode) {
            if (shard1.isBlank() || shard2.isBlank()) return
            shardErrorRes = null
            result = null
            when (val combined = ShamirRecovery.combine(shard1, shard2)) {
                is ShardCombineResult.Failure -> {
                    shardErrorRes = when (combined.error) {
                        ShardCombineError.DUPLICATE_INDEX -> R.string.shard_err_duplicate
                        ShardCombineError.INVALID_SHARD, ShardCombineError.INCOMPATIBLE_SET -> R.string.shard_err_invalid
                    }
                    return
                }
                is ShardCombineResult.Success -> {
                    val keyDisplay = combined.key.display()
                    combined.key.clear()
                    busy = true
                    scope.launch {
                        result = lockManager.unlockWithRecovery(keyDisplay)
                        busy = false
                    }
                }
            }
            return
        }
        if (input.isBlank()) return
        busy = true
        scope.launch {
            result = lockManager.unlockWithRecovery(input)
            busy = false
        }
    }

    LockColumn {
        Spacer(Modifier.height(12.dp))
        InlineScreenHeader(
            icon = GhostIcons.Key,
            title = stringResource(R.string.recovery_entry_title),
            subtitle = stringResource(R.string.recovery_entry_body),
        )
        GhostCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(18.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!shardsMode) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        label = { Text(stringResource(R.string.recovery_key)) },
                        enabled = !busy,
                        isError = result == RecoveryResult.TYPO || result == RecoveryResult.WRONG_KEY,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = GhostColors.Field,
                            unfocusedContainerColor = GhostColors.Field,
                            focusedBorderColor = GhostColors.GreenBorder,
                            unfocusedBorderColor = GhostColors.FieldBorder,
                            cursorColor = GhostColors.Green,
                        ),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        modifier = Modifier.fillMaxWidth().testTag("recovery_input"),
                    )
                    if (onScanRecoveryQr != null) {
                        GhostOutlinedButton(
                            onClick = {
                                onScanRecoveryQr { scanned ->
                                    if (ShamirRecovery.isValidShard(scanned)) {
                                        shardsMode = true
                                        shard1 = scanned
                                        shardErrorRes = null
                                    } else {
                                        input = scanned
                                    }
                                    result = null
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().testTag("recovery_scan_qr"),
                        ) {
                            Icon(GhostIcons.QrCode, contentDescription = null, tint = GhostColors.Green, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.scan_recovery_qr))
                        }
                    }
                } else {
                    ShardInputField(
                        value = shard1,
                        onValueChange = { shard1 = it; shardErrorRes = null; result = null },
                        label = stringResource(R.string.shard_first_label),
                        enabled = !busy,
                        onScanQr = onScanRecoveryQr,
                        modifier = Modifier.testTag("recovery_shard_1"),
                    )
                    ShardInputField(
                        value = shard2,
                        onValueChange = { shard2 = it; shardErrorRes = null; result = null },
                        label = stringResource(R.string.shard_second_label),
                        enabled = !busy,
                        onScanQr = onScanRecoveryQr,
                        modifier = Modifier.testTag("recovery_shard_2"),
                    )
                    shardErrorRes?.let { ErrorText(stringResource(it)) }
                }
                when (result) {
                    RecoveryResult.TYPO -> ErrorText(stringResource(R.string.recovery_typo))
                    RecoveryResult.WRONG_KEY -> ErrorText(stringResource(R.string.recovery_wrong))
                    else -> Unit
                }
                GhostButton(
                    onClick = ::submit,
                    enabled = !busy && if (shardsMode) (shard1.isNotBlank() && shard2.isNotBlank()) else input.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("recovery_submit"),
                ) {
                    Text(stringResource(R.string.recovery_continue))
                }
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(
                        onClick = {
                            shardsMode = !shardsMode
                            shardErrorRes = null
                            result = null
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
        }
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.back), color = GhostColors.Muted) }
        }
    }
}

@Composable
internal fun ShardInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    onScanQr: (((String) -> Unit) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            enabled = enabled,
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = GhostColors.Field,
                unfocusedContainerColor = GhostColors.Field,
                focusedBorderColor = GhostColors.GreenBorder,
                unfocusedBorderColor = GhostColors.FieldBorder,
                cursorColor = GhostColors.Green,
            ),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
            ),
            modifier = modifier.fillMaxWidth(),
        )
        if (onScanQr != null) {
            GhostOutlinedButton(
                onClick = { onScanQr(onValueChange) },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(GhostIcons.QrCode, contentDescription = null, tint = GhostColors.Green, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.shard_scan_btn))
            }
        }
    }
}

@Composable
fun PasswordResetScreen(lockManager: LockManager) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LockColumn {
        Spacer(Modifier.height(12.dp))
        InlineScreenHeader(
            icon = GhostIcons.Key,
            title = stringResource(R.string.reset_title),
        )
        GhostCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(18.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                NewPasswordForm(
                    submitLabel = stringResource(R.string.save_password),
                    enabled = !busy,
                    errorText = if (failed) stringResource(R.string.out_of_memory) else null,
                    onSubmit = { password ->
                        busy = true
                        scope.launch {
                            failed = !lockManager.resetPassword(password)
                            busy = false
                        }
                    },
                )
            }
        }
    }
}

/**
 * Shows a new kit and proves it was written down before it replaces the previous one.
 * The key can't be copied or screenshotted here, on purpose.
 */
@Composable
fun RecoveryKitScreen(
    lockManager: LockManager,
    onCancel: (() -> Unit)? = null,
    onConfirmed: () -> Unit = {},
    onSaveEmergencyPdf: ((groups: List<String>, qrPayload: String) -> Unit)? = null,
    onSaveGuardianShardsPdf: ((shards: List<GuardianShard>) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val kit: PendingRecoveryKit = remember { lockManager.newRecoveryKit() }
    val checkIndex = remember(kit) { Random.nextInt(kit.groups.size) }
    var writtenDown by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var mismatch by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun confirmKit() {
        if (busy || input.isBlank()) return
        if (input.trim().equals(kit.groups[checkIndex], ignoreCase = true)) {
            busy = true
            scope.launch {
                if (lockManager.confirmRecoveryKit(kit)) onConfirmed()
                busy = false
            }
        } else {
            mismatch = true
        }
    }

    LockColumn {
        Spacer(Modifier.height(8.dp))
        InlineScreenHeader(
            icon = GhostIcons.Shield,
            title = stringResource(R.string.kit_title),
            subtitle = if (!writtenDown) stringResource(R.string.kit_body) else stringResource(R.string.kit_check, checkIndex + 1),
        )
        if (!writtenDown) {
            GhostNotice(stringResource(R.string.kit_warning))
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GhostColors.Field)
                        .padding(18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = kit.groups.chunked(GROUPS_PER_LINE).joinToString("\n") { it.joinToString("  ") },
                        fontFamily = FontFamily.Monospace,
                        color = GhostColors.Green,
                        // Always left to right, so groups can't reorder in an Arabic layout.
                        style = MaterialTheme.typography.titleMedium.copy(
                            textDirection = TextDirection.Ltr,
                            lineHeight = 28.sp,
                            letterSpacing = 1.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        modifier = Modifier.testTag("kit_key"),
                    )
                }
            }
            if (onSaveEmergencyPdf != null) {
                GhostOutlinedButton(
                    onClick = { onSaveEmergencyPdf(kit.groups, kit.qrPayload) },
                    modifier = Modifier.fillMaxWidth().testTag("kit_save_pdf"),
                ) {
                    Icon(GhostIcons.QrCode, contentDescription = null, tint = GhostColors.Green, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.kit_save_pdf))
                }
            }
            if (onSaveGuardianShardsPdf != null) {
                GhostOutlinedButton(
                    onClick = { onSaveGuardianShardsPdf(kit.splitGuardianShards()) },
                    modifier = Modifier.fillMaxWidth().testTag("kit_save_shards"),
                ) {
                    Icon(GhostIcons.Shield, contentDescription = null, tint = GhostColors.GreenSoft, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.kit_save_shards_pdf))
                }
                Text(
                    text = stringResource(R.string.kit_shards_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = GhostColors.Muted,
                )
            }
            GhostButton(
                onClick = { writtenDown = true },
                modifier = Modifier.fillMaxWidth().testTag("kit_written"),
            ) {
                Icon(GhostIcons.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.kit_written))
            }
        } else {
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = {
                            input = it
                            mismatch = false
                        },
                        label = { Text(stringResource(R.string.kit_group_label, checkIndex + 1)) },
                        singleLine = true,
                        isError = mismatch,
                        enabled = !busy,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = GhostColors.Field,
                            unfocusedContainerColor = GhostColors.Field,
                            focusedBorderColor = GhostColors.GreenBorder,
                            unfocusedBorderColor = GhostColors.FieldBorder,
                            cursorColor = GhostColors.Green,
                        ),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { confirmKit() }),
                        modifier = Modifier.fillMaxWidth().testTag("kit_check_input"),
                    )
                    if (mismatch) ErrorText(stringResource(R.string.kit_mismatch))
                    GhostButton(
                        onClick = ::confirmKit,
                        enabled = !busy && input.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().testTag("kit_confirm"),
                    ) {
                        Text(stringResource(R.string.kit_confirm))
                    }
                }
            }
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TextButton(onClick = { writtenDown = false }) {
                    Text(stringResource(R.string.kit_show_again), color = GhostColors.Muted)
                }
            }
        }
        onCancel?.let { cancel ->
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TextButton(onClick = cancel) { Text(stringResource(R.string.kit_cancel), color = GhostColors.Muted) }
            }
        }
    }
}

@Composable
fun CorruptedScreen() {
    LockColumn {
        Spacer(Modifier.height(12.dp))
        InlineScreenHeader(
            icon = GhostIcons.Warning,
            title = stringResource(R.string.corrupted_title),
            subtitle = stringResource(R.string.corrupted_body),
            danger = true,
        )
    }
}

/** Centered brand emblem + wordmark + optional status pill or headline for Unlock & Setup. */
@Composable
private fun BrandHero(
    statusBadge: String? = null,
    title: String? = null,
    subtitle: String? = null,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(62.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(GhostColors.GreenDark)
                .border(1.dp, GhostColors.GreenBorder, RoundedCornerShape(18.dp)),
        ) {
            Icon(
                imageVector = GhostIcons.Ghost,
                contentDescription = null,
                tint = GhostColors.Green,
                modifier = Modifier.size(34.dp),
            )
        }
        Text(
            text = "DotGhostBoard",
            style = GhostText.Brand.copy(fontSize = 21.sp),
        )
        if (statusBadge != null) {
            GhostBadge(
                text = statusBadge,
                icon = GhostIcons.PrivateKey,
                color = GhostColors.Muted,
            )
        }
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = GhostColors.Text,
                textAlign = TextAlign.Center,
            )
        }
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = GhostColors.Muted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Compact inline header (icon beside title) for Recovery, Reset, and Kit screens. */
@Composable
internal fun InlineScreenHeader(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    danger: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (danger) GhostColors.DangerDark else GhostColors.GreenDark)
                    .border(1.dp, if (danger) GhostColors.DangerBorder else GhostColors.GreenBorder, RoundedCornerShape(11.dp)),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (danger) GhostColors.Danger else GhostColors.Green,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = GhostColors.Text,
            )
        }
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = GhostColors.Muted,
            )
        }
    }
}

@Composable
private fun ErrorText(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

private const val GROUPS_PER_LINE = 3
