package dev.dotsuite.ghostboard.feature.vault

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dotsuite.ghostboard.core.crypto.GuardianShard
import dev.dotsuite.ghostboard.core.crypto.Otp
import dev.dotsuite.ghostboard.core.data.GhostHost
import dev.dotsuite.ghostboard.core.data.HistoryRepository
import dev.dotsuite.ghostboard.core.data.VaultRepository
import dev.dotsuite.ghostboard.core.ui.GhostColors
import dev.dotsuite.ghostboard.core.ui.GhostHeader
import dev.dotsuite.ghostboard.core.ui.GhostIcons
import dev.dotsuite.ghostboard.core.ui.GhostSegmentTab
import dev.dotsuite.ghostboard.feature.history.HistoryScreen
import dev.dotsuite.ghostboard.feature.lock.BiometricAuthenticator
import dev.dotsuite.ghostboard.feature.lock.RecoveryKitScreen
import kotlinx.coroutines.launch

private enum class Tab { HISTORY, VAULT, OTP }

private sealed interface Route {
    data object Main : Route
    data class Detail(val id: String) : Route
    data class Edit(val id: String?) : Route

    /** Sends a clip to the Vault. The clip is removed once the secret is saved. */
    data class FromClip(val clipId: String) : Route
    data object Settings : Route
    data object ChangePassword : Route
    data object NewRecoveryKit : Route
    data object SendToComputer : Route
}

/** Route state only holds IDs, and all of it is discarded when the app locks. */
@Composable
fun VaultApp(
    host: GhostHost,
    repository: VaultRepository,
    history: HistoryRepository,
    authenticator: BiometricAuthenticator,
    versionName: String,
    reviewTokens: Boolean = false,
    onReminders: () -> Unit = {},
    onScanRecoveryQr: (((String) -> Unit) -> Unit)? = null,
    onSaveEmergencyPdf: ((groups: List<String>, qrPayload: String) -> Unit)? = null,
    onSaveGuardianShardsPdf: ((shards: List<GuardianShard>) -> Unit)? = null,
    onScanOtp: (((List<String>) -> Unit) -> Unit)? = null,
) {
    val lockManager = host.lockManager
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = remember { SecureClipboard(context.applicationContext) }
    var route by remember { mutableStateOf<Route>(Route.Main) }
    var tab by remember { mutableStateOf(if (reviewTokens) Tab.VAULT else Tab.HISTORY) }

    BackHandler(enabled = route != Route.Main) {
        route = when (val current = route) {
            is Route.Edit -> current.id?.let(Route::Detail) ?: Route.Main
            Route.ChangePassword, Route.NewRecoveryKit -> Route.Settings
            else -> Route.Main
        }
    }

    when (val current = route) {
        Route.Main -> Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            GhostHeader {
                // An icon, not text: a text button pushed Settings off narrow screens.
                IconButton(onClick = onReminders, modifier = Modifier.testTag("reminders")) {
                    Icon(
                        imageVector = GhostIcons.Bell,
                        contentDescription = stringResource(R.string.token_reminders),
                        tint = GhostColors.Muted,
                        modifier = Modifier.size(21.dp),
                    )
                }
                IconButton(onClick = lockManager::lock, modifier = Modifier.testTag("lock")) {
                    Icon(
                        imageVector = GhostIcons.PrivateKey,
                        contentDescription = stringResource(R.string.lock),
                        tint = GhostColors.Muted,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = { route = Route.Settings }, modifier = Modifier.testTag("settings")) {
                    Icon(
                        imageVector = GhostIcons.Settings,
                        contentDescription = stringResource(R.string.settings),
                        tint = GhostColors.Muted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            val clips by history.items.collectAsState()
            val records by repository.records.collectAsState()
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(GhostColors.Card)
                    .border(1.dp, GhostColors.CardBorder, RoundedCornerShape(12.dp))
                    .padding(4.dp),
            ) {
                GhostSegmentTab(
                    selected = tab == Tab.HISTORY,
                    icon = GhostIcons.Clipboard,
                    label = stringResource(R.string.tab_history),
                    count = clips.size,
                    onClick = { tab = Tab.HISTORY },
                    modifier = Modifier.testTag("tab_history"),
                )
                GhostSegmentTab(
                    selected = tab == Tab.VAULT,
                    icon = GhostIcons.Vault,
                    label = stringResource(R.string.tab_vault),
                    count = records.count { it.category != Otp.VAULT_CATEGORY },
                    onClick = { tab = Tab.VAULT },
                    modifier = Modifier.testTag("tab_vault"),
                )
                GhostSegmentTab(
                    selected = tab == Tab.OTP,
                    icon = GhostIcons.Shield,
                    label = stringResource(R.string.tab_2fa),
                    count = records.count { it.category == Otp.VAULT_CATEGORY },
                    onClick = { tab = Tab.OTP },
                    modifier = Modifier.testTag("tab_2fa"),
                )
            }
            when (tab) {
                Tab.HISTORY -> HistoryScreen(
                    history = history,
                    onCopy = clipboard::copyPlain,
                    onSendToVault = { route = Route.FromClip(it.id) },
                )
                Tab.VAULT -> VaultListScreen(
                    initialFilter = if (reviewTokens) "token" else null,
                    repository = repository,
                    onOpen = { route = Route.Detail(it) },
                    onAdd = { route = Route.Edit(null) },
                )
                Tab.OTP -> OtpListScreen(
                    repository = repository,
                    lockManager = lockManager,
                    clipboard = clipboard,
                    onScan = onScanOtp,
                    onSendToComputer = { route = Route.SendToComputer },
                    onOpenPassword = { route = Route.Detail(it) },
                )
            }
        }
        is Route.Detail -> VaultDetailScreen(
            repository = repository,
            id = current.id,
            clipboard = clipboard,
            onEdit = { route = Route.Edit(current.id) },
            onClose = { route = Route.Main },
        )
        is Route.Edit -> VaultEditScreen(
            repository = repository,
            id = current.id,
            onDone = { savedId -> route = Route.Detail(savedId) },
            onCancel = { route = current.id?.let(Route::Detail) ?: Route.Main },
        )
        is Route.FromClip -> {
            val clip = remember(current.clipId) { history.items.value.firstOrNull { it.id == current.clipId } }
            VaultEditScreen(
                repository = repository,
                id = null,
                initialSecret = clip?.text.orEmpty(),
                onDone = { savedId ->
                    scope.launch { history.delete(current.clipId) }
                    tab = Tab.VAULT
                    route = Route.Detail(savedId)
                },
                onCancel = { route = Route.Main },
            )
        }
        Route.Settings -> SettingsScreen(
            host = host,
            lockManager = lockManager,
            repository = repository,
            history = history,
            authenticator = authenticator,
            versionName = versionName,
            onChangePassword = { route = Route.ChangePassword },
            onNewRecoveryKit = { route = Route.NewRecoveryKit },
            onScanRecoveryQr = onScanRecoveryQr,
            onClose = { route = Route.Main },
        )
        Route.SendToComputer -> SendToComputerScreen(repository = repository, onClose = { route = Route.Main })
        Route.ChangePassword -> ChangePasswordScreen(
            lockManager = lockManager,
            onDone = { route = Route.Settings },
        )
        Route.NewRecoveryKit -> RecoveryKitScreen(
            lockManager = lockManager,
            onCancel = { route = Route.Settings },
            onConfirmed = { route = Route.Settings },
            onSaveEmergencyPdf = onSaveEmergencyPdf,
            onSaveGuardianShardsPdf = onSaveGuardianShardsPdf,
        )
    }
}
