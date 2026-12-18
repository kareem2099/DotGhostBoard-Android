package dev.dotsuite.ghostboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.dotsuite.ghostboard.feature.keyboard.GhostKeyboardView
import dev.dotsuite.ghostboard.feature.keyboard.KeyboardActions
import dev.dotsuite.ghostboard.feature.keyboard.KeyboardLayouts
import dev.dotsuite.ghostboard.feature.keyboard.KeyboardPage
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
        listOf("en", "en-US", "en_US", "", "fr", "arn").forEach { assertEquals(it, KeyboardPage.ENGLISH, KeyboardLayouts.pageForLanguage(it)) }
    }

    @Test
    fun globeKeyAsksRatherThanLeaving() = onMain {
        val view = GhostKeyboardView(context, actions)
        view.click("key_choose")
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
        }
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
}
