package dev.dotsuite.ghostboard.feature.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.dotsuite.ghostboard.core.crypto.PasswordStrength
import dev.dotsuite.ghostboard.core.crypto.PasswordTools
import dev.dotsuite.ghostboard.core.ui.GhostColors
import dev.dotsuite.ghostboard.core.ui.GhostIcons

/** Secrets stay in plain `remember`, never in saved state that could reach the disk. */
@Composable
fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Password,
    imeAction: ImeAction = ImeAction.Default,
    onImeAction: (() -> Unit)? = null,
    supportingText: String? = null,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        supportingText = supportingText?.let { text -> { Text(text, color = GhostColors.Muted) } },
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        isError = isError,
        singleLine = singleLine,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = GhostColors.Field,
            unfocusedContainerColor = GhostColors.Field,
            disabledContainerColor = GhostColors.Field,
            focusedBorderColor = GhostColors.GreenBorder,
            unfocusedBorderColor = GhostColors.FieldBorder,
            errorBorderColor = GhostColors.Danger,
            cursorColor = GhostColors.Green,
        ),
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            autoCorrectEnabled = false,
            imeAction = imeAction,
        ),
        keyboardActions = if (onImeAction != null) {
            KeyboardActions(
                onDone = { onImeAction() },
                onGo = { onImeAction() },
                onSend = { onImeAction() },
            )
        } else {
            KeyboardActions.Default
        },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    imageVector = if (visible) GhostIcons.EyeOff else GhostIcons.Eye,
                    contentDescription = stringResource(if (visible) R.string.hide else R.string.show),
                    tint = if (visible) GhostColors.Green else GhostColors.Muted,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
    )
}

@Composable
fun StrengthMeter(password: String, modifier: Modifier = Modifier) {
    if (password.isEmpty()) return
    val strength = PasswordTools.strength(password)
    val (segments, label, color) = when (strength) {
        PasswordStrength.WEAK -> Triple(1, R.string.strength_weak, GhostColors.Danger)
        PasswordStrength.FAIR -> Triple(2, R.string.strength_fair, GhostColors.Warning)
        PasswordStrength.GOOD -> Triple(3, R.string.strength_good, GhostColors.GreenSoft)
        PasswordStrength.STRONG -> Triple(4, R.string.strength_strong, GhostColors.Green)
    }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(4) { index ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (index < segments) color else GhostColors.CardElevated),
                )
            }
        }
        Text(
            text = stringResource(label),
            color = color,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.testTag("strength"),
        )
    }
}

/** A scrollable, keyboard-aware column shared by the full-screen lock flows. */
@Composable
internal fun LockColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}
