package dev.dotsuite.ghostboard.feature.vault

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import dev.dotsuite.ghostboard.core.crypto.BridgeException
import dev.dotsuite.ghostboard.core.crypto.BridgeWrongCode
import dev.dotsuite.ghostboard.core.crypto.Otp
import dev.dotsuite.ghostboard.core.crypto.OtpAccount
import dev.dotsuite.ghostboard.core.crypto.OtpCoverage
import dev.dotsuite.ghostboard.core.crypto.OtpException
import dev.dotsuite.ghostboard.core.crypto.OtpExport
import dev.dotsuite.ghostboard.core.crypto.OtpImport
import dev.dotsuite.ghostboard.core.crypto.OtpPasswordRequired
import dev.dotsuite.ghostboard.core.crypto.OtpWrongPassword
import dev.dotsuite.ghostboard.core.crypto.QrBridge
import dev.dotsuite.ghostboard.core.crypto.VaultBackupItem
import dev.dotsuite.ghostboard.core.crypto.VaultRecord
import dev.dotsuite.ghostboard.core.data.LockManager
import dev.dotsuite.ghostboard.core.data.VaultRepository
import dev.dotsuite.ghostboard.core.ui.GhostBadge
import dev.dotsuite.ghostboard.core.ui.GhostButton
import dev.dotsuite.ghostboard.core.ui.GhostCard
import dev.dotsuite.ghostboard.core.ui.GhostColors
import dev.dotsuite.ghostboard.core.ui.GhostEmptyState
import dev.dotsuite.ghostboard.core.ui.GhostIcons
import dev.dotsuite.ghostboard.core.ui.GhostOutlinedButton
import dev.dotsuite.ghostboard.core.ui.GhostSearchField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A 2FA account stored as a Vault record in the `2fa` category. */
data class StoredOtp(val record: VaultRecord, val account: OtpAccount, val favorite: Boolean)

/** Favorites and hidden coverage sites. Item ids and site names only; no secrets. */
class OtpPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("otp", Context.MODE_PRIVATE)

    fun favorites(): Set<String> = prefs.getStringSet(FAVORITES, emptySet()).orEmpty()

    fun setFavorite(id: String, favorite: Boolean, existing: Set<String>) {
        val ids = (favorites() intersect existing).let { if (favorite) it + id else it - id }
        prefs.edit().putStringSet(FAVORITES, ids).apply()
    }

    fun hiddenSites(): Set<String> = prefs.getStringSet(HIDDEN, emptySet()).orEmpty()

    fun hideSites(keys: Collection<String>) {
        prefs.edit().putStringSet(HIDDEN, hiddenSites() + keys).apply()
    }

    private companion object {
        const val FAVORITES = "favorites"
        const val HIDDEN = "coverage_hidden"
    }
}

/** Decodes every 2FA record; favorites first, then by name. Unusable links are skipped. */
fun otpAccounts(records: List<VaultRecord>, favorites: Set<String>): List<StoredOtp> =
    records.filter { it.category == Otp.VAULT_CATEGORY }.mapNotNull { record ->
        try {
            StoredOtp(record, Otp.parseOtpauth(record.secret), record.id in favorites)
        } catch (_: OtpException) {
            null
        }
    }.sortedWith(compareBy({ !it.favorite }, { it.account.issuer.lowercase() }, { it.account.account.lowercase() }))

private fun isDuplicate(existing: List<StoredOtp>, account: OtpAccount) = existing.any {
    it.account.secret.contentEquals(account.secret) &&
        it.account.issuer.equals(account.issuer, ignoreCase = true) &&
        it.account.account.equals(account.account, ignoreCase = true)
}

private val avatarPalette = listOf(
    0xFF1F3A2A, 0xFF2A2F45, 0xFF3A2A35, 0xFF2D3A1F, 0xFF3A331F, 0xFF1F363A, 0xFF35243A, 0xFF3A2424,
).map { Color(it) }

private fun initials(text: String): String {
    val words = text.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    return when {
        words.isEmpty() -> "2F"
        words.size == 1 -> words[0].take(1).uppercase()
        else -> (words[0].take(1) + words[1].take(1)).uppercase()
    }
}

sealed interface OtpScanResult {
    data class Accounts(val accounts: List<OtpAccount>, val skipped: Int) : OtpScanResult
    data class Bridge(val parts: List<String>) : OtpScanResult
}

/** Interprets what the scanner collected. */
fun interpretScan(texts: List<String>): OtpScanResult {
    if (texts.isNotEmpty() && texts.all(QrBridge::looksLikePart)) return OtpScanResult.Bridge(texts)
    val accounts = mutableListOf<OtpAccount>()
    var skipped = 0
    texts.forEach { text ->
        if (text.trim().lowercase().startsWith("otpauth-migration://")) {
            val batch = Otp.parseMigration(text)
            accounts += batch.accounts
            skipped += batch.skipped
        } else {
            accounts += Otp.parseOtpauth(text)
        }
    }
    return OtpScanResult.Accounts(accounts, skipped)
}

/** The 2FA tab. */
@Composable
internal fun OtpListScreen(
    repository: VaultRepository,
    lockManager: LockManager,
    clipboard: SecureClipboard,
    onScan: (((List<String>) -> Unit) -> Unit)?,
    onSendToComputer: () -> Unit,
    onOpenPassword: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember { OtpPreferences(context) }
    val scope = rememberCoroutineScope()
    val records by repository.records.collectAsState()
    var favoritesVersion by remember { mutableIntStateOf(0) }
    val favorites = remember(favoritesVersion, records) { prefs.favorites() }
    val accounts = remember(records, favorites) { otpAccounts(records, favorites) }
    var hiddenVersion by remember { mutableIntStateOf(0) }
    val coverage = remember(records, accounts, hiddenVersion) {
        OtpCoverage.build(records, accounts.associate { it.record.id to it.account }, prefs.hiddenSites())
    }
    var query by remember { mutableStateOf("") }
    val visible = remember(accounts, query) {
        val q = query.trim()
        if (q.isEmpty()) accounts
        else accounts.filter { it.account.issuer.contains(q, true) || it.account.account.contains(q, true) }
    }
    val now by produceState(System.currentTimeMillis() / 1000.0) {
        while (true) {
            value = System.currentTimeMillis() / 1000.0
            delay(250)
        }
    }
    var message by remember { mutableStateOf<String?>(null) }
    var showManual by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<List<OtpAccount>?>(null) }
    var bridgeParts by remember { mutableStateOf<List<String>?>(null) }
    var pendingImport by remember { mutableStateOf<ByteArray?>(null) }
    var confirmFor by remember { mutableStateOf<(() -> Unit)?>(null) }
    var exportPassword by remember { mutableStateOf<String?>(null) }
    var askExportPassword by remember { mutableStateOf(false) }
    var showCoverage by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<StoredOtp?>(null) }
    var deleting by remember { mutableStateOf<StoredOtp?>(null) }
    var showingQr by remember { mutableStateOf<StoredOtp?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val hotpShown = remember { mutableStateOf<Pair<String, String>?>(null) }

    val msgAdded = stringResource(R.string.otp_added)
    val msgNone = stringResource(R.string.otp_nothing_new)
    val msgCopied = stringResource(R.string.otp_copied)
    val msgExported = stringResource(R.string.otp_exported)

    fun requireConfirm(action: () -> Unit) {
        if (lockManager.recentlyConfirmed()) action() else confirmFor = action
    }

    fun handleScan(texts: List<String>) {
        try {
            when (val result = interpretScan(texts)) {
                is OtpScanResult.Bridge -> bridgeParts = result.parts
                is OtpScanResult.Accounts -> review = result.accounts.filterNot { isDuplicate(accounts, it) }
                    .also { if (it.isEmpty()) message = msgNone }
            }
        } catch (error: OtpException) {
            message = error.message
        }
    }

    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readAtMost(OtpImport.MAX_EXPORT_BYTES + 1) }
                }.getOrNull()
            }
            if (bytes == null) {
                message = context.getString(R.string.otp_read_failed)
                return@launch
            }
            try {
                val result = OtpImport.parseExport(bytes)
                review = result.accounts.filterNot { isDuplicate(accounts, it) }.also { if (it.isEmpty()) message = msgNone }
            } catch (_: OtpPasswordRequired) {
                pendingImport = bytes
            } catch (error: OtpException) {
                message = error.message
            }
        }
    }

    val saveExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        val password = exportPassword
        exportPassword = null
        if (uri == null || password == null) return@rememberLauncherForActivityResult
        val list = accounts.map { it.account to it.favorite }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val data = OtpExport.buildAegisExport(list, password)
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(data) } != null
                }.getOrDefault(false)
            }
            message = if (ok) msgExported.format(list.size) else context.getString(R.string.otp_export_failed)
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(onClick = { onScan?.invoke(::handleScan) }, enabled = onScan != null, modifier = Modifier.weight(1f).testTag("otp_scan")) {
                Icon(GhostIcons.QrCode, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.otp_scan), maxLines = 1)
            }
            GhostOutlinedButton(onClick = { showManual = true }, modifier = Modifier.weight(1f).testTag("otp_manual")) {
                Icon(GhostIcons.Key, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.otp_enter_key), maxLines = 1)
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("otp_menu")) {
                    Icon(GhostIcons.Settings, stringResource(R.string.otp_more), tint = GhostColors.Muted)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.otp_import_file)) }, onClick = {
                        menuOpen = false
                        openFile.launch(arrayOf("*/*"))
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.otp_send_to_computer)) }, enabled = accounts.isNotEmpty(), onClick = {
                        menuOpen = false
                        requireConfirm(onSendToComputer)
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.otp_export)) }, enabled = accounts.isNotEmpty(), onClick = {
                        menuOpen = false
                        requireConfirm { askExportPassword = true }
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.otp_coverage)) }, onClick = {
                        menuOpen = false
                        showCoverage = true
                    })
                }
            }
        }
        if (accounts.size > 4) {
            GhostSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.otp_search),
                clearDescription = stringResource(R.string.cancel),
            )
        }
        message?.let { text ->
            LaunchedEffect(text) {
                delay(4000)
                if (message == text) message = null
            }
            Text(text, color = GhostColors.GreenSoft, fontSize = 13.sp, modifier = Modifier.testTag("otp_message"))
        }
        if (query.isBlank() && coverage.missing2fa.isNotEmpty()) {
            CoverageBanner(coverage.missing2fa.map { it.name }) { showCoverage = true }
        }
        if (visible.isEmpty()) {
            GhostEmptyState(
                icon = if (accounts.isEmpty()) GhostIcons.Shield else GhostIcons.Search,
                message = stringResource(if (accounts.isEmpty()) R.string.otp_empty else R.string.no_results),
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(visible, key = { it.record.id }) { stored ->
                    val site = coverage.forOtp(stored.record.id)
                    OtpCard(
                        stored = stored,
                        now = now,
                        hotpCode = hotpShown.value?.takeIf { it.first == stored.record.id }?.second,
                        hasPassword = site?.passwords?.isNotEmpty() == true,
                        needsBackupCodes = site?.needsBackupCodes == true,
                        onCopy = {
                            if (stored.account.kind == "hotp") {
                                scope.launch {
                                    val advanced = stored.account.withCounter(stored.account.counter + 1)
                                    val saved = repository.save(
                                        stored.record.copy(secret = Otp.toOtpauth(advanced), updatedAtMs = repository.now()),
                                    )
                                    if (saved) {
                                        val code = Otp.codeFor(stored.account)
                                        hotpShown.value = stored.record.id to code
                                        clipboard.copy(code)
                                        message = msgCopied
                                    }
                                }
                            } else {
                                clipboard.copy(Otp.codeFor(stored.account))
                                message = msgCopied
                            }
                        },
                        onFavorite = {
                            prefs.setFavorite(stored.record.id, !stored.favorite, accounts.map { it.record.id }.toSet())
                            favoritesVersion++
                        },
                        onCopyPassword = site?.passwords?.firstOrNull()?.let { id ->
                            { onOpenPassword(id) }
                        },
                        onRename = { renaming = stored },
                        onShowQr = { requireConfirm { showingQr = stored } },
                        onDelete = { deleting = stored },
                    )
                }
            }
        }
    }

    LaunchedEffect(hotpShown.value) {
        if (hotpShown.value != null) {
            delay(30_000)
            hotpShown.value = null
        }
    }

    if (showManual) {
        ManualOtpDialog(onDismiss = { showManual = false }) { account ->
            showManual = false
            review = listOf(account).filterNot { isDuplicate(accounts, it) }.also { if (it.isEmpty()) message = msgNone }
        }
    }
    review?.takeIf { it.isNotEmpty() }?.let { found ->
        ReviewDialog(found, onDismiss = { review = null }) { chosen ->
            review = null
            scope.launch {
                val items = chosen.map { VaultBackupItem(it.title, Otp.VAULT_CATEGORY, Otp.toOtpauth(it), emptyList(), null) }
                val result = repository.import(items)
                message = if (result != null) msgAdded.format(result.imported) else null
            }
        }
    }
    pendingImport?.let { bytes ->
        PasswordDialog(
            title = stringResource(R.string.otp_import_password_title),
            body = stringResource(R.string.otp_import_password_body),
            onDismiss = { pendingImport = null },
        ) { password, setError ->
            try {
                val result = OtpImport.parseExport(bytes, password)
                pendingImport = null
                review = result.accounts.filterNot { isDuplicate(accounts, it) }.also { if (it.isEmpty()) message = msgNone }
            } catch (_: OtpWrongPassword) {
                setError(context.getString(R.string.otp_wrong_password))
            } catch (error: OtpException) {
                pendingImport = null
                message = error.message
            }
        }
    }
    bridgeParts?.let { parts ->
        TransferCodeDialog(onDismiss = { bridgeParts = null }) { code, setError ->
            val receiver = QrBridge.Receiver()
            try {
                parts.forEach { receiver.add(it) }
                val items = receiver.open(code, System.currentTimeMillis() / 1000)
                bridgeParts = null
                scope.launch {
                    val result = repository.import(items)
                    message = if (result != null) {
                        context.getString(R.string.otp_received, result.imported, result.skipped)
                    } else {
                        null
                    }
                }
            } catch (_: BridgeWrongCode) {
                setError(context.getString(R.string.otp_wrong_transfer_code))
            } catch (error: BridgeException) {
                bridgeParts = null
                message = error.message
            } finally {
                receiver.clear()
            }
        }
    }
    confirmFor?.let { action ->
        ConfirmPasswordDialog(lockManager, onDismiss = { confirmFor = null }) {
            confirmFor = null
            action()
        }
    }
    if (askExportPassword) {
        NewPasswordDialog(onDismiss = { askExportPassword = false }) { password ->
            askExportPassword = false
            exportPassword = password
            saveExport.launch("dotghostboard-2fa.json")
        }
    }
    if (showCoverage) {
        CoverageDialog(coverage, onDismiss = { showCoverage = false }) { keys ->
            prefs.hideSites(keys)
            hiddenVersion++
        }
    }
    renaming?.let { stored ->
        RenameDialog(stored.account, onDismiss = { renaming = null }) { issuer, name ->
            renaming = null
            val renamed = stored.account.withNames(issuer, name)
            scope.launch {
                repository.save(
                    stored.record.copy(title = renamed.title, secret = Otp.toOtpauth(renamed), updatedAtMs = repository.now()),
                )
            }
        }
    }
    deleting?.let { stored ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.otp_delete_title)) },
            text = { Text(stringResource(R.string.otp_delete_body, stored.account.title)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch { repository.delete(stored.record.id) }
                }) { Text(stringResource(R.string.otp_delete), color = GhostColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    showingQr?.let { stored ->
        QrDialog(stored.account.title, listOf(Otp.toOtpauth(stored.account)), onDismiss = { showingQr = null })
    }
}

@Composable
private fun CoverageBanner(names: List<String>, onOpen: () -> Unit) {
    val shown = names.take(3).joinToString(", ") + if (names.size > 3) " …" else ""
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(GhostColors.WarningDark)
            .border(1.dp, GhostColors.WarningBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen)
            .padding(12.dp)
            .testTag("otp_coverage_banner"),
    ) {
        Icon(GhostIcons.Shield, null, tint = GhostColors.Warning, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(10.dp))
        Text(
            stringResource(R.string.otp_coverage_banner, names.size, shown),
            color = GhostColors.Text,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun OtpCard(
    stored: StoredOtp,
    now: Double,
    hotpCode: String?,
    hasPassword: Boolean,
    needsBackupCodes: Boolean,
    onCopy: () -> Unit,
    onFavorite: () -> Unit,
    onCopyPassword: (() -> Unit)?,
    onRename: () -> Unit,
    onShowQr: () -> Unit,
    onDelete: () -> Unit,
) {
    val a = stored.account
    val name = a.issuer.ifEmpty { a.account }.ifEmpty { "2FA" }
    val totp = a.kind == "totp"
    val left = if (totp) Otp.secondsLeft(a, now) else 0.0
    val urgent = totp && left <= 5.0
    val code = when {
        totp -> Otp.codeFor(a, now)
        hotpCode != null -> hotpCode
        else -> "••• •••"
    }
    var menu by remember { mutableStateOf(false) }
    GhostCard(pinned = stored.favorite, modifier = Modifier.fillMaxWidth().clickable(onClick = onCopy).testTag("otp_card")) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(40.dp).clip(CircleShape)
                    .background(avatarPalette[Math.floorMod(name.lowercase().hashCode(), avatarPalette.size)]),
            ) {
                Text(initials(name), color = GhostColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
            Spacer(Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (stored.favorite) {
                        Icon(GhostIcons.PinFilled, null, tint = GhostColors.Pin, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.size(4.dp))
                    }
                    Text(
                        name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = GhostColors.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (a.issuer.isNotEmpty() && a.account.isNotEmpty()) {
                    Text(a.account, color = GhostColors.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    if (a.isSteam) code else Otp.formatCode(code),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (urgent) GhostColors.Danger else GhostColors.Text,
                    modifier = Modifier.testTag("otp_code"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (urgent) {
                        Text(
                            Otp.formatCode(Otp.codeFor(a, now + a.period)),
                            fontFamily = FontFamily.Monospace,
                            color = GhostColors.Meta,
                            fontSize = 12.sp,
                        )
                    }
                    if (hasPassword) GhostBadge(stringResource(R.string.otp_badge_password), color = GhostColors.GreenSoft)
                    if (needsBackupCodes) GhostBadge(stringResource(R.string.otp_badge_no_codes), color = GhostColors.Warning)
                    if (a.isSteam) GhostBadge("Steam", color = GhostColors.Muted)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (totp) CountdownRing(left, a.period)
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(GhostIcons.Edit, stringResource(R.string.otp_more), tint = GhostColors.Muted, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(if (stored.favorite) R.string.otp_unpin else R.string.otp_pin)) },
                            onClick = { menu = false; onFavorite() },
                        )
                        if (onCopyPassword != null) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.otp_open_password)) }, onClick = { menu = false; onCopyPassword() })
                        }
                        DropdownMenuItem(text = { Text(stringResource(R.string.otp_rename)) }, onClick = { menu = false; onRename() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.otp_show_qr)) }, onClick = { menu = false; onShowQr() })
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.otp_delete), color = GhostColors.Danger) },
                            onClick = { menu = false; onDelete() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CountdownRing(secondsLeft: Double, period: Int) {
    val fraction = (secondsLeft / period).toFloat().coerceIn(0f, 1f)
    val color = when {
        secondsLeft <= 5 -> GhostColors.Danger
        secondsLeft <= 10 -> GhostColors.Warning
        else -> GhostColors.GreenSoft
    }
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(34.dp)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 3.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(GhostColors.CardBorder, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            drawArc(color, -90f, 360f * fraction, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
        }
        Text(secondsLeft.toInt().plus(1).coerceAtMost(period).toString(), color = color, fontSize = 11.sp)
    }
}

// ── Dialogs ──

@Composable
private fun ManualOtpDialog(onDismiss: () -> Unit, onAdd: (OtpAccount) -> Unit) {
    var issuer by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("totp") }
    var error by remember { mutableStateOf<String?>(null) }
    fun build(): OtpAccount = when (kind) {
        Otp.STEAM -> OtpAccount(Otp.decodeSecret(key), issuer.trim().ifEmpty { "Steam" }, name.trim(), digits = Otp.STEAM_DIGITS, encoder = Otp.STEAM)
        "hotp" -> OtpAccount(Otp.decodeSecret(key), issuer.trim(), name.trim(), kind = "hotp")
        else -> OtpAccount(Otp.decodeSecret(key), issuer.trim(), name.trim())
    }
    val preview = remember(key, kind, issuer, name) {
        if (key.isBlank()) null else runCatching { Otp.formatCode(Otp.codeFor(build())) }.getOrNull()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.otp_enter_key)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(issuer, { issuer = it }, label = { Text(stringResource(R.string.otp_issuer)) }, singleLine = true)
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.otp_account)) }, singleLine = true)
                OutlinedTextField(
                    key, { key = it; error = null },
                    label = { Text(stringResource(R.string.otp_secret_key)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("totp" to R.string.otp_kind_time, "hotp" to R.string.otp_kind_counter, Otp.STEAM to R.string.otp_kind_steam)
                        .forEach { (id, label) ->
                            FilterChip(
                                selected = kind == id,
                                onClick = { kind = id },
                                label = { Text(stringResource(label), fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = GhostColors.GreenDark,
                                    selectedLabelColor = GhostColors.Green,
                                ),
                            )
                        }
                }
                preview?.let { Text(stringResource(R.string.otp_preview, it), color = GhostColors.Muted, fontSize = 13.sp) }
                error?.let { Text(it, color = GhostColors.Danger, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    onAdd(build())
                } catch (e: OtpException) {
                    error = e.message
                }
            }) { Text(stringResource(R.string.otp_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ReviewDialog(found: List<OtpAccount>, onDismiss: () -> Unit, onSave: (List<OtpAccount>) -> Unit) {
    val checked = remember(found) { mutableStateListOf(*found.map { true }.toTypedArray()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.otp_review_title, found.size)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                found.forEachIndexed { i, account ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { checked[i] = !checked[i] }.padding(vertical = 6.dp),
                    ) {
                        Icon(
                            if (checked[i]) GhostIcons.Check else GhostIcons.Close,
                            null,
                            tint = if (checked[i]) GhostColors.Green else GhostColors.Meta,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(account.title, color = GhostColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {
            val count = checked.count { it }
            TextButton(enabled = count > 0, onClick = { onSave(found.filterIndexed { i, _ -> checked[i] }) }) {
                Text(stringResource(R.string.otp_add_count, count))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PasswordDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit,
    onSubmit: (String, (String) -> Unit) -> Unit,
) {
    var value by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(body, color = GhostColors.Muted, fontSize = 13.sp)
                OutlinedTextField(
                    value, { value = it; error = null },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.testTag("otp_password"),
                )
                error?.let { Text(it, color = GhostColors.Danger, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(value) { error = it } }) { Text(stringResource(R.string.otp_continue)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ConfirmPasswordDialog(lockManager: LockManager, onDismiss: () -> Unit, onConfirmed: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    PasswordDialog(
        title = stringResource(R.string.otp_confirm_title),
        body = stringResource(R.string.otp_confirm_body),
        onDismiss = onDismiss,
    ) { password, setError ->
        scope.launch {
            if (lockManager.confirmPassword(password)) {
                onConfirmed()
            } else {
                val left = lockManager.confirmTriesLeft
                if (left == 0) onDismiss() else setError(context.getString(R.string.otp_wrong_password_tries, left))
            }
        }
    }
}

@Composable
private fun TransferCodeDialog(onDismiss: () -> Unit, onSubmit: (String, (String) -> Unit) -> Unit) {
    PasswordDialog(
        title = stringResource(R.string.otp_transfer_code_title),
        body = stringResource(R.string.otp_transfer_code_body),
        onDismiss = onDismiss,
        onSubmit = onSubmit,
    )
}

@Composable
private fun NewPasswordDialog(onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val short = stringResource(R.string.otp_export_password_short, OtpExport.MIN_PASSWORD)
    val mismatch = stringResource(R.string.otp_export_password_mismatch)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.otp_export)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.otp_export_body), color = GhostColors.Muted, fontSize = 13.sp)
                OutlinedTextField(
                    first, { first = it; error = null },
                    label = { Text(stringResource(R.string.otp_file_password)) },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                OutlinedTextField(
                    second, { second = it; error = null },
                    label = { Text(stringResource(R.string.otp_file_password_again)) },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                error?.let { Text(it, color = GhostColors.Danger, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    first.length < OtpExport.MIN_PASSWORD -> error = short
                    first != second -> error = mismatch
                    else -> onSubmit(first)
                }
            }) { Text(stringResource(R.string.otp_choose_file)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun RenameDialog(account: OtpAccount, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var issuer by remember { mutableStateOf(account.issuer) }
    var name by remember { mutableStateOf(account.account) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.otp_rename)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(issuer, { issuer = it }, label = { Text(stringResource(R.string.otp_issuer)) }, singleLine = true)
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.otp_account)) }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(enabled = issuer.isNotBlank() || name.isNotBlank(), onClick = { onSave(issuer, name) }) {
                Text(stringResource(R.string.otp_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun CoverageDialog(coverage: OtpCoverage.Coverage, onDismiss: () -> Unit, onHide: (List<String>) -> Unit) {
    val protected = coverage.sites.count { it.otp.isNotEmpty() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.otp_coverage)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.otp_coverage_summary, protected, coverage.missing2fa.size, coverage.missingBackupCodes.size),
                    color = GhostColors.Text,
                    fontSize = 13.sp,
                )
                Text(stringResource(R.string.otp_coverage_no_2fa), color = GhostColors.Warning, fontWeight = FontWeight.SemiBold)
                if (coverage.missing2fa.isEmpty()) Text("✓", color = GhostColors.GreenSoft)
                coverage.missing2fa.forEach { site ->
                    CoverageRow(site.name) { onHide(listOf(site.key)) }
                }
                Text(stringResource(R.string.otp_coverage_no_codes), color = GhostColors.Warning, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.otp_coverage_codes_hint), color = GhostColors.Muted, fontSize = 12.sp)
                if (coverage.missingBackupCodes.isEmpty()) Text("✓", color = GhostColors.GreenSoft)
                coverage.missingBackupCodes.forEach { site ->
                    CoverageRow(site.name) { onHide(listOf(site.key)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.otp_close)) } },
    )
}

@Composable
private fun CoverageRow(name: String, onHide: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(name, color = GhostColors.Text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = onHide) { Text(stringResource(R.string.otp_hide), fontSize = 12.sp) }
    }
}

/** Shows [texts] as QR codes; more than one advance automatically, for scanning in a row. */
@Composable
private fun QrDialog(title: String, texts: List<String>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = { QrPager(texts) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.otp_close)) } },
    )
}

@Composable
private fun QrPager(texts: List<String>, modifier: Modifier = Modifier) {
    var index by remember(texts) { mutableIntStateOf(0) }
    if (texts.size > 1) {
        LaunchedEffect(texts) {
            while (true) {
                delay(1600)
                index = (index + 1) % texts.size
            }
        }
    }
    val bitmap = remember(texts, index) { qrBitmap(texts[index]) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(12.dp),
        ) {
            Image(bitmap, null, filterQuality = FilterQuality.None, modifier = Modifier.fillMaxSize())
        }
        if (texts.size > 1) {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.otp_part_of, index + 1, texts.size), color = GhostColors.Muted, fontSize = 13.sp)
        }
    }
}

internal fun qrBitmap(text: String, size: Int = 720): ImageBitmap {
    val matrix = QRCodeWriter().encode(
        text, BarcodeFormat.QR_CODE, size, size,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 1),
    )
    val pixels = IntArray(matrix.width * matrix.height) { i ->
        if (matrix.get(i % matrix.width, i / matrix.width)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Phone → computer: the transfer code first, then the QR codes. */
@Composable
internal fun SendToComputerScreen(repository: VaultRepository, onClose: () -> Unit) {
    val records by repository.records.collectAsState()
    val outgoing = remember {
        val items = records.filter { it.category == Otp.VAULT_CATEGORY }
            .map { VaultBackupItem(it.title, it.category, it.secret, emptyList(), it.expiresAt) }
        runCatching { QrBridge.buildTransfer(items, "android", System.currentTimeMillis() / 1000) }.getOrNull()
    }
    var showCodes by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BackBar(stringResource(R.string.otp_send_to_computer), onClose)
        if (outgoing == null) {
            Text(stringResource(R.string.otp_nothing_to_send), color = GhostColors.Muted)
            return@Column
        }
        if (!showCodes) {
            Text(stringResource(R.string.otp_send_step1), color = GhostColors.Muted, textAlign = TextAlign.Center)
            Text(
                QrBridge.formatCode(outgoing.code),
                fontFamily = FontFamily.Monospace,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                color = GhostColors.Green,
                modifier = Modifier.testTag("otp_transfer_code"),
            )
            Text(stringResource(R.string.otp_send_step1_hint), color = GhostColors.Meta, fontSize = 12.sp, textAlign = TextAlign.Center)
            GhostButton(onClick = { showCodes = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.otp_show_codes, outgoing.parts.size))
            }
        } else {
            Text(stringResource(R.string.otp_send_step2, outgoing.count), color = GhostColors.Muted, textAlign = TextAlign.Center)
            QrPager(outgoing.parts, modifier = Modifier.fillMaxWidth())
        }
    }
}

/**
 * Reads up to [limit] bytes. InputStream.readNBytes does the same but only exists from
 * Android 13, and on older phones calling it fails.
 */
private fun java.io.InputStream.readAtMost(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (output.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - output.size()))
        if (read < 0) break
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}
