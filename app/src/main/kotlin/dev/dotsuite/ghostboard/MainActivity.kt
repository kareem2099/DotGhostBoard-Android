package dev.dotsuite.ghostboard

import android.Manifest
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import dev.dotsuite.ghostboard.core.data.LockState
import dev.dotsuite.ghostboard.core.ui.GhostTheme
import dev.dotsuite.ghostboard.feature.lock.BiometricAuthenticator
import dev.dotsuite.ghostboard.feature.lock.CorruptedScreen
import dev.dotsuite.ghostboard.feature.lock.PasswordResetScreen
import dev.dotsuite.ghostboard.feature.lock.RecoveryEntryScreen
import dev.dotsuite.ghostboard.feature.lock.RecoveryKitScreen
import dev.dotsuite.ghostboard.feature.lock.SetupScreen
import dev.dotsuite.ghostboard.feature.lock.UnlockScreen
import dev.dotsuite.ghostboard.feature.vault.VaultApp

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
    val lockManager = host.lockManager
    val state by lockManager.state.collectAsState()
    val repository by lockManager.repository.collectAsState()
    val history by lockManager.history.collectAsState()
    var recovering by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (state != LockState.LOCKED) recovering = false
    }

    when (state) {
        LockState.NOT_SET_UP -> SetupScreen(lockManager)
        LockState.CORRUPTED -> CorruptedScreen()
        LockState.LOCKED ->
            if (recovering) {
                RecoveryEntryScreen(lockManager, onCancel = { recovering = false })
            } else {
                UnlockScreen(lockManager, authenticator, onForgotPassword = { recovering = true })
            }
        LockState.PASSWORD_RESET_REQUIRED -> PasswordResetScreen(lockManager)
        LockState.RECOVERY_KIT_REQUIRED -> RecoveryKitScreen(lockManager)
        LockState.UNLOCKED -> {
            RequestOfferNotifications(host)
            val vault = repository
            val clips = history
            if (vault != null && clips != null) VaultApp(host, vault, clips, authenticator, BuildConfig.VERSION_NAME, reviewTokens) {
                host.startActivity(android.content.Intent(host, ReminderActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
    SaveOfferDialog(host.capture)
}
