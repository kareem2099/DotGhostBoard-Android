package dev.dotsuite.ghostboard.feature.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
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
import android.widget.HorizontalScrollView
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
    ) : StripState

    data object Hidden : StripState
}

data class StripClip(val id: String, val text: String)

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
}

/** Plain views rather than Compose, because a keyboard has to respond instantly. */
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
    private val keys = LinearLayout(context).apply {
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
    private var altPopup: PopupWindow? = null

    /** Cached references for in-place Shift updates on the English page without rebuilding views. */
    private var shiftKeyView: TextView? = null
    private var shiftableLetterViews: List<Pair<TextView, String>> = emptyList()
    private var lastShuffledNumbers = false

    enum class ShiftState { OFF, ONCE, LOCKED }

    init {
        orientation = VERTICAL
        filterTouchesWhenObscured = true
        setBackgroundColor(COLOR_BACKGROUND)
        setPadding(dp(4), dp(4), dp(4), dp(6))
        addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, dp(STRIP_HEIGHT_DP)))
        addView(vaultPanel, LayoutParams(LayoutParams.MATCH_PARENT, dp(VAULT_HEIGHT_DP)))
        addView(keys, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        showPage(KeyboardPage.ENGLISH)
    }

    /** Suppresses bright key press highlights in password and private fields. */
    fun setStealthMode(enabled: Boolean) {
        if (stealthMode == enabled) return
        stealthMode = enabled
        renderKeys(shuffleNumbers = lastShuffledNumbers)
    }

    fun showPage(newPage: KeyboardPage, shuffleNumbers: Boolean = false, random: Random? = null) {
        hidePopups()
        if (newPage == KeyboardPage.ARABIC || newPage == KeyboardPage.ENGLISH) languagePage = newPage
        page = newPage
        lastShuffledNumbers = newPage == KeyboardPage.NUMBERS && shuffleNumbers
        if (newPage != KeyboardPage.ENGLISH) shiftState = ShiftState.OFF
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
        hidePopups()
        handler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    fun showStrip(state: StripState) {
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

    private fun renderKeys(shuffleNumbers: Boolean = false, random: Random? = null) {
        keys.removeAllViews()
        shiftKeyView = null
        val shiftable = mutableListOf<Pair<TextView, String>>()
        val rows = if (random != null) {
            KeyboardLayouts.rows(page, shiftState != ShiftState.OFF, shuffleNumbers, random)
        } else {
            KeyboardLayouts.rows(page, shiftState != ShiftState.OFF, shuffleNumbers)
        }
        rows.forEach { row ->
            val rowView = LinearLayout(context).apply {
                orientation = HORIZONTAL
                filterTouchesWhenObscured = true
            }
            row.forEach { key ->
                val view = keyView(key)
                if (key is Key.Shift) shiftKeyView = view
                if (page == KeyboardPage.ENGLISH && key is Key.Letter && key.text.length == 1 && key.text[0].isLetter()) {
                    shiftable += view to key.text.lowercase()
                }
                rowView.addView(view, LayoutParams(0, dp(KEY_HEIGHT_DP), key.weight).apply { setMargins(dp(2), dp(3), dp(2), dp(3)) })
            }
            keys.addView(rowView)
        }
        shiftableLetterViews = shiftable
    }

    /** Updates English letter case and shift glyph in-place without recreating any views. */
    private fun updateShiftLabelsInPlace() {
        if (page != KeyboardPage.ENGLISH || shiftableLetterViews.isEmpty()) {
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

    @SuppressLint("ClickableViewAccessibility")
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
        view.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            press(key, view)
        }
        when (key) {
            is Key.Delete -> view.setOnTouchListener(DeleteGestureListener())
            is Key.Space -> view.setOnTouchListener(SpacebarTrackpadListener())
            is Key.Letter -> if (key.alts.isNotEmpty()) {
                view.setOnLongClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    showAltPopup(view, key.alts)
                    true
                }
            }
            else -> Unit
        }
        return view
    }

    private fun press(key: Key, view: TextView) {
        when (key) {
            is Key.Letter -> {
                // Read current displayed text for English keys updated in-place by Shift.
                val emitted = if (page == KeyboardPage.ENGLISH && key.text.length == 1 && key.text[0].isLetter()) {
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
            is Key.ChooseKeyboard -> actions.onChooseKeyboard()
            // "ABC" returns to whichever language the user was typing in.
            is Key.Page -> showPage(if (key.page == KeyboardPage.ENGLISH) languagePage else key.page)
        }
    }

    private fun showAltPopup(anchor: View, alts: List<String>) {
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

    /** Repeats character delete while held, or deletes a whole word when swiped left. */
    private inner class DeleteGestureListener : OnTouchListener {
        private var repeated = false
        private var wordDeleted = false
        private var downX = 0f
        private val swipeThresholdPx = dp(WORD_SWIPE_DP).toFloat()
        private val repeat = object : Runnable {
            override fun run() {
                if (wordDeleted) return
                repeated = true
                actions.onDelete()
                handler.postDelayed(this, DELETE_REPEAT_MS)
            }
        }

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    repeated = false
                    wordDeleted = false
                    downX = event.x
                    handler.postDelayed(repeat, DELETE_REPEAT_DELAY_MS)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!wordDeleted && downX - event.x >= swipeThresholdPx) {
                        handler.removeCallbacks(repeat)
                        wordDeleted = true
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        actions.onDeleteWord()
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(repeat)
                    if (repeated || wordDeleted) {
                        view.isPressed = false
                        return true
                    }
                }
            }
            return false
        }
    }

    /** Horizontal drag on the spacebar moves the cursor like a trackpad; tap still inserts space. */
    private inner class SpacebarTrackpadListener : OnTouchListener {
        private var downX = 0f
        private var lastX = 0f
        private var dragging = false
        private var remainderPx = 0f
        private val stepPx = dp(CURSOR_STEP_DP).toFloat()

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    lastX = event.x
                    dragging = false
                    remainderPx = 0f
                }
                MotionEvent.ACTION_MOVE -> {
                    val totalDx = event.x - downX
                    if (!dragging && abs(totalDx) >= touchSlop) {
                        dragging = true
                        lastX = event.x
                        remainderPx = 0f
                    }
                    if (dragging) {
                        val delta = event.x - lastX
                        lastX = event.x
                        val (steps, rest) = KeyboardSecurity.cursorSteps(remainderPx + delta, stepPx)
                        remainderPx = rest
                        if (steps != 0) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            actions.onCursorMove(steps)
                        }
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        dragging = false
                        view.isPressed = false
                        return true
                    }
                }
            }
            return false
        }
    }

    private fun keyLabel(key: Key): String = when (key) {
        is Key.Letter -> key.label
        is Key.Special -> key.label
        is Key.Shift -> if (shiftState == ShiftState.LOCKED) "⇪" else "⇧"
        is Key.Delete -> "⌫"
        is Key.Enter -> "↵"
        is Key.Space -> when (page) {
            KeyboardPage.ARABIC -> "عربي"
            KeyboardPage.ENGLISH -> "English"
            KeyboardPage.DEV -> "Dev"
            else -> ""
        }
        is Key.Language -> if (page == KeyboardPage.ARABIC) "EN" else "ع"
        is Key.ChooseKeyboard -> "🌐"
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
        is Key.ChooseKeyboard -> context.getString(R.string.key_choose_keyboard)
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
        is Key.ChooseKeyboard -> "key_choose"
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

    private companion object {
        const val KEY_HEIGHT_DP = 46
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
