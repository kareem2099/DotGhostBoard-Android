package dev.dotsuite.ghostboard.feature.keyboard

import java.util.Random
import org.junit.Assert.assertEquals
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
}
