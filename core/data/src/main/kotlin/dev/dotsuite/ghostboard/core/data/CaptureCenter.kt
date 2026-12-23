package dev.dotsuite.ghostboard.core.data

import android.content.Context
import dev.dotsuite.ghostboard.core.clipboard.CaptureDecision
import dev.dotsuite.ghostboard.core.clipboard.CapturePolicy
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** App settings. None of these values are secret. */
class GhostSettings(context: Context) {
    private val preferences = context.getSharedPreferences("ghost_settings", Context.MODE_PRIVATE)

    var captureEnabled: Boolean
        get() = preferences.getBoolean("capture_enabled", true)
        set(value) = preferences.edit().putBoolean("capture_enabled", value).apply()

    var offerPasswords: Boolean
        get() = preferences.getBoolean("offer_passwords", false)
        set(value) = preferences.edit().putBoolean("offer_passwords", value).apply()

    fun mayOfferPassword(packageName: String?) =
        offerPasswords && packageName !in neverOfferPackages

    /**
     * Codes of the languages the keyboard's language key cycles through, in the order of
     * [KEYBOARD_LANGUAGES]. Never empty: an empty choice falls back to [DEFAULT_KEYBOARD_LANGUAGES].
     */
    var keyboardLanguages: List<String>
        get() = ordered(preferences.getString("keyboard_languages", null)?.split(',').orEmpty())
        set(value) = preferences.edit().putString("keyboard_languages", ordered(value).joinToString(",")).apply()

    private fun ordered(codes: Collection<String>) =
        KEYBOARD_LANGUAGES.filter { it in codes }.ifEmpty { DEFAULT_KEYBOARD_LANGUAGES }

    /** Whether the keyboard keeps images you copy. Off until you turn it on. */
    var saveImages: Boolean
        get() = preferences.getBoolean("save_images", false)
        set(value) = preferences.edit().putBoolean("save_images", value).apply()

    var retentionCount: Int
        get() = preferences.getInt("retention_count", DEFAULT_RETENTION)
        set(value) = preferences.edit().putInt("retention_count", value).apply()

    /** Whether Android's notification permission has been requested already. */
    var notificationAsked: Boolean
        get() = preferences.getBoolean("notification_asked", false)
        set(value) = preferences.edit().putBoolean("notification_asked", value).apply()

    var neverOfferPackages: Set<String>
        get() = preferences.getStringSet("never_offer_packages", emptySet()).orEmpty()
        set(value) = preferences.edit().putStringSet("never_offer_packages", value).apply()

    var autoBackupTreeUri: String?
        get() = preferences.getString("auto_backup_tree_uri", null)
        set(value) = preferences.edit().putString("auto_backup_tree_uri", value).apply()

    var autoBackupFolderLabel: String?
        get() = preferences.getString("auto_backup_folder_label", null)
        set(value) = preferences.edit().putString("auto_backup_folder_label", value).apply()

    var autoBackupIncludePinned: Boolean
        get() = preferences.getBoolean("auto_backup_include_pinned", true)
        set(value) = preferences.edit().putBoolean("auto_backup_include_pinned", value).apply()

    var lastBackupAtMs: Long
        get() = preferences.getLong("last_backup_at_ms", 0L)
        set(value) = preferences.edit().putLong("last_backup_at_ms", value).apply()

    var lastDataChangeAtMs: Long
        get() = preferences.getLong("last_data_change_at_ms", 0L)
        set(value) = preferences.edit().putLong("last_data_change_at_ms", value).apply()

    var lastBackupFingerprint: String?
        get() = preferences.getString("last_backup_fingerprint", null)
        set(value) = preferences.edit().putString("last_backup_fingerprint", value).apply()

    /** Opt-in anti-theft protection: erases local Vault after 10 consecutive wrong passwords. */
    var autoWipeEnabled: Boolean
        get() = preferences.getBoolean("auto_wipe_enabled", false)
        set(value) = preferences.edit().putBoolean("auto_wipe_enabled", value).apply()

    companion object {
        const val DEFAULT_RETENTION = 200

        /** Every language the keyboard has a layout for, in the order it switches between them. */
        val KEYBOARD_LANGUAGES = listOf("en", "ar", "ru", "fr", "de")
        val DEFAULT_KEYBOARD_LANGUAGES = listOf("en", "ar")
    }
}

/** A secret waiting for the user's answer. It exists only in memory. */
data class PendingOffer(
    val secret: String,
    val title: String,
    val packageName: String?,
    /** True if declining means this is ordinary text that may go to history. */
    val keepInHistoryIfDeclined: Boolean,
)

enum class CaptureResult { SAVED, OFFERED, SKIPPED, FAILED }

/** Implemented by the Application, so the keyboard and screens share one instance of each. */
interface GhostHost {
    val lockManager: LockManager
    val capture: CaptureCenter
    val settings: GhostSettings
    val autoBackup: AutoBackupManager
    val auditLog: SecurityAuditLog

    /** Keeps the session open for this long unless something else locks it first. */
    fun keepUnlockedFor(millis: Long)
}

/**
 * The single place where captured text is judged. Ordinary text is stored. Anything that may
 * be a password becomes an offer, and nothing is stored unless the user accepts it.
 */
class CaptureCenter(
    private val lockManager: LockManager,
    private val settings: GhostSettings,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val onStorageFailure: () -> Unit = {},
) {
    private val _offer = MutableStateFlow<PendingOffer?>(null)
    val offer: StateFlow<PendingOffer?> = _offer.asStateFlow()

    private val _keyboardVisible = MutableStateFlow(false)

    /** While true, the keyboard shows any offer itself. Otherwise a notification has to. */
    val keyboardVisible: StateFlow<Boolean> = _keyboardVisible.asStateFlow()

    private var expiry: Job? = null
    private val lastClipDigest = AtomicReference<ByteArray?>()

    fun setKeyboardVisible(visible: Boolean) {
        _keyboardVisible.value = visible
    }

    /**
     * Reports text on the clipboard. With [isNewCopy] false, the app is only checking what's
     * there, so text already judged is skipped rather than asked about on every check.
     */
    fun clipSeen(
        text: String,
        markedSensitive: Boolean,
        sourceTitle: String,
        isNewCopy: Boolean = false,
        onResult: (CaptureResult) -> Unit = {},
    ) {
        if (!settings.captureEnabled) return onResult(CaptureResult.SKIPPED)
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        if (!isNewCopy && lastClipDigest.get()?.contentEquals(digest) == true) return onResult(CaptureResult.SKIPPED)
        lastClipDigest.set(digest)

        when (val decision = CapturePolicy.classifyClip(text, markedSensitive)) {
            CaptureDecision.IGNORE -> onResult(CaptureResult.SKIPPED)
            CaptureDecision.HISTORY -> store(CapturedItem.Clip(text)) { saved ->
                if (!saved) lastClipDigest.compareAndSet(digest, null)
                onResult(if (saved) CaptureResult.SAVED else CaptureResult.FAILED)
            }
            CaptureDecision.ASK_THEN_HISTORY, CaptureDecision.ASK_THEN_DISCARD -> {
                offer(PendingOffer(text, sourceTitle, null, keepInHistoryIfDeclined = decision == CaptureDecision.ASK_THEN_HISTORY))
                onResult(CaptureResult.OFFERED)
            }
        }
    }

    /** Offers a password typed into a password field, unless the user turned that off. */
    fun passwordTyped(value: String, appTitle: String, packageName: String?) {
        if (!settings.mayOfferPassword(packageName)) return
        offer(PendingOffer(value, appTitle, packageName, keepInHistoryIfDeclined = false))
    }

    fun accept() {
        val current = take() ?: return
        store(CapturedItem.VaultSecret(current.title, current.secret))
    }

    fun decline() {
        val current = take() ?: return
        if (current.keepInHistoryIfDeclined) store(CapturedItem.Clip(current.secret))
    }

    fun neverForThisApp() {
        val current = take() ?: return
        current.packageName?.let { settings.neverOfferPackages = settings.neverOfferPackages + it }
    }

    /** Forgets any waiting secret, for example when the screen turns off. */
    fun forgetOffer() {
        take()
    }

    private fun offer(offer: PendingOffer) {
        expiry?.cancel()
        _offer.value = offer
        expiry = scope.launch {
            delay(OFFER_LIFETIME_MS)
            _offer.value = null
        }
    }

    private fun take(): PendingOffer? {
        expiry?.cancel()
        val current = _offer.value
        _offer.value = null
        return current
    }

    private fun store(item: CapturedItem, onResult: (Boolean) -> Unit = {}) {
        scope.launch {
            val saved = try {
                lockManager.store(item)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            withContext(Dispatchers.Main.immediate) {
                if (!saved) onStorageFailure()
                onResult(saved)
            }
        }
    }

    private companion object {
        const val OFFER_LIFETIME_MS = 5 * 60_000L
    }
}
