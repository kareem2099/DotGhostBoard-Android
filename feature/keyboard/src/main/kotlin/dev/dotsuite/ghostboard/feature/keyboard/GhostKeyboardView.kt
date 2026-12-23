package dev.dotsuite.ghostboard.feature.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import java.util.Random
import kotlin.math.abs

/** What the row above the keys shows. */
sealed interface StripState {
    /** A secret is waiting for an answer. The secret itself is never on screen. */
    data class Offer(val title: String, val canNever: Boolean) : StripState
    data object Saved : StripState
    data class Ready(
        val locked: Boolean,
        val clips: List<StripClip>,
        val canSavePassword: Boolean,
        val canGeneratePassword: Boolean = false,
        val canShowImages: Boolean = false,
    ) : StripState

    data object Hidden : StripState
}

data class StripClip(val id: String, val text: String)

/** A saved image in the images panel. [thumbnail] is null until it has been decoded. */
data class PanelImage(val id: String, val thumbnail: Bitmap?, val pinned: Boolean)

data class VaultEntry(
    val id: String,
    val title: String,
    val isAppMatch: Boolean = false,
    val awaitingConfirm: Boolean = false,
)

/** Everything a key or strip chip can do. The view itself holds no user data. */
interface KeyboardActions {
    fun onText(text: String)
    fun onDelete()
    fun onEnter()
    fun onLanguage()
    fun onChooseKeyboard()
    fun onClip(id: String)
    fun onVault()
    fun onVaultEntry(id: String)
    fun onVaultClose()
    fun onUnlock()
    fun onSavePassword()
    fun onOfferSave()
    fun onOfferNotNow()
    fun onOfferNever()
    fun onGeneratePassword() {}
    fun onCursorMove(delta: Int) {}
    fun onDeleteWord() {}
    fun onSpecialKey(keyCode: Int) {}
    fun onImages() {}
    fun onImagesClose() {}
    fun onImage(id: String) {}
    fun onImagePinned(id: String, pinned: Boolean) {}
    fun onImageDelete(id: String) {}
}

/**
 * Plain views rather than Compose, because a keyboard has to respond instantly. The key grid
 * takes every touch itself instead of leaving it to each key, so a tap in the gap between keys
 * still types and a second finger can come down before the first one lifts.
 */
@SuppressLint("ViewConstructor")
class GhostKeyboardView(context: Context, private val actions: KeyboardActions) : LinearLayout(context) {
    private val handler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val stripRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        filterTouchesWhenObscured = true
        setPadding(dp(2), 0, dp(6), 0)
    }
    private val strip = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        filterTouchesWhenObscured = true
        addView(stripRow)
    }
    private val vaultList = LinearLayout(context).apply {
        orientation = VERTICAL
        filterTouchesWhenObscured = true
    }
    private val vaultPanel = ScrollView(context).apply {
        visibility = GONE
        filterTouchesWhenObscured = true
        addView(vaultList)
    }
    private val imagesGrid = LinearLayout(context).apply {
        orientation = VERTICAL
        filterTouchesWhenObscured = true
    }
    private val imagesTitle = TextView(context)
    private val imagesPanel = LinearLayout(context).apply {
        orientation = VERTICAL
        visibility = GONE
        filterTouchesWhenObscured = true
        addView(
            LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                filterTouchesWhenObscured = true
                addView(imagesTitle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            },
            LayoutParams(LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP)),
        )
        addView(
            ScrollView(context).apply {
                filterTouchesWhenObscured = true
                addView(imagesGrid)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f),
        )
    }
    private val keys = KeyGrid().apply {
        orientation = VERTICAL
        // Key positions don't mirror, and the Arabic layout is already in its own order.
        layoutDirection = LAYOUT_DIRECTION_LTR
        filterTouchesWhenObscured = true
    }

    var page = KeyboardPage.ENGLISH
        private set
    var shiftState = ShiftState.OFF
        private set
    var stealthMode = false
        private set

    private var languagePage = KeyboardPage.ENGLISH

    /** The languages the language key cycles through, in order. */
    var languages: List<KeyboardLanguage> = KeyboardLanguage.DEFAULT
        private set
    private var altPopup: PopupWindow? = null

    /** Cached references for in-place Shift updates on a letters page without rebuilding views. */
    private var shiftKeyView: TextView? = null
    private var shiftableLetterViews: List<Pair<TextView, String>> = emptyList()
    private var lastShuffledNumbers = false
    private var shownStrip: StripState? = null

    /** The keys on screen, in the same order as [keyRects]. */
    private var keyEntries: List<KeyEntry> = emptyList()
    private var keyRects: List<KeyRect>? = null
    private val touches = KeyTouches()

    private var previewEntry: KeyEntry? = null
    private val previewRect = RectF()
    private val previewKeyBounds = Rect()
    private val previewFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_POPUP_BG }
    private val previewBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1).toFloat()
        color = COLOR_GREEN_BORDER
    }
    private val previewText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COLOR_TEXT
        textAlign = Paint.Align.CENTER
    }

    enum class ShiftState { OFF, ONCE, LOCKED }

    init {
        orientation = VERTICAL
        filterTouchesWhenObscured = true
        setBackgroundColor(COLOR_BACKGROUND)
        setPadding(dp(4), dp(4), dp(4), dp(6))
        addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, dp(STRIP_HEIGHT_DP)))
        addView(vaultPanel, LayoutParams(LayoutParams.MATCH_PARENT, dp(VAULT_HEIGHT_DP)))
        addView(keys, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(imagesPanel, LayoutParams(LayoutParams.MATCH_PARENT, dp(IMAGES_HEIGHT_DP)))
        (imagesTitle.parent as LinearLayout).addView(chip(R.string.images_close, "images_close", onClick = actions::onImagesClose))
        imagesTitle.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(COLOR_META)
            setPadding(dp(8), 0, dp(8), 0)
        }
        showPage(KeyboardPage.ENGLISH)
    }

    /** Suppresses bright key press highlights in password and private fields. */
    fun setStealthMode(enabled: Boolean) {
        if (stealthMode == enabled) return
        stealthMode = enabled
        if (enabled) hidePreview()
        // Chips take their press colour from the mode, so the next strip is built afresh.
        shownStrip = null
        renderKeys(shuffleNumbers = lastShuffledNumbers)
    }

    /** Sets the languages the language key cycles through. Takes effect on the next page shown. */
    fun setLanguages(enabled: List<KeyboardLanguage>) {
        languages = enabled.ifEmpty { KeyboardLanguage.DEFAULT }
    }

    fun showPage(newPage: KeyboardPage, shuffleNumbers: Boolean = false, random: Random? = null) {
        hidePopups()
        if (KeyboardLanguage.of(newPage) != null) languagePage = newPage
        page = newPage
        lastShuffledNumbers = newPage == KeyboardPage.NUMBERS && shuffleNumbers
        if (!hasCase(newPage)) shiftState = ShiftState.OFF
        renderKeys(shuffleNumbers = lastShuffledNumbers, random = random)
    }

    /** Called after a letter is typed, so a single shift applies to one letter only. */
    fun letterTyped() {
        if (shiftState == ShiftState.ONCE) {
            shiftState = ShiftState.OFF
            updateShiftLabelsInPlace()
        }
    }

    fun hidePopups() {
        altPopup?.dismiss()
        altPopup = null
    }

    override fun onDetachedFromWindow() {
        touches.cancelAll()
        hidePopups()
        handler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    fun showStrip(state: StripState) {
        // The service asks after every key. Rebuilding the same chips each time made typing lag.
        if (state == shownStrip) return
        shownStrip = state
        stripRow.removeAllViews()
        when (state) {
            is StripState.Offer -> {
                stripRow.addView(
                    stripLabel(
                        text = context.getString(R.string.offer_question, state.title),
                        color = COLOR_WARNING,
                        maxWidthDp = OFFER_LABEL_MAX_WIDTH_DP,
                        compact = true,
                    ),
                )
                stripRow.addView(chip(R.string.offer_save, "offer_save", accent = true, compact = true, onClick = actions::onOfferSave))
                stripRow.addView(chip(R.string.offer_not_now, "offer_not_now", compact = true, onClick = actions::onOfferNotNow))
                if (state.canNever) {
                    stripRow.addView(chip(R.string.offer_never, "offer_never", compact = true, onClick = actions::onOfferNever))
                }
            }
            StripState.Saved -> stripRow.addView(stripLabel(context.getString(R.string.offer_saved), COLOR_GREEN))
            is StripState.Ready -> {
                if (state.canGeneratePassword) {
                    stripRow.addView(chip(R.string.strip_generate_password, "generate_password", accent = true, onClick = actions::onGeneratePassword))
                }
                if (state.canSavePassword) {
                    stripRow.addView(chip(R.string.strip_save_password, "save_password", accent = true, onClick = actions::onSavePassword))
                }
                if (state.locked) {
                    stripRow.addView(chip(R.string.strip_locked, "unlock", onClick = actions::onUnlock))
                } else {
                    stripRow.addView(chip(R.string.strip_vault, "vault", accent = true, onClick = actions::onVault))
                    if (state.canShowImages) {
                        stripRow.addView(chip(R.string.strip_images, "images", onClick = actions::onImages))
                    }
                    state.clips.forEach { clip ->
                        stripRow.addView(textChip(clip.text, "clip", mono = true) { actions.onClip(clip.id) })
                    }
                    if (state.clips.isEmpty() && !state.canGeneratePassword && !state.canSavePassword) {
                        stripRow.addView(stripLabel(context.getString(R.string.strip_empty), COLOR_META))
                    }
                }
            }
            StripState.Hidden -> Unit
        }
        strip.scrollTo(0, 0)
    }

    fun showVault(query: String, entries: List<VaultEntry>) {
        hidePopups()
        vaultPanel.visibility = VISIBLE
        strip.visibility = GONE
        vaultList.removeAllViews()
        vaultList.addView(
            LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                filterTouchesWhenObscured = true
                addView(
                    stripLabel(if (query.isEmpty()) context.getString(R.string.vault_search_hint) else query, if (query.isEmpty()) COLOR_META else COLOR_TEXT),
                    LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(chip(R.string.vault_close, "vault_close", onClick = actions::onVaultClose))
            },
        )
        if (entries.isEmpty()) vaultList.addView(stripLabel(context.getString(R.string.vault_none), COLOR_META))
        entries.forEach { entry ->
            val label = when {
                entry.awaitingConfirm -> context.getString(R.string.vault_confirm_non_password, entry.title)
                entry.isAppMatch -> "★ 🔐 ${entry.title}"
                else -> "🔐 ${entry.title}"
            }
            val row = textChip(
                text = label,
                tag = "vault_entry",
                mono = false,
                accent = entry.isAppMatch && !entry.awaitingConfirm,
                warning = entry.awaitingConfirm,
            ) { actions.onVaultEntry(entry.id) }
            vaultList.addView(
                row,
                LayoutParams(LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP)).apply { setMargins(0, dp(2), 0, dp(2)) },
            )
        }
    }

    fun hideVault() {
        vaultPanel.visibility = GONE
        strip.visibility = VISIBLE
    }

    val imagesShown: Boolean get() = imagesPanel.visibility == VISIBLE

    /**
     * Shows saved images in place of the keys, newest first and pinned ones before them. A tap
     * inserts an image, and holding one offers to pin or delete it.
     */
    fun showImages(images: List<PanelImage>, savingOn: Boolean) {
        hidePopups()
        touches.cancelAll()
        // Takes the keys' place at the same height, so the keyboard doesn't jump.
        if (keys.height > 0) imagesPanel.layoutParams = imagesPanel.layoutParams.apply { height = keys.height }
        keys.visibility = GONE
        imagesPanel.visibility = VISIBLE
        imagesTitle.text = context.getString(R.string.images_title, images.size)
        imagesGrid.removeAllViews()
        if (images.isEmpty()) {
            imagesGrid.addView(
                TextView(context).apply {
                    text = context.getString(if (savingOn) R.string.images_empty else R.string.images_off)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(COLOR_META)
                    gravity = Gravity.CENTER
                    setPadding(dp(16), dp(24), dp(16), dp(24))
                },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
            )
            return
        }
        images.chunked(IMAGES_PER_ROW).forEach { row ->
            val rowView = LinearLayout(context).apply {
                orientation = HORIZONTAL
                filterTouchesWhenObscured = true
            }
            row.forEach { image -> rowView.addView(imageCell(image), cellParams()) }
            repeat(IMAGES_PER_ROW - row.size) { rowView.addView(View(context), cellParams()) }
            imagesGrid.addView(rowView)
        }
    }

    fun hideImages() {
        if (!imagesShown) return
        hidePopups()
        imagesPanel.visibility = GONE
        keys.visibility = VISIBLE
        imagesGrid.removeAllViews()
    }

    private fun cellParams() = LayoutParams(0, dp(IMAGE_CELL_HEIGHT_DP), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }

    private fun imageCell(image: PanelImage): View = FrameLayout(context).apply {
        tag = "image_${image.id}"
        filterTouchesWhenObscured = true
        contentDescription = context.getString(R.string.image_description)
        background = keyBackground(COLOR_CARD, radius = 8, stroke = if (image.pinned) COLOR_GREEN_BORDER else COLOR_CARD_BORDER)
        clipToOutline = true
        val inset = dp(1)
        addView(
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                image.thumbnail?.let(::setImageBitmap)
            },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply {
                setMargins(inset, inset, inset, inset)
            },
        )
        if (image.pinned) {
            addView(
                TextView(context).apply {
                    text = "📌"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setPadding(dp(3), dp(1), dp(3), dp(1))
                },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END),
            )
        }
        setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            actions.onImage(image.id)
        }
        setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            showImageMenu(it, image)
            true
        }
    }

    private fun showImageMenu(anchor: View, image: PanelImage) {
        hidePopups()
        val container = LinearLayout(context).apply {
            orientation = HORIZONTAL
            filterTouchesWhenObscured = true
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(COLOR_POPUP_BG)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), COLOR_GREEN_BORDER)
            }
        }
        container.addView(
            chip(if (image.pinned) R.string.image_unpin else R.string.image_pin, "image_pin", accent = true) {
                hidePopups()
                actions.onImagePinned(image.id, !image.pinned)
            },
        )
        container.addView(
            chip(R.string.image_delete, "image_delete") {
                hidePopups()
                actions.onImageDelete(image.id)
            },
        )
        container.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        val popup = PopupWindow(container, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, false).apply {
            isOutsideTouchable = true
            elevation = dp(8).toFloat()
        }
        popup.showAsDropDown(anchor, (anchor.width - container.measuredWidth) / 2, -(anchor.height + container.measuredHeight + dp(4)))
        altPopup = popup
    }

    private fun renderKeys(shuffleNumbers: Boolean = false, random: Random? = null) {
        touches.cancelAll()
        keys.removeAllViews()
        keyRects = null
        shiftKeyView = null
        val entries = mutableListOf<KeyEntry>()
        val shiftable = mutableListOf<Pair<TextView, String>>()
        val shifted = shiftState != ShiftState.OFF
        val languageKey = languages.size > 1
        val rows = if (random != null) {
            KeyboardLayouts.rows(page, shifted, shuffleNumbers, random, languageKey)
        } else {
            KeyboardLayouts.rows(page, shifted, shuffleNumbers, languageKey = languageKey)
        }
        rows.forEach { row ->
            val rowView = LinearLayout(context).apply {
                orientation = HORIZONTAL
                filterTouchesWhenObscured = true
            }
            row.forEach { key ->
                val view = keyView(key)
                entries += KeyEntry(key, view)
                if (key is Key.Shift) shiftKeyView = view
                if (hasCase(page) && key is Key.Letter && key.text.length == 1 && key.text[0].isLetter()) {
                    shiftable += view to key.text.lowercase()
                }
                rowView.addView(view, LayoutParams(0, dp(KEY_HEIGHT_DP), key.weight).apply { setMargins(dp(2), dp(3), dp(2), dp(3)) })
            }
            keys.addView(rowView)
        }
        shiftableLetterViews = shiftable
        keyEntries = entries
    }

    /** Updates letter case and the shift glyph in place without recreating any views. */
    private fun updateShiftLabelsInPlace() {
        if (!hasCase(page) || shiftableLetterViews.isEmpty()) {
            renderKeys()
            return
        }
        val shifted = shiftState != ShiftState.OFF
        shiftKeyView?.text = if (shiftState == ShiftState.LOCKED) "⇪" else "⇧"
        shiftableLetterViews.forEach { (tv, baseLower) ->
            val display = if (shifted) baseLower.uppercase() else baseLower
            tv.text = display
            tv.tag = "key_$display"
            tv.contentDescription = display
        }
    }

    private fun keyView(key: Key): TextView {
        val special = key !is Key.Letter && key !is Key.Space
        val view = TextView(context).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            filterTouchesWhenObscured = true
            tag = keyTag(key)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (special) 13.5f else 18f)
            setTextColor(if (special) COLOR_GREEN_SOFT else COLOR_TEXT)
            background = keyBackground(if (special) COLOR_KEY_SPECIAL else COLOR_KEY, radius = 6, stroke = COLOR_KEY_BORDER)
            text = keyLabel(key)
            contentDescription = keyDescription(key)
            isHapticFeedbackEnabled = true
        }
        // Touches never reach the key itself (see KeyGrid). These listeners serve TalkBack and
        // other accessibility services, which click a key rather than touch it.
        view.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            press(key, view)
        }
        if (key is Key.Letter && key.alts.isNotEmpty()) {
            view.setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showAltPopup(view, key.alts)
                true
            }
        }
        if (key is Key.Space) {
            view.setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                actions.onChooseKeyboard()
                true
            }
        }
        return view
    }

    private fun press(key: Key, view: TextView) {
        when (key) {
            is Key.Letter -> {
                // Read the displayed text, which Shift updates in place.
                val emitted = if (hasCase(page) && key.text.length == 1 && key.text[0].isLetter()) {
                    view.text.toString()
                } else {
                    key.text
                }
                actions.onText(emitted)
                letterTyped()
            }
            is Key.Special -> actions.onSpecialKey(key.keyCode)
            is Key.Shift -> {
                shiftState = when (shiftState) {
                    ShiftState.OFF -> ShiftState.ONCE
                    ShiftState.ONCE -> ShiftState.LOCKED
                    ShiftState.LOCKED -> ShiftState.OFF
                }
                updateShiftLabelsInPlace()
            }
            is Key.Delete -> actions.onDelete()
            is Key.Enter -> actions.onEnter()
            is Key.Space -> actions.onText(" ")
            is Key.Language -> actions.onLanguage()
            // "ABC" returns to whichever language the user was typing in.
            is Key.Page -> showPage(if (key.page == KeyboardPage.ENGLISH) languagePage else key.page)
        }
    }

    private fun showAltPopup(anchor: View, letterAlts: List<String>) {
        hidePopups()
        // With Shift on, accented letters come out in capitals too: É, not é.
        val upper = hasCase(page) && shiftState != ShiftState.OFF
        val alts = if (upper) {
            letterAlts.map { if (it.length == 1 && it[0].isLetter()) it[0].uppercaseChar().toString() else it }
        } else {
            letterAlts
        }
        val container = LinearLayout(context).apply {
            orientation = HORIZONTAL
            filterTouchesWhenObscured = true
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(COLOR_POPUP_BG)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), COLOR_GREEN_BORDER)
            }
        }
        alts.forEach { alt ->
            val altView = TextView(context).apply {
                text = alt
                tag = "alt_$alt"
                gravity = Gravity.CENTER
                minWidth = dp(38)
                height = dp(40)
                setPadding(dp(8), 0, dp(8), 0)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(COLOR_TEXT)
                filterTouchesWhenObscured = true
                background = keyBackground(COLOR_KEY, radius = 6, stroke = COLOR_KEY_BORDER)
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    actions.onText(alt)
                    letterTyped()
                    hidePopups()
                }
            }
            container.addView(
                altView,
                LayoutParams(LayoutParams.WRAP_CONTENT, dp(40)).apply { setMargins(dp(2), 0, dp(2), 0) },
            )
        }
        container.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        val popup = PopupWindow(container, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, false).apply {
            isOutsideTouchable = true
            elevation = dp(8).toFloat()
        }
        val offsetX = (anchor.width - container.measuredWidth) / 2
        val offsetY = -(anchor.height + container.measuredHeight + dp(6))
        popup.showAsDropDown(anchor, offsetX, offsetY)
        altPopup = popup
    }

    private fun keyAt(x: Float, y: Float): KeyEntry? {
        val rects = keyRects ?: keyEntries.map { entry ->
            val row = entry.view.parent as View
            KeyRect(
                left = (row.left + entry.view.left).toFloat(),
                top = (row.top + entry.view.top).toFloat(),
                right = (row.left + entry.view.right).toFloat(),
                bottom = (row.top + entry.view.bottom).toFloat(),
            )
        }.also { keyRects = it }
        return keyEntries.getOrNull(KeyHitTest.nearest(rects, x, y))
    }

    /** Shows the pressed letter above the finger, drawn in this view so no window is made. */
    private fun showPreview(entry: KeyEntry) {
        if (stealthMode || entry.view.width == 0) return
        previewEntry = entry
        previewKeyBounds.set(0, 0, entry.view.width, entry.view.height)
        offsetDescendantRectToMyCoords(entry.view, previewKeyBounds)
        val bubbleWidth = maxOf(previewKeyBounds.width() * PREVIEW_WIDTH_RATIO, dp(PREVIEW_MIN_WIDTH_DP).toFloat())
        val bubbleHeight = dp(PREVIEW_HEIGHT_DP).toFloat()
        val left = (previewKeyBounds.exactCenterX() - bubbleWidth / 2).coerceIn(0f, maxOf(0f, width - bubbleWidth))
        val top = maxOf(0f, previewKeyBounds.top - bubbleHeight + dp(PREVIEW_OVERLAP_DP))
        previewRect.set(left, top, left + bubbleWidth, top + bubbleHeight)
        invalidate()
    }

    private fun hidePreview() {
        if (previewEntry == null) return
        previewEntry = null
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val entry = previewEntry ?: return
        val radius = dp(10).toFloat()
        canvas.drawRoundRect(previewRect, radius, radius, previewFill)
        canvas.drawRoundRect(previewRect, radius, radius, previewBorder)
        // Read the label from the view, so Shift's in-place case change shows here too.
        val label = entry.view.text
        previewText.textSize = sp(if (label.length > 2) PREVIEW_LONG_TEXT_SP else PREVIEW_TEXT_SP)
        val baseline = previewRect.centerY() - (previewText.descent() + previewText.ascent()) / 2
        canvas.drawText(label, 0, label.length, previewRect.centerX(), baseline, previewText)
    }

    /** One key on screen and the view that draws it. */
    private class KeyEntry(val key: Key, val view: TextView)

    /** The rows of keys. It handles their touches itself, see [KeyTouches]. */
    @SuppressLint("ViewConstructor")
    private inner class KeyGrid : LinearLayout(context) {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            // The same tapjacking check a view makes before it handles a touch.
            if (!onFilterTouchEventForSecurity(event)) {
                touches.cancelAll()
                return false
            }
            touches.onTouch(event)
            return true
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            keyRects = null
        }
    }

    /**
     * Turns touches on the key grid into key presses.
     *
     * - Each finger is tracked on its own. When a new finger comes down, keys still held are
     *   typed straight away, so fast rolling taps come out in the order they were pressed.
     * - A tap types the key closest to where it landed, and a finger that slides a little
     *   still types it: nothing is cancelled by touch slop as a plain click would be.
     * - Holding a letter with alternatives shows them, holding delete repeats it, swiping left
     *   on delete deletes a word and dragging on the spacebar moves the cursor.
     */
    private inner class KeyTouches {
        private val pointers = LinkedHashMap<Int, Pointer>()
        private val longPressMs = ViewConfiguration.getLongPressTimeout().toLong()
        private val wordSwipePx = dp(WORD_SWIPE_DP).toFloat()
        private val cursorStepPx = dp(CURSOR_STEP_DP).toFloat()
        private val spaceDragStartPx = maxOf(touchSlop, dp(SPACE_DRAG_START_DP)).toFloat()

        private inner class Pointer(val entry: KeyEntry, val downX: Float) {
            /** True once this finger's key has been typed or turned into a gesture. */
            var done = false
            var dragging = false
            var wordDeleted = false
            var lastX = downX
            var remainderPx = 0f
            val hold = Runnable { onHold(this) }
        }

        fun onTouch(event: MotionEvent) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // A new gesture. Anything left from an earlier one was never lifted, so it
                    // is dropped rather than typed.
                    cancelAll()
                    down(event, event.actionIndex)
                }
                MotionEvent.ACTION_POINTER_DOWN -> down(event, event.actionIndex)
                MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) move(event.getPointerId(i), event.getX(i))
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> up(event.getPointerId(event.actionIndex))
                MotionEvent.ACTION_CANCEL -> cancelAll()
            }
        }

        fun cancelAll() {
            val held = pointers.values.toList()
            pointers.clear()
            held.forEach(::release)
        }

        private fun down(event: MotionEvent, index: Int) {
            hidePopups()
            // Type what the other fingers are holding first. This may switch pages (a page key
            // held while tapping another), so the new key is looked up only afterwards.
            for ((id, held) in pointers.entries.toList()) {
                if (pointers[id] !== held) continue
                pointers.remove(id)
                finish(held)
            }
            val x = event.getX(index)
            val entry = keyAt(x, event.getY(index)) ?: return
            val pointer = Pointer(entry, x)
            pointers[event.getPointerId(index)] = pointer
            entry.view.isPressed = true
            entry.view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            val key = entry.key
            if (key is Key.Letter) {
                showPreview(entry)
                if (key.alts.isNotEmpty()) handler.postDelayed(pointer.hold, longPressMs)
            } else if (key is Key.Delete) {
                handler.postDelayed(pointer.hold, DELETE_REPEAT_DELAY_MS)
            } else if (key is Key.Space) {
                handler.postDelayed(pointer.hold, longPressMs)
            }
        }

        private fun move(id: Int, x: Float) {
            val pointer = pointers[id] ?: return
            when (pointer.entry.key) {
                is Key.Space -> moveCursor(pointer, x)
                is Key.Delete -> if (!pointer.wordDeleted && pointer.downX - x >= wordSwipePx) {
                    handler.removeCallbacks(pointer.hold)
                    pointer.wordDeleted = true
                    pointer.done = true
                    pointer.entry.view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    actions.onDeleteWord()
                }
                else -> Unit
            }
        }

        private fun moveCursor(pointer: Pointer, x: Float) {
            if (!pointer.dragging) {
                if (abs(x - pointer.downX) < spaceDragStartPx) return
                handler.removeCallbacks(pointer.hold)
                pointer.dragging = true
                pointer.done = true
                pointer.lastX = x
                pointer.remainderPx = 0f
                return
            }
            val delta = x - pointer.lastX
            pointer.lastX = x
            val (steps, rest) = KeyboardSecurity.cursorSteps(pointer.remainderPx + delta, cursorStepPx)
            pointer.remainderPx = rest
            if (steps != 0) {
                pointer.entry.view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                actions.onCursorMove(steps)
            }
        }

        private fun up(id: Int) {
            val pointer = pointers.remove(id) ?: return
            finish(pointer)
        }

        /** Types the finger's key unless a gesture already used it, then lets it go. */
        private fun finish(pointer: Pointer) {
            release(pointer)
            if (!pointer.done) {
                pointer.done = true
                press(pointer.entry.key, pointer.entry.view)
            }
        }

        private fun release(pointer: Pointer) {
            handler.removeCallbacks(pointer.hold)
            pointer.entry.view.isPressed = false
            if (previewEntry === pointer.entry) hidePreview()
        }

        private fun onHold(pointer: Pointer) {
            when (val key = pointer.entry.key) {
                is Key.Delete -> {
                    pointer.done = true
                    actions.onDelete()
                    handler.postDelayed(pointer.hold, DELETE_REPEAT_MS)
                }
                is Key.Letter -> {
                    pointer.done = true
                    pointer.entry.view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    hidePreview()
                    showAltPopup(pointer.entry.view, key.alts)
                }
                // Holding the spacebar still opens Android's keyboard menu, as on Gboard.
                is Key.Space -> if (!pointer.dragging) {
                    pointer.done = true
                    pointer.entry.view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    actions.onChooseKeyboard()
                }
                else -> Unit
            }
        }
    }

    private fun hasCase(page: KeyboardPage) = KeyboardLanguage.of(page)?.hasCase == true

    private fun keyLabel(key: Key): String = when (key) {
        is Key.Letter -> key.label
        is Key.Special -> key.label
        is Key.Shift -> if (shiftState == ShiftState.LOCKED) "⇪" else "⇧"
        is Key.Delete -> "⌫"
        is Key.Enter -> "↵"
        is Key.Space -> KeyboardLanguage.of(page)?.spaceLabel ?: if (page == KeyboardPage.DEV) "Dev" else ""
        // Names the language the key switches to.
        is Key.Language -> KeyboardLanguage.next(languages, page).keyLabel
        is Key.Page -> key.label
    }

    private fun keyDescription(key: Key): String = when (key) {
        is Key.Letter -> key.label
        is Key.Special -> key.label
        is Key.Shift -> context.getString(R.string.key_shift)
        is Key.Delete -> context.getString(R.string.key_delete)
        is Key.Enter -> context.getString(R.string.key_enter)
        is Key.Space -> context.getString(R.string.key_space)
        is Key.Language -> context.getString(R.string.key_language)
        is Key.Page -> if (key.page == KeyboardPage.DEV) context.getString(R.string.key_dev) else key.label
    }

    private fun keyTag(key: Key): String = when (key) {
        is Key.Letter -> "key_${key.text}"
        is Key.Special -> "key_special_${key.label}"
        is Key.Shift -> "key_shift"
        is Key.Delete -> "key_delete"
        is Key.Enter -> "key_enter"
        is Key.Space -> "key_space"
        is Key.Language -> "key_language"
        is Key.Page -> "key_page_${key.page}"
    }

    private fun chip(
        label: Int,
        tag: String,
        accent: Boolean = false,
        compact: Boolean = false,
        onClick: () -> Unit,
    ): TextView = textChip(context.getString(label), tag, mono = false, accent = accent, compact = compact, onClick = onClick)

    private fun textChip(
        text: String,
        tag: String,
        mono: Boolean,
        accent: Boolean = false,
        warning: Boolean = false,
        compact: Boolean = false,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        this.text = text
        this.tag = tag
        filterTouchesWhenObscured = true
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = dp(CHIP_MAX_WIDTH_DP)
        gravity = Gravity.CENTER_VERTICAL
        typeface = if (mono) Typeface.MONOSPACE else Typeface.DEFAULT
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 11.5f else 12f)
        setTextColor(
            when {
                warning -> COLOR_WARNING
                accent -> COLOR_GREEN
                else -> COLOR_ITEM_TEXT
            },
        )
        val padH = dp(if (compact) 8 else 10)
        setPadding(padH, 0, padH, 0)
        background = keyBackground(
            color = when {
                warning -> COLOR_WARNING_DARK
                accent -> COLOR_GREEN_DARK
                else -> COLOR_CARD
            },
            radius = 8,
            stroke = when {
                warning -> COLOR_WARNING
                accent -> COLOR_GREEN_BORDER
                else -> COLOR_CARD_BORDER
            },
        )
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(CHIP_HEIGHT_DP)).apply { setMargins(dp(2), 0, dp(2), 0) }
        setOnClickListener { onClick() }
    }

    private fun stripLabel(
        text: String,
        color: Int,
        maxWidthDp: Int = LABEL_MAX_WIDTH_DP,
        compact: Boolean = false,
    ): TextView = TextView(context).apply {
        this.text = text
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = dp(maxWidthDp)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 11.5f else 12f)
        setTextColor(color)
        setPadding(dp(if (compact) 6 else 8), 0, dp(if (compact) 4 else 8), 0)
    }

    private fun keyBackground(color: Int, radius: Int, stroke: Int): RippleDrawable {
        val shape = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), stroke)
        }
        val pressColor = if (stealthMode) COLOR_PRESSED_STEALTH else COLOR_PRESSED
        return RippleDrawable(ColorStateList.valueOf(pressColor), shape, null)
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics,
    ).toInt()

    private fun sp(value: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        value,
        resources.displayMetrics,
    )

    private companion object {
        const val KEY_HEIGHT_DP = 46
        const val IMAGES_HEIGHT_DP = 4 * (KEY_HEIGHT_DP + 6)
        const val IMAGES_PER_ROW = 4
        const val IMAGE_CELL_HEIGHT_DP = 76
        const val STRIP_HEIGHT_DP = 42
        const val VAULT_HEIGHT_DP = 150
        const val ROW_HEIGHT_DP = 36
        const val CHIP_HEIGHT_DP = 34
        const val CHIP_MAX_WIDTH_DP = 220
        const val LABEL_MAX_WIDTH_DP = 170
        const val OFFER_LABEL_MAX_WIDTH_DP = 124
        const val WORD_SWIPE_DP = 28
        const val CURSOR_STEP_DP = 14
        const val DELETE_REPEAT_DELAY_MS = 400L
        const val DELETE_REPEAT_MS = 60L
        const val SPACE_DRAG_START_DP = 18
        const val PREVIEW_HEIGHT_DP = 52
        const val PREVIEW_MIN_WIDTH_DP = 44
        const val PREVIEW_OVERLAP_DP = 6
        const val PREVIEW_WIDTH_RATIO = 1.25f
        const val PREVIEW_TEXT_SP = 26f
        const val PREVIEW_LONG_TEXT_SP = 18f

        // Refined Ghost Dark palette matching :core:ui.
        val COLOR_BACKGROUND = Color.parseColor("#0B0D0E")
        val COLOR_POPUP_BG = Color.parseColor("#14181B")
        val COLOR_KEY = Color.parseColor("#181D21")
        val COLOR_KEY_SPECIAL = Color.parseColor("#13171A")
        val COLOR_KEY_BORDER = Color.parseColor("#23292E")
        val COLOR_CARD = Color.parseColor("#14181B")
        val COLOR_CARD_BORDER = Color.parseColor("#23292E")
        val COLOR_TEXT = Color.parseColor("#E4E8EB")
        val COLOR_ITEM_TEXT = Color.parseColor("#D5DADF")
        val COLOR_META = Color.parseColor("#68737C")
        val COLOR_GREEN = Color.parseColor("#00FF41")
        val COLOR_GREEN_SOFT = Color.parseColor("#5EE889")
        val COLOR_GREEN_DARK = Color.parseColor("#0F2B18")
        val COLOR_GREEN_BORDER = Color.parseColor("#1F5A33")
        val COLOR_WARNING = Color.parseColor("#FFA938")
        val COLOR_WARNING_DARK = Color.parseColor("#261A09")
        val COLOR_PRESSED = Color.parseColor("#4400FF41")
        val COLOR_PRESSED_STEALTH = Color.parseColor("#18FFFFFF")
    }
}
