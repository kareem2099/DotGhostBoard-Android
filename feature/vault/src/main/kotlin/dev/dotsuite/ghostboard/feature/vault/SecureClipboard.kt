package dev.dotsuite.ghostboard.feature.vault

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.UUID
import android.os.PersistableBundle

/**
 * Copies secrets marked as sensitive and clears them after a short time.
 *
 * Only clear our tagged copy when Android grants clipboard access at expiry.
 */
class SecureClipboard(context: Context) {
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var pendingClear: Runnable? = null

    /** For ordinary history text, which stays on the clipboard like any other copy. */
    fun copyPlain(value: String) {
        clipboard.setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, value))
        cancelClear()
    }

    fun copy(value: String) {
        val copyId = UUID.randomUUID().toString()
        val clip = ClipData.newPlainText(CLIP_LABEL, value)
        clip.description.extras = PersistableBundle().apply {
            // Literal, because the ClipDescription constant only exists from Android 13.
            putBoolean(EXTRA_IS_SENSITIVE, true)
            putString(EXTRA_COPY_ID, copyId)
        }
        clipboard.setPrimaryClip(clip)
        cancelClear()
        val clear = Runnable {
            clearIfCurrentCopy(copyId, { clipboard.primaryClipDescription?.extras?.getString(EXTRA_COPY_ID) }) {
                clipboard.clearPrimaryClip()
            }
        }
        pendingClear = clear
        handler.postDelayed(clear, CLEAR_AFTER_MS)
    }

    private fun cancelClear() {
        pendingClear?.let(handler::removeCallbacks)
        pendingClear = null
    }

    private companion object {
        const val EXTRA_COPY_ID = "dev.dotsuite.ghostboard.COPY_ID"
        const val CLIP_LABEL = "DotGhostBoard"
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
        const val CLEAR_AFTER_MS = 30_000L
    }
}

internal fun clearIfCurrentCopy(copyId: String, currentCopyId: () -> String?, clear: () -> Unit) {
    try {
        if (currentCopyId() == copyId) clear()
    } catch (_: SecurityException) {
        // Android can revoke clipboard access when focus moves away.
    }
}
