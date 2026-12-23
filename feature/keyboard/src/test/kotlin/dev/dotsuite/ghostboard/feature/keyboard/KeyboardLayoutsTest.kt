package dev.dotsuite.ghostboard.feature.keyboard

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutsTest {
    @Test
    fun arabicLayoutProvidesEssentialHamzaAndLamAlifAlternates() {
        val keys = KeyboardLayouts.rows(KeyboardPage.ARABIC, shifted = false).flatten().filterIsInstance<Key.Letter>()
        val alif = keys.first { it.text == "ا" }
        assertTrue(alif.alts.containsAll(listOf("أ", "إ", "آ")))
        val lam = keys.first { it.text == "ل" }
        assertTrue("لا" in lam.alts)
    }

    @Test
    fun englishTopRowProvidesDigitsAsLongPressAlternates() {
        val topRow = KeyboardLayouts.rows(KeyboardPage.ENGLISH, shifted = false).first().filterIsInstance<Key.Letter>()
        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"), topRow.map { it.alts.first() })
    }

    @Test
    fun numbersPageShufflesAllTenDigitsWhenRequested() {
        val normal = KeyboardLayouts.rows(KeyboardPage.NUMBERS, shifted = false, shuffleNumbers = false)
            .flatten()
            .filterIsInstance<Key.Letter>()
            .map { it.text }
            .filter { it.length == 1 && it[0].isDigit() }
        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"), normal)

        val shuffled = KeyboardLayouts.rows(KeyboardPage.NUMBERS, shifted = false, shuffleNumbers = true, random = Random(42))
            .flatten()
            .filterIsInstance<Key.Letter>()
            .map { it.text }
            .filter { it.length == 1 && it[0].isDigit() }
        assertEquals(normal.toSet(), shuffled.toSet())
        assertEquals(10, shuffled.size)
        assertNotEquals(normal, shuffled)
    }

    @Test
    fun devPageContainsNavigationAndShellSymbolsAndReturnKeys() {
        val allKeys = KeyboardLayouts.rows(KeyboardPage.DEV, shifted = false).flatten()
        val specials = allKeys.filterIsInstance<Key.Special>().map { it.label }.toSet()
        assertTrue(specials.containsAll(listOf("Esc", "Tab", "←", "→", "↑", "↓")))
        val letters = allKeys.filterIsInstance<Key.Letter>().map { it.text }.toSet()
        assertTrue(letters.containsAll(listOf("|", "~", "/", "\\", "-", "_", "$", "{", "}", "[", "]")))
        assertTrue(allKeys.any { it is Key.Delete })
        assertTrue(allKeys.any { it is Key.Enter })
        assertTrue(allKeys.any { it is Key.Page && it.page == KeyboardPage.ENGLISH })
    }

    @Test
    fun everyPageHasDeleteAndEnter() {
        KeyboardPage.entries.forEach { page ->
            val flat = KeyboardLayouts.rows(page, shifted = false).flatten()
            assertTrue("Missing Delete on $page", flat.any { it is Key.Delete })
            assertTrue("Missing Enter on $page", flat.any { it is Key.Enter })
        }
    }

    private fun letters(page: KeyboardPage, shifted: Boolean = false) =
        KeyboardLayouts.rows(page, shifted).flatten().filterIsInstance<Key.Letter>()

    @Test
    fun russianHasAllThirtyThreeLetters() {
        val keys = letters(KeyboardPage.RUSSIAN)
        val typed = (keys.map { it.text } + keys.flatMap { it.alts }).filter { it.length == 1 && it[0].isLetter() }.toSet()
        assertEquals("абвгдеёжзийклмнопрстуфхцчшщъыьэюя".map { it.toString() }.toSet(), typed)
        assertEquals("йцукенгшщзх", KeyboardLayouts.rows(KeyboardPage.RUSSIAN, false).first().joinToString("") { (it as Key.Letter).text })
    }

    @Test
    fun frenchIsAzertyWithAccentsOnTheirLetters() {
        val keys = letters(KeyboardPage.FRENCH)
        assertEquals("azertyuiop", keys.take(10).joinToString("") { it.text })
        assertTrue(keys.first { it.text == "e" }.alts.containsAll(listOf("é", "è", "ê", "ë")))
        assertTrue("ç" in keys.first { it.text == "c" }.alts)
        assertTrue("à" in keys.first { it.text == "a" }.alts)
    }

    @Test
    fun germanIsQwertzWithUmlauts() {
        val keys = letters(KeyboardPage.GERMAN)
        assertEquals("qwertzuiopü", keys.take(11).joinToString("") { it.text })
        assertTrue(keys.map { it.text }.containsAll(listOf("ä", "ö", "ü", "y")))
        assertTrue("ß" in keys.first { it.text == "s" }.alts)
    }

    @Test
    fun shiftCapitalisesEveryLanguageWithCase() {
        assertTrue(letters(KeyboardPage.RUSSIAN, shifted = true).any { it.text == "Й" })
        assertTrue(letters(KeyboardPage.FRENCH, shifted = true).any { it.text == "A" })
        assertTrue(letters(KeyboardPage.GERMAN, shifted = true).any { it.text == "Ü" })
    }

    @Test
    fun noGlobeKeyAndTheLanguageKeyOnlyWithMoreThanOneLanguage() {
        listOf(KeyboardPage.ENGLISH, KeyboardPage.ARABIC, KeyboardPage.RUSSIAN, KeyboardPage.FRENCH, KeyboardPage.GERMAN).forEach { page ->
            val withKey = KeyboardLayouts.rows(page, false).last()
            val withoutKey = KeyboardLayouts.rows(page, false, languageKey = false).last()
            assertTrue("$page", withKey.any { it is Key.Language })
            assertFalse("$page", withoutKey.any { it is Key.Language })
            // The spacebar takes the room the removed keys left.
            assertEquals("$page", withKey.sumOf { it.weight.toDouble() }, withoutKey.sumOf { it.weight.toDouble() }, 0.001)
        }
    }

    @Test
    fun languageKeyCyclesThroughTheChosenLanguagesInOrder() {
        val chosen = KeyboardLanguage.parse(listOf("de", "en", "ru", "xx"))
        assertEquals(listOf(KeyboardLanguage.ENGLISH, KeyboardLanguage.RUSSIAN, KeyboardLanguage.GERMAN), chosen)
        assertEquals(KeyboardLanguage.RUSSIAN, KeyboardLanguage.next(chosen, KeyboardPage.ENGLISH))
        assertEquals(KeyboardLanguage.GERMAN, KeyboardLanguage.next(chosen, KeyboardPage.RUSSIAN))
        assertEquals(KeyboardLanguage.ENGLISH, KeyboardLanguage.next(chosen, KeyboardPage.GERMAN))
        // From a page that isn't one of them, such as symbols or a language just turned off.
        assertEquals(KeyboardLanguage.ENGLISH, KeyboardLanguage.next(chosen, KeyboardPage.ARABIC))
        assertEquals(KeyboardLanguage.DEFAULT, KeyboardLanguage.parse(emptyList()))
        assertEquals(KeyboardLanguage.ENGLISH, KeyboardLanguage.next(listOf(KeyboardLanguage.ENGLISH), KeyboardPage.ENGLISH))
    }

    @Test
    fun phoneLanguagesPickTheirLetters() {
        assertEquals(KeyboardPage.ARABIC, KeyboardLayouts.pageForLanguage("ar_EG"))
        assertEquals(KeyboardPage.RUSSIAN, KeyboardLayouts.pageForLanguage("ru-RU"))
        assertEquals(KeyboardPage.FRENCH, KeyboardLayouts.pageForLanguage("fr"))
        assertEquals(KeyboardPage.GERMAN, KeyboardLayouts.pageForLanguage("DE_at"))
        listOf("en", "", "arn", "es").forEach { assertEquals(it, KeyboardPage.ENGLISH, KeyboardLayouts.pageForLanguage(it)) }
    }
}
