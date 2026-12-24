package dev.dotsuite.ghostboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.dotsuite.ghostboard.feature.keyboard.GhostKeyboardView
import dev.dotsuite.ghostboard.feature.keyboard.KeyboardActions
import dev.dotsuite.ghostboard.feature.keyboard.KeyboardLanguage
import dev.dotsuite.ghostboard.feature.keyboard.KeyboardLayouts
import dev.dotsuite.ghostboard.feature.keyboard.KeyboardPage
import dev.dotsuite.ghostboard.feature.keyboard.PanelImage
import dev.dotsuite.ghostboard.feature.keyboard.StripClip
import dev.dotsuite.ghostboard.feature.keyboard.StripState
import dev.dotsuite.ghostboard.feature.keyboard.VaultEntry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exercises the keyboard's view directly. The service itself needs the keyboard to be chosen
 * in Android settings, which a test shouldn't change on someone's phone.
 */
@RunWith(AndroidJUnit4::class)
class KeyboardViewTest {
    private val context = ApplicationProvider.getApplicationContext<GhostApplication>()
    private val events = mutableListOf<String>()
    private val actions = object : KeyboardActions {
        override fun onText(text: String) { events += "text:$text" }
        override fun onDelete() { events += "delete" }
        override fun onEnter() { events += "enter" }
        override fun onLanguage() { events += "language" }
        override fun onChooseKeyboard() { events += "choose" }
        override fun onClip(id: String) { events += "clip:$id" }
        override fun onVault() { events += "vault" }
        override fun onVaultEntry(id: String) { events += "entry:$id" }
        override fun onVaultClose() { events += "close" }
        override fun onUnlock() { events += "unlock" }
        override fun onSavePassword() { events += "save_password" }
        override fun onOfferSave() { events += "offer_save" }
        override fun onOfferNotNow() { events += "offer_not_now" }
        override fun onOfferNever() { events += "offer_never" }
        override fun onGeneratePassword() { events += "generate_password" }
        override fun onCursorMove(delta: Int) { events += "cursor:$delta" }
        override fun onDeleteWord() { events += "delete_word" }
        override fun onSpecialKey(keyCode: Int) { events += "special:$keyCode" }
        override fun onImages() { events += "images" }
        override fun onImagesClose() { events += "images_close" }
        override fun onImage(id: String) { events += "image:$id" }
        override fun onImagePinned(id: String, pinned: Boolean) { events += "pin:$id:$pinned" }
        override fun onImageDelete(id: String) { events += "delete_image:$id" }
    }

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    private fun View.click(tag: String) = assertTrue("No view tagged $tag", checkNotNull(findViewWithTag<View>(tag)).performClick())

    @Test
    fun englishKeysTypeAndShiftAppliesOnce() = onMain {
        val view = GhostKeyboardView(context, actions)
        view.click("key_a")
        view.click("key_shift")
        view.click("key_A")
        view.click("key_a")
        view.click("key_space")
        view.click("key_delete")
        view.click("key_enter")
        assertEquals(listOf("text:a", "text:A", "text:a", "text: ", "delete", "enter"), events)
    }

    @Test
    fun languageTagsPickTheRightLetters() {
        listOf("ar", "ar-EG", "ar_EG", "AR").forEach { assertEquals(it, KeyboardPage.ARABIC, KeyboardLayouts.pageForLanguage(it)) }
        listOf("en", "en-US", "en_US", "", "es", "arn").forEach { assertEquals(it, KeyboardPage.ENGLISH, KeyboardLayouts.pageForLanguage(it)) }
    }

    @Test
    fun holdingSpaceAsksForAnotherKeyboardRatherThanLeaving() = onMain {
        val view = GhostKeyboardView(context, actions)
        assertNull("The globe key is gone", view.findViewWithTag<View>("key_choose"))
        assertTrue(checkNotNull(view.findViewWithTag<View>("key_space")).performLongClick())
        view.click("key_language")
        assertEquals(listOf("choose", "language"), events)
    }

    @Test
    fun shiftLocksOnSecondTap() = onMain {
        val view = GhostKeyboardView(context, actions)
        view.click("key_shift")
        view.click("key_shift")
        view.click("key_A")
        view.click("key_B")
        view.click("key_shift")
        view.click("key_c")
        assertEquals(listOf("text:A", "text:B", "text:c"), events)
    }

    @Test
    fun arabicAndSymbolPagesTypeAndReturnToTheirLanguage() = onMain {
        val view = GhostKeyboardView(context, actions)
        view.showPage(KeyboardPage.ARABIC)
        view.click("key_ض")
        view.click("key_page_SYMBOLS")
        view.click("key_1")
        view.click("key_@")
        view.click("key_page_ENGLISH")
        assertEquals(KeyboardPage.ARABIC, view.page)
        view.click("key_ش")
        assertEquals(listOf("text:ض", "text:1", "text:@", "text:ش"), events)
    }

    @Test
    fun everyPageHasAKeyInEachRowAndCanDelete() = onMain {
        val view = GhostKeyboardView(context, actions)
        KeyboardPage.entries.forEach { page ->
            view.showPage(page)
            assertTrue("$page", view.findViewWithTag<View>("key_delete") != null)
            assertTrue("$page", view.findViewWithTag<View>("key_enter") != null)
        }
    }

    @Test
    fun tapjackingProtectionAndStealthModeAreEnforced() = onMain {
        val view = GhostKeyboardView(context, actions)
        assertTrue(view.filterTouchesWhenObscured)
        assertTrue(checkNotNull(view.findViewWithTag<View>("key_a")).filterTouchesWhenObscured)
        view.setStealthMode(true)
        assertTrue(view.stealthMode)
        view.setStealthMode(false)
        assertFalse(view.stealthMode)
    }

    /** A keyboard laid out at phone width, so touches can be sent to real key positions. */
    private fun laidOutKeyboard(): GhostKeyboardView = GhostKeyboardView(context, actions).apply {
        measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        layout(0, 0, measuredWidth, measuredHeight)
    }

    private fun View.key(tag: String): View = checkNotNull(findViewWithTag<View>(tag)) { "No view tagged $tag" }

    /** The key grid, which handles every touch on the keys. */
    private fun View.grid(): View = (key("key_q").parent as View).parent as View

    /** Where a key's centre is, in the grid's coordinates. */
    private fun View.centreOf(tag: String): Pair<Float, Float> {
        val key = key(tag)
        val row = key.parent as View
        return (row.left + key.left + key.width / 2f) to (row.top + key.top + key.height / 2f)
    }

    /** A touch event; each point is (pointer id, x, y). */
    private fun touch(action: Int, vararg points: Triple<Int, Float, Float>, flags: Int = 0): MotionEvent {
        val properties = points.map { point ->
            MotionEvent.PointerProperties().apply {
                id = point.first
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }.toTypedArray()
        val coords = points.map { point ->
            MotionEvent.PointerCoords().apply {
                x = point.second
                y = point.third
                pressure = 1f
                size = 1f
            }
        }.toTypedArray()
        val now = SystemClock.uptimeMillis()
        return MotionEvent.obtain(now, now, action, points.size, properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, flags)
    }

    private fun pointerAction(action: Int, index: Int) = action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    private fun View.tap(x: Float, y: Float) {
        dispatchTouchEvent(touch(MotionEvent.ACTION_DOWN, Triple(0, x, y)))
        dispatchTouchEvent(touch(MotionEvent.ACTION_UP, Triple(0, x, y)))
    }

    @Test
    fun rollingTapsTypeInTheOrderTheyWerePressed() = onMain {
        val view = laidOutKeyboard()
        val grid = view.grid()
        val (qx, qy) = view.centreOf("key_q")
        val (wx, wy) = view.centreOf("key_w")
        val (ex, ey) = view.centreOf("key_e")
        val q = Triple(0, qx, qy)
        val w = Triple(1, wx, wy)
        val e = Triple(2, ex, ey)
        // w comes down before q lifts, and e before w lifts: how a fast typist actually types.
        grid.dispatchTouchEvent(touch(MotionEvent.ACTION_DOWN, q))
        grid.dispatchTouchEvent(touch(pointerAction(MotionEvent.ACTION_POINTER_DOWN, 1), q, w))
        assertEquals(listOf("text:q"), events)
        grid.dispatchTouchEvent(touch(pointerAction(MotionEvent.ACTION_POINTER_DOWN, 2), q, w, e))
        grid.dispatchTouchEvent(touch(pointerAction(MotionEvent.ACTION_POINTER_UP, 0), q, w, e))
        grid.dispatchTouchEvent(touch(pointerAction(MotionEvent.ACTION_POINTER_UP, 0), w, e))
        grid.dispatchTouchEvent(touch(MotionEvent.ACTION_UP, e))
        assertEquals(listOf("text:q", "text:w", "text:e"), events)
    }

    @Test
    fun tapsBetweenKeysAndSmallSlidesStillType() = onMain {
        val view = laidOutKeyboard()
        val grid = view.grid()
        val q = view.key("key_q")
        val w = view.key("key_w")
        val row = q.parent as View
        val (_, y) = view.centreOf("key_q")
        // Just short of w, in the gap that used to swallow the tap.
        grid.tap(row.left + w.left - 1f, y)
        // Just past q, in the same gap.
        grid.tap(row.left + q.right + 1f, y)
        // A finger that slides a little before lifting still types its key.
        val (ax, ay) = view.centreOf("key_a")
        grid.dispatchTouchEvent(touch(MotionEvent.ACTION_DOWN, Triple(0, ax, ay)))
        grid.dispatchTouchEvent(touch(MotionEvent.ACTION_MOVE, Triple(0, ax + 30f, ay + 10f)))
        grid.dispatchTouchEvent(touch(MotionEvent.ACTION_UP, Triple(0, ax + 30f, ay + 10f)))
        assertEquals(listOf("text:w", "text:q", "text:a"), events)
    }

    @Test
    fun spacebarDragMovesTheCursorAndDeleteTapDeletes() = onMain {
        val view = laidOutKeyboard()
        val grid = view.grid()
        val (sx, sy) = view.centreOf("key_space")
        grid.dispatchTouchEvent(touch(MotionEvent.ACTION_DOWN, Triple(0, sx, sy)))
        grid.dispatchTouchEvent(touch(MotionEvent.ACTION_MOVE, Triple(0, sx + 200f, sy)))
        grid.dispatchTouchEvent(touch(MotionEvent.ACTION_MOVE, Triple(0, sx + 400f, sy)))
        grid.dispatchTouchEvent(touch(MotionEvent.ACTION_UP, Triple(0, sx + 400f, sy)))
        assertTrue(events.isNotEmpty())
        assertTrue("Dragging must not type a space: $events", events.all { it.startsWith("cursor:") })
        events.clear()
        val (dx, dy) = view.centreOf("key_delete")
        grid.tap(dx, dy)
        grid.tap(sx, sy)
        assertEquals(listOf("delete", "text: "), events)
    }

    @Test
    fun obscuredTouchesOnTheKeysAreIgnored() = onMain {
        val view = laidOutKeyboard()
        val grid = view.grid()
        val (x, y) = view.centreOf("key_a")
        val point = Triple(0, x, y)
        grid.dispatchTouchEvent(touch(MotionEvent.ACTION_DOWN, point, flags = MotionEvent.FLAG_WINDOW_IS_OBSCURED))
        grid.dispatchTouchEvent(touch(MotionEvent.ACTION_UP, point, flags = MotionEvent.FLAG_WINDOW_IS_OBSCURED))
        assertTrue(events.isEmpty())
    }

    @Test
    fun shiftUpdatesEnglishKeysInPlaceWithoutRecreatingViews() = onMain {
        val view = GhostKeyboardView(context, actions)
        val lowerA = checkNotNull(view.findViewWithTag<View>("key_a"))
        view.click("key_shift")
        val upperA = checkNotNull(view.findViewWithTag<View>("key_A"))
        assertTrue("Expected in-place update without recreating TextView", lowerA === upperA)
        view.click("key_A")
        val afterA = checkNotNull(view.findViewWithTag<View>("key_a"))
        assertTrue("Expected single-shift reset in place", lowerA === afterA)
        assertEquals(listOf("text:A"), events)
    }

    @Test
    fun devPageAndGenerateChipAndVaultConfirmBadgesWork() = onMain {
        val view = GhostKeyboardView(context, actions)
        view.showPage(KeyboardPage.DEV)
        view.click("key_special_Tab")
        view.click("key_|")
        view.showStrip(StripState.Ready(locked = false, clips = emptyList(), canSavePassword = false, canGeneratePassword = true))
        view.click("generate_password")
        view.showVault(
            "",
            listOf(
                VaultEntry("1", "GitHub", isAppMatch = true, awaitingConfirm = false),
                VaultEntry("2", "Bank", isAppMatch = false, awaitingConfirm = true),
            ),
        )
        val texts = allText(view)
        assertTrue(texts.any { "★" in it && "GitHub" in it })
        assertTrue(texts.any { "⚠" in it && "Bank" in it })
        assertTrue(events.any { it.startsWith("special:") })
        assertTrue("text:|" in events)
        assertTrue("generate_password" in events)
    }

    @Test
    fun offerNeverShowsTheSecretAndButtonsAnswerIt() = onMain {
        val view = GhostKeyboardView(context, actions)
        view.showStrip(StripState.Offer("Chrome", canNever = true))
        assertFalse(allText(view).any { "hunter2" in it })
        assertTrue(allText(view).any { "Chrome" in it })
        view.click("offer_save")
        view.click("offer_not_now")
        view.click("offer_never")
        assertEquals(listOf("offer_save", "offer_not_now", "offer_never"), events)
    }

    @Test
    fun copiedOfferHasNoNeverButton() = onMain {
        val view = GhostKeyboardView(context, actions)
        view.showStrip(StripState.Offer("the clipboard", canNever = false))
        assertNull(view.findViewWithTag<View>("offer_never"))
    }

    @Test
    fun lockedStripHidesClipsAndAsksToUnlock() = onMain {
        val view = GhostKeyboardView(context, actions)
        view.showStrip(StripState.Ready(locked = true, clips = listOf(StripClip("1", "private text")), canSavePassword = false))
        assertFalse(allText(view).any { "private text" in it })
        view.click("unlock")
        assertEquals(listOf("unlock"), events)
    }

    @Test
    fun unlockedStripPastesClipsAndOpensVault() = onMain {
        val view = GhostKeyboardView(context, actions)
        view.showStrip(StripState.Ready(locked = false, clips = listOf(StripClip("7", "some text")), canSavePassword = true))
        view.click("clip")
        view.click("vault")
        view.click("save_password")
        assertEquals(listOf("clip:7", "vault", "save_password"), events)
    }

    @Test
    fun vaultPanelListsTitlesOnlyAndPicksAnEntry() = onMain {
        val view = GhostKeyboardView(context, actions)
        view.showVault("mai", listOf(VaultEntry("9", "Mail")))
        assertTrue(allText(view).any { "Mail" in it })
        view.click("vault_entry")
        view.click("vault_close")
        assertEquals(listOf("entry:9", "close"), events)
    }

    /** With `-e dgbShots true`, saves images of the keyboard for design review. */
    @Test
    fun designShots() {
        val arguments: Bundle = InstrumentationRegistry.getArguments()
        if (arguments.getString("dgbShots") != "true") return
        onMain {
            val view = GhostKeyboardView(context, actions)
            view.showStrip(
                StripState.Ready(false, listOf(StripClip("1", "https://example.com/docs"), StripClip("2", "ssh user@192.168.1.10")), false),
            )
            shot(view, "k1_english")
            view.showPage(KeyboardPage.ARABIC)
            shot(view, "k2_arabic")
            view.showPage(KeyboardPage.SYMBOLS)
            view.showStrip(StripState.Offer("Chrome", true))
            shot(view, "k3_symbols_offer")
            view.showPage(KeyboardPage.ENGLISH)
            view.showVault("mai", listOf(VaultEntry("1", "Mail account"), VaultEntry("2", "Main server")))
            shot(view, "k4_vault")

            val languages = GhostKeyboardView(context, actions)
            languages.setLanguages(KeyboardLanguage.entries)
            languages.showStrip(
                StripState.Ready(false, listOf(StripClip("1", "Meeting at 10:30")), false, canShowImages = true),
            )
            languages.showPage(KeyboardPage.RUSSIAN)
            shot(languages, "k5_russian")
            languages.showPage(KeyboardPage.FRENCH)
            shot(languages, "k6_french")
            languages.showPage(KeyboardPage.GERMAN)
            shot(languages, "k7_german")

            val gallery = GhostKeyboardView(context, actions)
            gallery.showStrip(StripState.Ready(false, emptyList(), false, canShowImages = true))
            gallery.click("images")
            val colors = listOf(0xFF1E88E5, 0xFF43A047, 0xFFFB8C00, 0xFF8E24AA, 0xFF00ACC1, 0xFFE53935, 0xFF3949AB, 0xFF7CB342)
            gallery.showImages(
                colors.mapIndexed { index, color -> PanelImage("$index", sampleThumbnail(color.toInt(), index), pinned = index == 0) },
                savingOn = true,
            )
            shot(gallery, "k8_images")
        }
    }

    /** A made-up picture for the screenshots: a sky, a hill and a sun or a moon. */
    private fun sampleThumbnail(sky: Int, seed: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(256, 192, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(sky)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = if (seed % 2 == 0) 0xFFFFEB3B.toInt() else 0xFFF5F5F5.toInt()
        canvas.drawCircle(70f + seed * 18f, 60f, 26f, paint)
        paint.color = 0x99000000.toInt()
        canvas.drawOval(-60f, 120f + seed * 4f, 320f, 320f, paint)
        return bitmap
    }

    private fun shot(view: View, name: String) {
        val width = context.resources.displayMetrics.widthPixels
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val bitmap = Bitmap.createBitmap(view.measuredWidth, view.measuredHeight, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val directory = checkNotNull(context.getExternalFilesDir("shots"))
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun allText(view: View): List<String> = when (view) {
        is TextView -> listOf(view.text.toString())
        is ViewGroup -> (0 until view.childCount).flatMap { allText(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun imagesPanelTakesTheKeysPlaceAndInsertsTheTappedImage() = onMain {
        val view = GhostKeyboardView(context, actions)
        view.showStrip(StripState.Ready(locked = false, clips = emptyList(), canSavePassword = false, canShowImages = true))
        view.click("images")
        val thumbnail = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
        view.showImages(listOf(PanelImage("a", thumbnail, pinned = true), PanelImage("b", null, pinned = false)), savingOn = true)
        assertTrue(view.imagesShown)
        assertNull("The keys are hidden", view.findViewWithTag<View>("key_space")?.takeIf { it.isShown })
        view.click("image_b")
        view.click("images_close")
        view.hideImages()
        assertFalse(view.imagesShown)
        assertEquals(listOf("images", "image:b", "images_close"), events)
    }

    @Test
    fun noImagesChipWhereImagesDontBelong() = onMain {
        val view = GhostKeyboardView(context, actions)
        view.showStrip(StripState.Ready(locked = false, clips = emptyList(), canSavePassword = false, canShowImages = false))
        assertNull(view.findViewWithTag<View>("images"))
        view.showStrip(StripState.Ready(locked = true, clips = emptyList(), canSavePassword = false, canShowImages = true))
        assertNull(view.findViewWithTag<View>("images"))
    }
}
