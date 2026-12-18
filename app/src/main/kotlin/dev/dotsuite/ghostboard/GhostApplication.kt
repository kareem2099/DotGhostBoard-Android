package dev.dotsuite.ghostboard

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import dev.dotsuite.ghostboard.core.data.CaptureCenter
import dev.dotsuite.ghostboard.core.data.GhostHost
import dev.dotsuite.ghostboard.core.data.GhostSettings
import dev.dotsuite.ghostboard.core.data.LockManager
import kotlinx.coroutines.MainScope

class GhostApplication : Application(), GhostHost {
    override lateinit var settings: GhostSettings
        private set
    override lateinit var lockManager: LockManager
        private set
    override lateinit var capture: CaptureCenter
        private set

    /** Tests turn this off, so they never read what's on the phone's real clipboard. */
    var readClipboardOnFocus = true
        @VisibleForTesting set

    private val handler = Handler(Looper.getMainLooper())
    private val lockNow = Runnable { lockManager.lock() }

    override fun onCreate() {
        super.onCreate()
        settings = GhostSettings(this)
        TokenReminders.check(this)
        lockManager = LockManager(this, onExpiry = { dates, replace ->
            TokenReminders.updateLocal(this, dates, replace)
        }, retention = { settings.retentionCount })
        capture = CaptureCenter(lockManager, settings) {
            Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_LONG).show()
        }
        OfferNotifier(this, capture).start(MainScope())
        ContextCompat.registerReceiver(
            this,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    handler.removeCallbacks(lockNow)
                    lockManager.lock()
                    capture.forgetOffer()
                }
            },
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    /** Lives here because the keyboard can keep a session open with no activity on screen. */
    override fun keepUnlockedFor(millis: Long) {
        handler.removeCallbacks(lockNow)
        handler.postDelayed(lockNow, millis)
    }
}
