package dev.dotsuite.ghostboard

import android.app.PendingIntent
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import dev.dotsuite.ghostboard.core.data.CaptureCenter
import dev.dotsuite.ghostboard.core.data.CaptureResult
import dev.dotsuite.ghostboard.core.data.GhostHost
import dev.dotsuite.ghostboard.core.data.LockState
import dev.dotsuite.ghostboard.core.ui.GhostTheme
import dev.dotsuite.ghostboard.feature.lock.BiometricAuthenticator
import kotlinx.coroutines.launch

private const val OWN_CLIP_LABEL = "DotGhostBoard"
private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
private const val ACTION_CAPTURE_CLIPBOARD = "dev.dotsuite.ghostboard.action.CAPTURE_CLIPBOARD"

/** Android only lets an app read the clipboard while it has window focus. */
internal fun Context.readClipboardInto(host: GhostHost) {
    if (!host.settings.captureEnabled) return
    val clip = getSystemService(ClipboardManager::class.java).primaryClip ?: return
    if (clip.description.label == OWN_CLIP_LABEL) return
    val text = clip.getItemAt(0)?.text?.toString() ?: return
    val sensitive = clip.description.extras?.getBoolean(EXTRA_IS_SENSITIVE, false) == true
    host.capture.clipSeen(text, sensitive, getString(R.string.source_clipboard))
}

/** Asks about a waiting secret. Nothing is stored unless the user taps Save. */
@Composable
internal fun SaveOfferDialog(capture: CaptureCenter, onFinished: () -> Unit = {}) {
    val offer by capture.offer.collectAsState()
    val current = offer ?: return
    AlertDialog(
        onDismissRequest = {
            capture.decline()
            onFinished()
        },
        title = { Text(stringResource(R.string.offer_title)) },
        text = { Text(stringResource(R.string.offer_body, current.title)) },
        confirmButton = {
            TextButton(
                onClick = {
                    capture.accept()
                    onFinished()
                },
                modifier = Modifier.testTag("offer_save"),
            ) {
                Text(stringResource(R.string.offer_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    capture.decline()
                    onFinished()
                },
                modifier = Modifier.testTag("offer_decline"),
            ) {
                Text(stringResource(R.string.offer_decline))
            }
        },
    )
}

/**
 * The ways to capture without the keyboard: text shared from another app, and the Quick
 * Settings tile. It has no screen of its own unless it needs to ask about a secret.
 */
class CaptureActivity : FragmentActivity() {
    private val host: GhostApplication get() = application as GhostApplication
    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            GhostTheme {
                SaveOfferDialog(host.capture, onFinished = ::finish)
            }
        }
        if (intent.action == Intent.ACTION_SEND) {
            handled = true
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (text == null) finish() else capture(text, sensitive = false)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The tile can only read the clipboard once this window has focus.
        if (hasFocus && !handled && intent.action == ACTION_CAPTURE_CLIPBOARD) {
            handled = true
            val clip = getSystemService(ClipboardManager::class.java).primaryClip
            val text = clip?.getItemAt(0)?.text?.toString()
            if (text == null || clip.description.label == OWN_CLIP_LABEL) {
                finish()
            } else {
                capture(text, clip.description.extras?.getBoolean(EXTRA_IS_SENSITIVE, false) == true)
            }
        }
    }

    private fun capture(text: String, sensitive: Boolean) {
        host.capture.clipSeen(text, sensitive, getString(R.string.source_shared), isNewCopy = true) { result ->
            if (isDestroyed || isFinishing || result == CaptureResult.OFFERED) return@clipSeen
            when (result) {
                CaptureResult.SAVED -> Toast.makeText(this, R.string.captured, Toast.LENGTH_SHORT).show()
                CaptureResult.SKIPPED -> Toast.makeText(this, R.string.capture_skipped, Toast.LENGTH_SHORT).show()
                else -> Unit
            }
            finish()
        }
    }
}

/** Quick Settings tile that saves what's on the clipboard. */
class CaptureTileService : TileService() {
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, CaptureActivity::class.java)
            .setAction(ACTION_CAPTURE_CLIPBOARD)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }
}

/** Opens a session for the keyboard with a biometric prompt, without leaving the current app. */
class KeyboardUnlockActivity : FragmentActivity() {
    private val host: GhostApplication get() = application as GhostApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val lockManager = host.lockManager
        val authenticator = BiometricAuthenticator(this)
        val cipher = if (lockManager.biometricUnlockAvailable() && authenticator.isAvailable()) {
            lockManager.biometricUnlockCipher()
        } else {
            null
        }
        if (cipher == null) return openApp()
        lifecycleScope.launch {
            val authorized = authenticator.authenticate(
                cipher,
                getString(R.string.keyboard_unlock_title),
                getString(R.string.keyboard_unlock_password),
            )
            when {
                authorized != null && lockManager.completeBiometricUnlock(authorized) -> {
                    host.keepUnlockedFor(KEYBOARD_SESSION_MS)
                    // A kit still waiting for confirmation is handled in the full app.
                    if (lockManager.state.value == LockState.UNLOCKED) finish() else openApp()
                }
                else -> openApp()
            }
        }
    }

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private companion object {
        const val KEYBOARD_SESSION_MS = 60_000L
    }
}
