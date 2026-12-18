package dev.dotsuite.ghostboard.feature.lock

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import dev.dotsuite.ghostboard.core.crypto.KeyHierarchy
import dev.dotsuite.ghostboard.core.data.LockManager
import dev.dotsuite.ghostboard.core.data.PendingRecoveryKit
import dev.dotsuite.ghostboard.core.data.RecoveryResult
import dev.dotsuite.ghostboard.core.data.UnlockResult
import dev.dotsuite.ghostboard.core.ui.GhostButton
import dev.dotsuite.ghostboard.core.ui.GhostCard
import dev.dotsuite.ghostboard.core.ui.GhostHeader
import dev.dotsuite.ghostboard.core.ui.GhostNotice
import dev.dotsuite.ghostboard.core.ui.GhostOutlinedButton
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

    SecretField(
        value = password,
        onValueChange = { password = it },
        label = stringResource(R.string.new_password),
        enabled = enabled,
        isError = tooShort,
        modifier = Modifier.testTag("new_password"),
    )
    StrengthMeter(password)
    SecretField(
        value = confirm,
        onValueChange = { confirm = it },
        label = stringResource(R.string.confirm_password),
        enabled = enabled,
        isError = mismatch,
        modifier = Modifier.testTag("confirm_password"),
    )
    if (tooShort) ErrorText(stringResource(R.string.password_too_short, KeyHierarchy.MIN_PASSWORD_LENGTH))
    if (mismatch) ErrorText(stringResource(R.string.passwords_do_not_match))
    errorText?.let { ErrorText(it) }
    GhostButton(
        onClick = { onSubmit(password) },
        enabled = enabled && KeyHierarchy.isAcceptablePassword(password) && password == confirm,
        modifier = Modifier.fillMaxWidth().testTag("submit_password"),
    ) {
        Text(submitLabel)
    }
    if (!enabled) CircularProgressIndicator()
}

@Composable
fun SetupScreen(lockManager: LockManager) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LockColumn {
        GhostHeader()
        Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.setup_body))
        GhostNotice(stringResource(R.string.setup_warning))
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

@Composable
fun UnlockScreen(lockManager: LockManager, authenticator: BiometricAuthenticator, onForgotPassword: () -> Unit) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<UnlockError?>(null) }
    var waitUntilMs by remember { mutableLongStateOf(0L) }
    var waitSeconds by remember { mutableLongStateOf(0L) }
    val biometric = remember { lockManager.biometricUnlockAvailable() && authenticator.isAvailable() }
    val promptTitle = stringResource(R.string.biometric_prompt_title)
    val promptNegative = stringResource(R.string.use_password)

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
        GhostHeader()
        Text(stringResource(R.string.unlock_title), style = MaterialTheme.typography.titleLarge)
        SecretField(
            value = password,
            onValueChange = { password = it },
            label = stringResource(R.string.password),
            enabled = !busy,
            isError = error == UnlockError.WRONG_PASSWORD,
            modifier = Modifier.testTag("unlock_password"),
        )
        when (error) {
            UnlockError.WRONG_PASSWORD -> ErrorText(stringResource(R.string.wrong_password))
            UnlockError.OUT_OF_MEMORY -> ErrorText(stringResource(R.string.out_of_memory))
            UnlockError.BIOMETRIC_CHANGED -> ErrorText(stringResource(R.string.biometric_changed))
            null -> Unit
        }
        if (waitSeconds > 0) ErrorText(stringResource(R.string.retry_wait, waitSeconds))
        GhostButton(
            onClick = {
                busy = true
                error = null
                scope.launch {
                    when (val result = lockManager.unlockWithPassword(password)) {
                        UnlockResult.Success -> Unit
                        UnlockResult.WrongPassword -> error = UnlockError.WRONG_PASSWORD
                        UnlockResult.OutOfMemory -> error = UnlockError.OUT_OF_MEMORY
                        is UnlockResult.Wait -> waitUntilMs = System.currentTimeMillis() + result.millis
                    }
                    busy = false
                }
            },
            enabled = !busy && password.isNotEmpty() && waitSeconds == 0L,
            modifier = Modifier.fillMaxWidth().testTag("unlock_submit"),
        ) {
            Text(stringResource(R.string.unlock))
        }
        if (biometric) {
            GhostOutlinedButton(
                onClick = ::promptBiometric,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().testTag("unlock_biometric"),
            ) {
                Text(stringResource(R.string.unlock_with_biometric))
            }
        }
        TextButton(onClick = onForgotPassword, modifier = Modifier.testTag("forgot_password")) {
            Text(stringResource(R.string.forgot_password))
        }
        if (busy) CircularProgressIndicator()
    }
}

private enum class UnlockError { WRONG_PASSWORD, OUT_OF_MEMORY, BIOMETRIC_CHANGED }

@Composable
fun RecoveryEntryScreen(lockManager: LockManager, onCancel: () -> Unit) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<RecoveryResult?>(null) }
    LockColumn {
        Text(stringResource(R.string.recovery_entry_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.recovery_entry_body))
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text(stringResource(R.string.recovery_key)) },
            enabled = !busy,
            isError = result == RecoveryResult.TYPO || result == RecoveryResult.WRONG_KEY,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
            ),
            modifier = Modifier.fillMaxWidth().testTag("recovery_input"),
        )
        when (result) {
            RecoveryResult.TYPO -> ErrorText(stringResource(R.string.recovery_typo))
            RecoveryResult.WRONG_KEY -> ErrorText(stringResource(R.string.recovery_wrong))
            else -> Unit
        }
        GhostButton(
            onClick = {
                busy = true
                scope.launch {
                    result = lockManager.unlockWithRecovery(input)
                    busy = false
                }
            },
            enabled = !busy && input.isNotBlank(),
            modifier = Modifier.fillMaxWidth().testTag("recovery_submit"),
        ) {
            Text(stringResource(R.string.recovery_continue))
        }
        TextButton(onClick = onCancel) { Text(stringResource(R.string.back)) }
    }
}

@Composable
fun PasswordResetScreen(lockManager: LockManager) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LockColumn {
        Text(stringResource(R.string.reset_title), style = MaterialTheme.typography.titleLarge)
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

/**
 * Shows a new kit and proves it was written down before it replaces the previous one.
 * The key can't be copied or screenshotted here, on purpose.
 */
@Composable
fun RecoveryKitScreen(lockManager: LockManager, onCancel: (() -> Unit)? = null, onConfirmed: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val kit: PendingRecoveryKit = remember { lockManager.newRecoveryKit() }
    val checkIndex = remember(kit) { Random.nextInt(kit.groups.size) }
    var writtenDown by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var mismatch by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    LockColumn {
        Text(stringResource(R.string.kit_title), style = MaterialTheme.typography.titleLarge)
        if (!writtenDown) {
            Text(stringResource(R.string.kit_body))
            GhostNotice(stringResource(R.string.kit_warning))
            GhostCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = kit.groups.chunked(GROUPS_PER_LINE).joinToString("\n") { it.joinToString("  ") },
                    fontFamily = FontFamily.Monospace,
                    // Always left to right, so groups can't reorder in an Arabic layout.
                    style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr),
                    modifier = Modifier.padding16().testTag("kit_key"),
                )
            }
            GhostButton(
                onClick = { writtenDown = true },
                modifier = Modifier.fillMaxWidth().testTag("kit_written"),
            ) {
                Text(stringResource(R.string.kit_written))
            }
        } else {
            Text(stringResource(R.string.kit_check, checkIndex + 1))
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
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                ),
                modifier = Modifier.fillMaxWidth().testTag("kit_check_input"),
            )
            if (mismatch) ErrorText(stringResource(R.string.kit_mismatch))
            GhostButton(
                onClick = {
                    if (input.trim().equals(kit.groups[checkIndex], ignoreCase = true)) {
                        busy = true
                        scope.launch {
                            if (lockManager.confirmRecoveryKit(kit)) onConfirmed()
                            busy = false
                        }
                    } else {
                        mismatch = true
                    }
                },
                enabled = !busy && input.isNotBlank(),
                modifier = Modifier.fillMaxWidth().testTag("kit_confirm"),
            ) {
                Text(stringResource(R.string.kit_confirm))
            }
            TextButton(onClick = { writtenDown = false }) { Text(stringResource(R.string.kit_show_again)) }
        }
        onCancel?.let { cancel ->
            TextButton(onClick = cancel) { Text(stringResource(R.string.kit_cancel)) }
        }
    }
}

@Composable
fun CorruptedScreen() {
    LockColumn {
        Text(stringResource(R.string.corrupted_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.corrupted_body))
    }
}

@Composable
private fun ErrorText(text: String) {
    Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

private fun Modifier.padding16() = padding(16.dp)

private const val GROUPS_PER_LINE = 3
