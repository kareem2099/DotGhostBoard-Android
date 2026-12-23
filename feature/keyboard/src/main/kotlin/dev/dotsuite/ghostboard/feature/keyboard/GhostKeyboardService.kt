package dev.dotsuite.ghostboard.feature.keyboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.inputmethodservice.InputMethodService
import android.os.PersistableBundle
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import dev.dotsuite.ghostboard.core.clipboard.CapturePolicy
import dev.dotsuite.ghostboard.core.clipboard.FieldInfo
import dev.dotsuite.ghostboard.core.clipboard.ImageFormats
import dev.dotsuite.ghostboard.core.crypto.PasswordTools
import dev.dotsuite.ghostboard.core.crypto.VaultRecord
import dev.dotsuite.ghostboard.core.data.ClipItem
import dev.dotsuite.ghostboard.core.data.GhostHost
import dev.dotsuite.ghostboard.core.data.LockState
import dev.dotsuite.ghostboard.core.data.PendingOffer
import dev.dotsuite.ghostboard.core.data.SavedImage
import java.io.File
import java.io.IOException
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
import kotlinx.coroutines.withContext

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

    private var imagesOpen = false
    private var images: List<SavedImage> = emptyList()

    /** Decoded thumbnails, by image id. Emptied when the app locks. */
    private val thumbnails = HashMap<String, Bitmap>()

    /** The copy last looked at for an image, so opening the keyboard doesn't read it again. */
    private var lastImageClip: Long? = null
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
        removeOldCopies()
        scope.launch {
            host.lockManager.images.flatMapLatest { it?.images ?: flowOf(emptyList()) }.collect { saved ->
                images = saved
                val ids = saved.map { it.id }.toSet()
                thumbnails.keys.retainAll(ids)
                // Thumbnails are small, but decoding dozens still belongs off the main thread.
                val missing = saved.filter { it.id !in thumbnails }
                if (missing.isNotEmpty()) {
                    val decoded = withContext(Dispatchers.Default) {
                        missing.mapNotNull { image ->
                            BitmapFactory.decodeByteArray(image.thumbnail, 0, image.thumbnail.size)?.let { image.id to it }
                        }
                    }
                    if (images === saved) thumbnails.putAll(decoded)
                }
                refresh()
            }
        }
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
                    imagesOpen = false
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
        thumbnails.clear()
        keyboardView?.hidePopups()
        scope.cancel()
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val view = GhostKeyboardView(this, this)
        view.setLanguages(languages())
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
        imagesOpen = false
        keyboardView?.setStealthMode(KeyboardSecurity.shouldSuppressKeyFeedback(field))
        // The languages may have changed in the app's settings since the keyboard was last open.
        keyboardView?.setLanguages(languages())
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
        imagesOpen = false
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
        val next = KeyboardLanguage.next(view.languages, view.page).page
        view.showPage(next)
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit().putString(KEY_LANGUAGE, next.name).apply()
    }

    /** Opens Android's menu, so choosing another keyboard is always deliberate. */
    override fun onChooseKeyboard() {
        keyboardView?.hidePopups()
        getSystemService(InputMethodManager::class.java).showInputMethodPicker()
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

    override fun onImages() {
        if (!canShowImages()) return
        if (locked) return onUnlock()
        imagesOpen = !imagesOpen
        if (imagesOpen) {
            vaultOpen = false
            vaultQuery = ""
        }
        refresh()
    }

    override fun onImagesClose() {
        imagesOpen = false
        refresh()
    }

    override fun onImagePinned(id: String, pinned: Boolean) {
        val gallery = host.lockManager.images.value ?: return
        scope.launch { gallery.setPinned(id, pinned) }
    }

    override fun onImageDelete(id: String) {
        val gallery = host.lockManager.images.value ?: return
        scope.launch { gallery.delete(id) }
    }

    /**
     * Inserts a saved image. It's decrypted into a temporary file in the cache, which only the
     * app being typed in is allowed to read. If that field doesn't take images, the image is
     * copied instead, to paste.
     */
    override fun onImage(id: String) {
        if (!canShowImages() || locked) return
        val gallery = host.lockManager.images.value ?: return
        val image = images.firstOrNull { it.id == id } ?: return
        val editor = currentInputEditorInfo ?: return
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                val bytes = gallery.open(id) ?: return@withContext null
                shareableCopy(bytes, image.mimeType)
            }
            if (uri == null) {
                Toast.makeText(this@GhostKeyboardService, R.string.image_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val accepted = EditorInfoCompat.getContentMimeTypes(editor).any { ClipDescription.compareMimeTypes(image.mimeType, it) }
            val connection = currentInputConnection
            val committed = accepted && connection != null && InputConnectionCompat.commitContent(
                connection,
                editor,
                InputContentInfoCompat(uri, ClipDescription(getString(R.string.image_description), arrayOf(image.mimeType)), null),
                InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                null,
            )
            if (!committed) {
                // The label tells the clipboard listener this copy is the keyboard's own.
                clipboard.setPrimaryClip(android.content.ClipData.newUri(contentResolver, OWN_CLIP_LABEL, uri))
                Toast.makeText(this@GhostKeyboardService, R.string.image_copied, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Writes [bytes] to a fresh temporary file and returns its content URI. Old copies are removed first. */
    private fun shareableCopy(bytes: ByteArray, mimeType: String): Uri? = try {
        val directory = File(cacheDir, SHARED_IMAGES_DIRECTORY).apply { mkdirs() }
        removeOldCopies(directory)
        val file = File(directory, "${java.util.UUID.randomUUID()}.${ImageFormats.extension(mimeType)}")
        file.writeBytes(bytes)
        FileProvider.getUriForFile(this, "$packageName.images", file)
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** The app an image went to has usually read it within seconds, so copies don't linger. */
    private fun removeOldCopies(directory: File = File(cacheDir, SHARED_IMAGES_DIRECTORY)) {
        val cutoff = System.currentTimeMillis() - SHARED_IMAGE_LIFETIME_MS
        directory.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
    }

    /** Images stay out of password and private fields, and out of this app's own fields. */
    private fun canShowImages(): Boolean = !field.isPassword && !CapturePolicy.isPrivateField(field) && !field.isOwnApp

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
        val item = clip.getItemAt(0) ?: return
        val uri = item.uri
        if (uri != null && description.hasMimeType("image/*")) {
            saveCopiedImage(uri, description)
            return
        }
        val text = item.text?.toString() ?: return
        host.capture.clipSeen(text, description.extras.isSensitive(), appTitle(), isNewCopy)
    }

    /**
     * Keeps an image someone copied, if they turned that on. Android lets the keyboard read the
     * copied image itself, but only while handling this copy, so it's read now, off the main thread.
     */
    private fun saveCopiedImage(uri: Uri, description: ClipDescription) {
        if (!host.settings.saveImages || description.extras.isSensitive()) return
        val copiedAt = description.timestamp
        if (copiedAt == lastImageClip) return
        lastImageClip = copiedAt
        val resolver = contentResolver
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                try {
                    resolver.openInputStream(uri)?.use { it.readAtMost(ImageFormats.MAX_IMAGE_BYTES + 1) }
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            } ?: return@launch
            host.lockManager.storeImage(bytes)
        }
    }

    private fun java.io.InputStream.readAtMost(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(IMAGE_READ_BUFFER)
        while (output.size() < limit) {
            val read = read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (read < 0) break
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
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
        // Saved images can be as private as anything in the Vault, so screenshots skip them too.
        val secure = imagesOpen || KeyboardSecurity.shouldSecureWindow(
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
        if (imagesOpen && !locked && canShowImages()) {
            view.showImages(
                images.map { PanelImage(it.id, thumbnails[it.id], it.pinned) },
                savingOn = host.settings.saveImages,
            )
        } else {
            imagesOpen = false
            view.hideImages()
        }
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
                    canShowImages = canShowImages(),
                )
            },
        )
    }

    private fun languages(): List<KeyboardLanguage> = KeyboardLanguage.parse(host.settings.keyboardLanguages)

    /**
     * The language last chosen with the language key, or else the phone's language, as long as
     * it's still one of the chosen languages. Otherwise the first chosen language.
     */
    private fun defaultPage(): KeyboardPage {
        val enabled = languages().map { it.page }
        val saved = getSharedPreferences(PREFERENCES, MODE_PRIVATE).getString(KEY_LANGUAGE, null)
            ?.let { runCatching { KeyboardPage.valueOf(it) }.getOrNull() }
        val phone = KeyboardLayouts.pageForLanguage(Locale.getDefault().language)
        return listOfNotNull(saved, phone).firstOrNull { it in enabled } ?: enabled.first()
    }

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
        const val SHARED_IMAGES_DIRECTORY = "shared_images"
        const val SHARED_IMAGE_LIFETIME_MS = 10 * 60_000L
        const val IMAGE_READ_BUFFER = 64 * 1024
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
