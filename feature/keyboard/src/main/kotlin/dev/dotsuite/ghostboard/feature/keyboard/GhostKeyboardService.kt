package dev.dotsuite.ghostboard.feature.keyboard

import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.PersistableBundle
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import dev.dotsuite.ghostboard.core.clipboard.CapturePolicy
import dev.dotsuite.ghostboard.core.clipboard.FieldInfo
import dev.dotsuite.ghostboard.core.crypto.PasswordTools
import dev.dotsuite.ghostboard.core.crypto.VaultRecord
import dev.dotsuite.ghostboard.core.data.ClipItem
import dev.dotsuite.ghostboard.core.data.GhostHost
import dev.dotsuite.ghostboard.core.data.LockState
import dev.dotsuite.ghostboard.core.data.PendingOffer
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * The DotGhostBoard keyboard. It never logs keystrokes or learns words.
 *
 * It only reads a field's content in a password field, to offer saving the password. That
 * value stays in memory until the user answers, and only an accepted one is ever stored.
 */
class GhostKeyboardService : InputMethodService(), KeyboardActions {
    private val host get() = application as GhostHost
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var clipboard: ClipboardManager
    private var keyboardView: GhostKeyboardView? = null

    private var field = EMPTY_FIELD
    private var fieldPackage: String? = null
    private var codeField = false
    private var typedPassword: String? = null
    private var alreadySavedPassword: String? = null

    private var vaultOpen = false
    private var vaultQuery = ""
    private var pendingVaultConfirmId: String? = null
    private var savedNotice: Job? = null
    private var showingSaved = false

    private var clips: List<ClipItem> = emptyList()
    private var locked = true
    private var offer: PendingOffer? = null
    private var windowSecure: Boolean? = null

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { readClipboard(isNewCopy = true) }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onCreate() {
        super.onCreate()
        clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.addPrimaryClipChangedListener(clipListener)
        scope.launch {
            val lock = host.lockManager
            val items = lock.history.flatMapLatest { it?.items ?: flowOf(emptyList()) }
            combine(lock.state, items, host.capture.offer) { state, history, pending ->
                Triple(state != LockState.UNLOCKED, history, pending)
            }.collect { (isLocked, history, pending) ->
                locked = isLocked
                clips = history
                offer = pending
                if (isLocked) {
                    vaultOpen = false
                    vaultQuery = ""
                    pendingVaultConfirmId = null
                    typedPassword = null
                    alreadySavedPassword = null
                    keyboardView?.hidePopups()
                }
                refresh()
            }
        }
    }

    override fun onDestroy() {
        clipboard.removePrimaryClipChangedListener(clipListener)
        host.capture.setKeyboardVisible(false)
        clearTransientSecrets()
        clips = emptyList()
        keyboardView?.hidePopups()
        scope.cancel()
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val view = GhostKeyboardView(this, this)
        view.showPage(defaultPage())
        keyboardView = view
        return view
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        field = attribute.toFieldInfo()
        fieldPackage = attribute.packageName
        codeField = attribute.isCodeField()
        typedPassword = null
        alreadySavedPassword = null
        pendingVaultConfirmId = null
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        field = info.toFieldInfo()
        fieldPackage = info.packageName
        codeField = info.isCodeField()
        vaultOpen = false
        vaultQuery = ""
        pendingVaultConfirmId = null
        keyboardView?.setStealthMode(KeyboardSecurity.shouldSuppressKeyFeedback(field))
        keyboardView?.showPage(pageFor(info), shuffleNumbers = field.isNumericPassword)
        // Android may have changed the clipboard while the keyboard wasn't listening.
        readClipboard(isNewCopy = false)
        refresh()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        host.capture.setKeyboardVisible(true)
    }

    override fun onWindowHidden() {
        vaultOpen = false
        vaultQuery = ""
        pendingVaultConfirmId = null
        keyboardView?.hidePopups()
        host.capture.setKeyboardVisible(false)
        refresh()
        super.onWindowHidden()
    }

    override fun onFinishInput() {
        offerTypedPassword()
        clearTransientSecrets()
        field = EMPTY_FIELD
        fieldPackage = null
        codeField = false
        keyboardView?.hidePopups()
        super.onFinishInput()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onText(text: String) {
        if (vaultOpen) {
            vaultQuery += text
            pendingVaultConfirmId = null
            host.keepUnlockedFor(VAULT_IDLE_MS)
            refresh()
            return
        }
        currentInputConnection?.commitText(text, 1)
        readPasswordField()
    }

    override fun onDelete() {
        if (vaultOpen) {
            vaultQuery = vaultQuery.dropLast(1)
            pendingVaultConfirmId = null
            refresh()
            return
        }
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        readPasswordField()
    }

    override fun onDeleteWord() {
        if (vaultOpen) {
            val trimCount = KeyboardSecurity.wordDeleteLength(vaultQuery)
            if (trimCount > 0) {
                vaultQuery = vaultQuery.dropLast(trimCount)
                pendingVaultConfirmId = null
                refresh()
            }
            return
        }
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(MAX_WORD_DELETE_LOOKBACK, 0)
        val count = KeyboardSecurity.wordDeleteLength(before)
        if (count > 0) {
            ic.deleteSurroundingText(count, 0)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
        readPasswordField()
    }

    override fun onCursorMove(delta: Int) {
        if (vaultOpen || delta == 0) return
        val keyCode = if (delta > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        repeat(abs(delta).coerceAtMost(MAX_CURSOR_STEPS_PER_EVENT)) {
            sendDownUpKeyEvents(keyCode)
        }
    }

    override fun onSpecialKey(keyCode: Int) {
        if (vaultOpen) {
            if (keyCode == KeyEvent.KEYCODE_ESCAPE) onVaultClose()
            return
        }
        sendDownUpKeyEvents(keyCode)
    }

    override fun onEnter() {
        if (vaultOpen) {
            val matches = rankedVaultMatches()
            if (matches.size == 1) onVaultEntry(matches.first().first.id)
            return
        }
        val editor = currentInputEditorInfo
        val action = editor?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = editor?.imeOptions?.and(EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        readPasswordField()
        val handled = !noEnterAction && action != EditorInfo.IME_ACTION_NONE &&
            currentInputConnection?.performEditorAction(action) == true
        if (!handled) onText("\n")
        // Submitting usually means the password is final, and the screen may stay put.
        offerTypedPassword()
    }

    override fun onLanguage() {
        val view = keyboardView ?: return
        val next = if (view.page == KeyboardPage.ARABIC) KeyboardPage.ENGLISH else KeyboardPage.ARABIC
        view.showPage(next)
        // Keeps Android's input method menu in step with the key.
        val target = enabledLanguageSubtypes().firstOrNull { it.page() == next }
        val id = ownInputMethod()?.id
        if (target != null && id != null) {
            switchInputMethod(id, target)
        } else {
            getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit().putString(KEY_LANGUAGE, next.name).apply()
        }
    }

    /** Opens Android's menu, so choosing another keyboard is always deliberate. */
    override fun onChooseKeyboard() {
        keyboardView?.hidePopups()
        getSystemService(InputMethodManager::class.java).showInputMethodPicker()
    }

    /** Called when the user picks a language from Android's input method menu. */
    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        val view = keyboardView ?: return
        if (view.page == KeyboardPage.ENGLISH || view.page == KeyboardPage.ARABIC) {
            if (!field.isPassword) view.showPage(newSubtype.page())
        }
    }

    override fun onClip(id: String) {
        if (locked || CapturePolicy.isPrivateField(field) || field.isPassword) return
        val clip = clips.firstOrNull { it.id == id } ?: return
        currentInputConnection?.commitText(clip.text, 1)
        readPasswordField()
    }

    override fun onVault() {
        if (field.isOwnApp) return
        if (locked) return onUnlock()
        vaultOpen = true
        vaultQuery = ""
        pendingVaultConfirmId = null
        host.keepUnlockedFor(VAULT_IDLE_MS)
        refresh()
    }

    override fun onVaultEntry(id: String) {
        if (!KeyboardSecurity.canAccessVault(locked, field)) return
        val record = vaultRecords().firstOrNull { it.id == id } ?: return
        // For a 2FA account this is the current code, not the stored link.
        val secret = KeyboardSecurity.textToType(record, System.currentTimeMillis() / 1000.0) ?: return
        if (KeyboardSecurity.needsConfirmBeforeTyping(record, field) && pendingVaultConfirmId != id) {
            pendingVaultConfirmId = id
            host.keepUnlockedFor(VAULT_IDLE_MS)
            refresh()
            return
        }
        vaultOpen = false
        vaultQuery = ""
        pendingVaultConfirmId = null
        // Typed straight into the field, so the secret never touches the clipboard.
        currentInputConnection?.commitText(secret, 1)
        // A value from the Vault is already saved, so don't offer it back.
        readPasswordField()
        alreadySavedPassword = typedPassword?.takeIf { it == secret }
        refresh()
    }

    override fun onVaultClose() {
        vaultOpen = false
        vaultQuery = ""
        pendingVaultConfirmId = null
        refresh()
    }

    override fun onUnlock() {
        keyboardView?.hidePopups()
        val intent = Intent(ACTION_UNLOCK).setPackage(packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    override fun onGeneratePassword() {
        if (!KeyboardSecurity.canGeneratePassword(locked, field)) return
        val repo = host.lockManager.repository.value ?: return
        val generated = if (field.isNumericPassword) {
            PasswordTools.generate(
                length = GENERATED_PIN_LENGTH,
                upper = false,
                lower = false,
                digits = true,
                symbols = false,
            )
        } else {
            PasswordTools.generate(length = GENERATED_PASSWORD_LENGTH)
        }
        // Typed directly into the password field; never touches the system clipboard.
        currentInputConnection?.commitText(generated, 1)
        typedPassword = null
        alreadySavedPassword = generated
        host.keepUnlockedFor(VAULT_IDLE_MS)
        val title = appTitle()
        scope.launch {
            val saved = repo.save(repo.newRecord(title = title, category = "password", secret = generated, expiresAt = null))
            if (saved) showSavedNotice()
        }
    }

    override fun onSavePassword() {
        readPasswordField()
        val value = typedPassword ?: return
        typedPassword = null
        alreadySavedPassword = value
        host.capture.passwordTyped(value, appTitle(), fieldPackage)
        host.capture.accept()
        showSavedNotice()
    }

    override fun onOfferSave() {
        host.capture.accept()
        showSavedNotice()
    }

    override fun onOfferNotNow() = host.capture.decline()

    override fun onOfferNever() = host.capture.neverForThisApp()

    private fun showSavedNotice() {
        savedNotice?.cancel()
        showingSaved = true
        refresh()
        savedNotice = scope.launch {
            delay(SAVED_NOTICE_MS)
            showingSaved = false
            refresh()
        }
    }

    /** Remembers a password field's content in memory, for the offer that may follow. */
    private fun readPasswordField() {
        typedPassword = CapturePolicy.readPasswordForOffer(field, host.settings.mayOfferPassword(fieldPackage)) {
            currentInputConnection?.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString()
        }
        refresh()
    }

    private fun offerTypedPassword() {
        val value = typedPassword ?: return
        typedPassword = null
        if (!host.settings.mayOfferPassword(fieldPackage)) return
        if (value == alreadySavedPassword || vaultRecords().any { it.secret == value }) return
        host.capture.passwordTyped(value, appTitle(), fieldPackage)
    }

    private fun clearTransientSecrets() {
        vaultOpen = false
        vaultQuery = ""
        pendingVaultConfirmId = null
        typedPassword = null
        alreadySavedPassword = null
    }

    private fun readClipboard(isNewCopy: Boolean) {
        if (!host.settings.captureEnabled || CapturePolicy.isPrivateField(field)) return
        val clip = clipboard.primaryClip ?: return
        val description = clip.description
        if (description.label == OWN_CLIP_LABEL) return
        val text = clip.getItemAt(0)?.text?.toString() ?: return
        host.capture.clipSeen(text, description.extras.isSensitive(), appTitle(), isNewCopy)
    }

    private fun PersistableBundle?.isSensitive(): Boolean = this?.getBoolean(EXTRA_IS_SENSITIVE, false) == true

    private fun vaultRecords(): List<VaultRecord> = host.lockManager.repository.value?.records?.value.orEmpty()

    private fun rankedVaultMatches(): List<Pair<VaultRecord, Boolean>> = KeyboardSecurity.rankVaultRecords(
        records = vaultRecords(),
        query = vaultQuery,
        appTitle = fieldPackage?.let { appTitle() },
        packageName = fieldPackage,
        maxResults = MAX_VAULT_RESULTS,
        codeField = codeField,
    )

    private fun refresh() {
        val view = keyboardView ?: return
        val secure = KeyboardSecurity.shouldSecureWindow(
            locked = locked,
            field = field,
            vaultOpen = vaultOpen,
            hasOffer = offer != null,
            hasTypedPassword = typedPassword != null,
        )
        // Changing window flags relayouts the window, so only do it when the answer changes.
        val imeWindow = window?.window
        if (imeWindow != null && secure != windowSecure) {
            windowSecure = secure
            if (secure) {
                imeWindow.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                imeWindow.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }

        if (vaultOpen && KeyboardSecurity.canAccessVault(locked, field)) {
            val matches = rankedVaultMatches().map { (record, appMatch) ->
                VaultEntry(
                    id = record.id,
                    title = record.title,
                    isAppMatch = appMatch,
                    awaitingConfirm = pendingVaultConfirmId == record.id,
                )
            }
            view.showVault(vaultQuery, matches)
            return
        }
        view.hideVault()
        val pending = offer
        view.showStrip(
            when {
                pending != null -> StripState.Offer(pending.title, pending.packageName != null)
                showingSaved -> StripState.Saved
                field.isOwnApp -> StripState.Hidden
                else -> StripState.Ready(
                    locked = locked,
                    // Clips stay out of password and private fields.
                    clips = if (field.isPassword || field.noPersonalizedLearning) {
                        emptyList()
                    } else {
                        clips.take(MAX_STRIP_CLIPS).map { StripClip(it.id, it.text.replace('\n', ' ')) }
                    },
                    canSavePassword = typedPassword != null && host.settings.mayOfferPassword(fieldPackage),
                    canGeneratePassword = KeyboardSecurity.canGeneratePassword(locked, field),
                )
            },
        )
    }

    private fun defaultPage(): KeyboardPage {
        val manager = getSystemService(InputMethodManager::class.java)
        val current = manager.currentInputMethodSubtype
        if (current != null && enabledLanguageSubtypes().size > 1) return current.page()
        val saved = getSharedPreferences(PREFERENCES, MODE_PRIVATE).getString(KEY_LANGUAGE, null)
            ?.let { runCatching { KeyboardPage.valueOf(it) }.getOrNull() }
        return when {
            saved != null -> saved
            current != null -> current.page()
            else -> KeyboardLayouts.pageForLanguage(Locale.getDefault().language)
        }
    }

    private fun ownInputMethod(): InputMethodInfo? = getSystemService(InputMethodManager::class.java)
        .enabledInputMethodList
        .firstOrNull { it.packageName == packageName && it.serviceName == javaClass.name }

    private fun enabledLanguageSubtypes(): List<InputMethodSubtype> {
        val info = ownInputMethod() ?: return emptyList()
        return getSystemService(InputMethodManager::class.java).getEnabledInputMethodSubtypeList(info, true)
    }

    private fun InputMethodSubtype.page(): KeyboardPage =
        KeyboardLayouts.pageForLanguage(languageTag.ifEmpty { @Suppress("DEPRECATION") locale })

    private fun pageFor(info: EditorInfo): KeyboardPage = when (info.inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> KeyboardPage.NUMBERS
        // Passwords are almost always Latin, whatever language the user types in.
        else -> if (info.toFieldInfo().isPassword) KeyboardPage.ENGLISH else defaultPage()
    }

    private fun EditorInfo.toFieldInfo(): FieldInfo {
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val textPassword = inputClass == InputType.TYPE_CLASS_TEXT && variation in TEXT_PASSWORD_VARIATIONS
        val numberPassword = inputClass == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        return FieldInfo(
            isPassword = textPassword || numberPassword,
            isNumericPassword = numberPassword,
            noPersonalizedLearning = imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0,
            isOwnApp = packageName == this@GhostKeyboardService.packageName,
        )
    }

    private fun EditorInfo.isCodeField(): Boolean {
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val numeric = inputClass == InputType.TYPE_CLASS_NUMBER && variation != InputType.TYPE_NUMBER_VARIATION_PASSWORD
        return KeyboardSecurity.looksLikeCodeField(hintText?.toString(), fieldName, numeric)
    }

    private fun appTitle(): String {
        val name = fieldPackage ?: return getString(R.string.keyboard_name)
        return try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(name, 0)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            name
        }
    }

    private companion object {
        val EMPTY_FIELD = FieldInfo(
            isPassword = false,
            isNumericPassword = false,
            noPersonalizedLearning = false,
            isOwnApp = false,
        )

        const val ACTION_UNLOCK = "dev.dotsuite.ghostboard.action.UNLOCK"
        const val OWN_CLIP_LABEL = "DotGhostBoard"
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
        const val PREFERENCES = "ghost_keyboard"
        const val KEY_LANGUAGE = "language"
        const val MAX_STRIP_CLIPS = 15
        const val MAX_VAULT_RESULTS = 20
        const val MAX_WORD_DELETE_LOOKBACK = 64
        const val MAX_CURSOR_STEPS_PER_EVENT = 8
        const val GENERATED_PASSWORD_LENGTH = 20
        const val GENERATED_PIN_LENGTH = 12
        const val VAULT_IDLE_MS = 60_000L
        const val SAVED_NOTICE_MS = 2_000L

        val TEXT_PASSWORD_VARIATIONS = setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        )
    }
}
