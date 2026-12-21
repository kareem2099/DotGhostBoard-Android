package dev.dotsuite.ghostboard

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import dev.dotsuite.ghostboard.core.crypto.GuardianShard
import dev.dotsuite.ghostboard.core.data.LockState
import dev.dotsuite.ghostboard.core.ui.GhostTheme
import dev.dotsuite.ghostboard.feature.lock.BiometricAuthenticator
import dev.dotsuite.ghostboard.feature.lock.CorruptedScreen
import dev.dotsuite.ghostboard.feature.lock.PasswordResetScreen
import dev.dotsuite.ghostboard.feature.lock.RecoveryEntryScreen
import dev.dotsuite.ghostboard.feature.lock.RecoveryKitScreen
import dev.dotsuite.ghostboard.feature.lock.RestoreBackupScreen
import dev.dotsuite.ghostboard.feature.lock.SetupScreen
import dev.dotsuite.ghostboard.feature.lock.UnlockScreen
import dev.dotsuite.ghostboard.feature.vault.VaultApp
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {
    private val host: GhostApplication get() = application as GhostApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keeps secrets out of screenshots, screen recording, and the recents preview.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        val authenticator = BiometricAuthenticator(this)
        setContent {
            GhostTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    GhostRoot(host, authenticator, intent.action == "dev.dotsuite.ghostboard.REVIEW_TOKENS")
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        TokenReminders.check(this)
        host.keepUnlockedFor(IDLE_LOCK_MS)
    }

    override fun onStop() {
        super.onStop()
        // A short delay, so opening a file picker for a backup doesn't lock the Vault.
        host.keepUnlockedFor(BACKGROUND_LOCK_MS)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && host.readClipboardOnFocus) readClipboardInto(host)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        host.keepUnlockedFor(IDLE_LOCK_MS)
        return super.dispatchTouchEvent(event)
    }

    private companion object {
        const val BACKGROUND_LOCK_MS = 60_000L
        const val IDLE_LOCK_MS = 5 * 60_000L
    }
}

/** Asks once, after setup. Without this permission, offers only appear in the keyboard. */
@Composable
private fun RequestOfferNotifications(host: GhostApplication) {
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) TokenReminders.check(host)
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !host.settings.notificationAsked) {
            host.settings.notificationAsked = true
            request.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
private fun GhostRoot(host: GhostApplication, authenticator: BiometricAuthenticator, reviewTokens: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lockManager = host.lockManager
    val state by lockManager.state.collectAsState()
    val repository by lockManager.repository.collectAsState()
    val history by lockManager.history.collectAsState()
    var recovering by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(false) }
    var pendingQrCallback by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var pendingPdfData by remember { mutableStateOf<Pair<List<String>, String>?>(null) }
    var pendingShardsPdf by remember { mutableStateOf<List<GuardianShard>?>(null) }

    val qrScanner = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = pendingQrCallback
        pendingQrCallback = null
        if (result.resultCode == Activity.RESULT_OK) {
            val scanned = result.data?.getStringExtra(RecoveryScannerActivity.EXTRA_RECOVERY_KEY)
            if (scanned != null && callback != null) callback(scanned)
        } else if (result.resultCode == RecoveryScannerActivity.RESULT_CAMERA_UNAVAILABLE) {
            Toast.makeText(context, R.string.camera_unavailable, Toast.LENGTH_LONG).show()
        }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            qrScanner.launch(Intent(context, RecoveryScannerActivity::class.java))
        } else {
            pendingQrCallback = null
            Toast.makeText(context, R.string.camera_denied, Toast.LENGTH_LONG).show()
        }
    }
    val onScanRecoveryQr: ((String) -> Unit) -> Unit = { callback ->
        pendingQrCallback = callback
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            qrScanner.launch(Intent(context, RecoveryScannerActivity::class.java))
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    var pendingOtpCallback by remember { mutableStateOf<((List<String>) -> Unit)?>(null) }
    val otpScanner = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = pendingOtpCallback
        pendingOtpCallback = null
        if (result.resultCode == Activity.RESULT_OK) {
            val texts = result.data?.getStringArrayListExtra(OtpScannerActivity.EXTRA_TEXTS)
            if (!texts.isNullOrEmpty() && callback != null) callback(texts)
        } else if (result.resultCode == OtpScannerActivity.RESULT_CAMERA_UNAVAILABLE) {
            Toast.makeText(context, R.string.camera_unavailable_otp, Toast.LENGTH_LONG).show()
        }
    }
    val otpCameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            otpScanner.launch(Intent(context, OtpScannerActivity::class.java))
        } else {
            pendingOtpCallback = null
            Toast.makeText(context, R.string.camera_denied, Toast.LENGTH_LONG).show()
        }
    }
    val onScanOtp: ((List<String>) -> Unit) -> Unit = { callback ->
        pendingOtpCallback = callback
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            otpScanner.launch(Intent(context, OtpScannerActivity::class.java))
        } else {
            otpCameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val data = pendingPdfData
        pendingPdfData = null
        if (uri == null || data == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                EmergencyKitPdf.writeToUri(context, uri, data.first, data.second)
            }
            Toast.makeText(
                context,
                if (ok) R.string.emergency_pdf_saved else R.string.emergency_pdf_failed,
                Toast.LENGTH_LONG,
            ).show()
        }
    }
    val onSaveEmergencyPdf: (List<String>, String) -> Unit = { groups, qrPayload ->
        pendingPdfData = groups to qrPayload
        savePdf.launch("dotghostboard-emergency-kit-${LocalDate.now()}.pdf")
    }
    val saveShardsPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val shards = pendingShardsPdf
        pendingShardsPdf = null
        if (uri == null || shards == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                EmergencyKitPdf.writeGuardianShardsPdf(context, uri, shards)
            }
            Toast.makeText(
                context,
                if (ok) R.string.shards_pdf_saved else R.string.emergency_pdf_failed,
                Toast.LENGTH_LONG,
            ).show()
        }
    }
    val onSaveGuardianShardsPdf: (List<GuardianShard>) -> Unit = { shards ->
        pendingShardsPdf = shards
        saveShardsPdf.launch("dotghostboard-guardian-shards-${LocalDate.now()}.pdf")
    }

    LaunchedEffect(state) {
        if (state != LockState.LOCKED) recovering = false
        if (state != LockState.NOT_SET_UP) restoring = false
    }

    when (state) {
        LockState.NOT_SET_UP ->
            if (restoring) {
                RestoreBackupScreen(
                    lockManager = lockManager,
                    onCancel = { restoring = false },
                    onRestored = { host.autoBackup.markManualBackupDone() },
                    onScanRecoveryQr = onScanRecoveryQr,
                )
            } else {
                SetupScreen(lockManager, onRestoreBackup = { restoring = true })
            }
        LockState.CORRUPTED -> CorruptedScreen()
        LockState.LOCKED ->
            if (recovering) {
                RecoveryEntryScreen(
                    lockManager = lockManager,
                    onCancel = { recovering = false },
                    onScanRecoveryQr = onScanRecoveryQr,
                )
            } else {
                UnlockScreen(lockManager, authenticator, onForgotPassword = { recovering = true })
            }
        LockState.PASSWORD_RESET_REQUIRED -> PasswordResetScreen(lockManager)
        LockState.RECOVERY_KIT_REQUIRED -> RecoveryKitScreen(
            lockManager = lockManager,
            onSaveEmergencyPdf = onSaveEmergencyPdf,
            onSaveGuardianShardsPdf = onSaveGuardianShardsPdf,
        )
        LockState.UNLOCKED -> {
            RequestOfferNotifications(host)
            val vault = repository
            val clips = history
            if (vault != null && clips != null) VaultApp(
                host = host,
                repository = vault,
                history = clips,
                authenticator = authenticator,
                versionName = BuildConfig.VERSION_NAME,
                reviewTokens = reviewTokens,
                onReminders = {
                    host.startActivity(
                        Intent(host, ReminderActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
                onScanRecoveryQr = onScanRecoveryQr,
                onSaveEmergencyPdf = onSaveEmergencyPdf,
                onSaveGuardianShardsPdf = onSaveGuardianShardsPdf,
                onScanOtp = onScanOtp,
            )
        }
    }
    SaveOfferDialog(host.capture)
}
