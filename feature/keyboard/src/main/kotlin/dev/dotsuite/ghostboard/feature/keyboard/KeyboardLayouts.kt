package dev.dotsuite.ghostboard.feature.keyboard

import android.view.KeyEvent
import java.security.SecureRandom
import java.util.Random

/** One key. [text] is what it types, which can be more than one character. */
sealed interface Key {
    val weight: Float

    data class Letter(
        val label: String,
        val text: String = label,
        val alts: List<String> = emptyList(),
        override val weight: Float = 1f,
    ) : Key

    data class Special(val keyCode: Int, val label: String, override val weight: Float = 1f) : Key
    data class Shift(override val weight: Float = 1.5f) : Key
    data class Delete(override val weight: Float = 1.5f) : Key
    data class Enter(override val weight: Float = 1.5f) : Key
    data class Space(override val weight: Float = 4f) : Key
    data class Language(override val weight: Float = 1f) : Key
    data class ChooseKeyboard(override val weight: Float = 1f) : Key
    data class Page(val label: String, val page: KeyboardPage, override val weight: Float = 1.5f) : Key
}

enum class KeyboardPage { ENGLISH, ARABIC, SYMBOLS, MORE_SYMBOLS, NUMBERS, DEV }

object KeyboardLayouts {
    private val defaultRandom = SecureRandom()

    private val ENGLISH_ALTS: Map<Char, List<String>> = mapOf(
        'q' to listOf("1"),
        'w' to listOf("2"),
        'e' to listOf("3"),
        'r' to listOf("4"),
        't' to listOf("5"),
        'y' to listOf("6"),
        'u' to listOf("7"),
        'i' to listOf("8"),
        'o' to listOf("9"),
        'p' to listOf("0"),
        'a' to listOf("@"),
        's' to listOf("$"),
        'd' to listOf("-"),
        'f' to listOf("_"),
        'g' to listOf("/"),
        'h' to listOf("\\"),
        'j' to listOf("("),
        'k' to listOf(")"),
        'l' to listOf(":"),
        'z' to listOf("~"),
        'x' to listOf("*"),
        'c' to listOf("#"),
        'v' to listOf("="),
        'b' to listOf("["),
        'n' to listOf("]"),
        'm' to listOf("%"),
    )

    private val ARABIC_ALTS: Map<Char, List<String>> = mapOf(
        'ا' to listOf("أ", "إ", "آ", "ٱ"),
        'ل' to listOf("لا", "لأ", "لإ", "لآ"),
        'ه' to listOf("ة"),
        'ة' to listOf("ه"),
        'ي' to listOf("ى", "ئ"),
        'ى' to listOf("ي", "ئ"),
        'و' to listOf("ؤ"),
        'ت' to listOf("ة"),
        'ك' to listOf("گ"),
    )

    /** The letters page for a language such as `ar`, `ar-EG`, `ar_EG`, or `en_US`. */
    fun pageForLanguage(language: String): KeyboardPage =
        if (language.substringBefore('-').substringBefore('_').equals("ar", ignoreCase = true)) {
            KeyboardPage.ARABIC
        } else {
            KeyboardPage.ENGLISH
        }

    fun rows(
        page: KeyboardPage,
        shifted: Boolean,
        shuffleNumbers: Boolean = false,
        random: Random = defaultRandom,
    ): List<List<Key>> = when (page) {
        KeyboardPage.ENGLISH -> english(shifted)
        KeyboardPage.ARABIC -> arabic()
        KeyboardPage.SYMBOLS -> symbols()
        KeyboardPage.MORE_SYMBOLS -> moreSymbols()
        KeyboardPage.NUMBERS -> numbers(shuffleNumbers, random)
        KeyboardPage.DEV -> dev()
    }

    private fun letters(
        row: String,
        shifted: Boolean = false,
        altsMap: Map<Char, List<String>> = emptyMap(),
    ): List<Key> = row.map { ch ->
        val text = if (shifted) ch.uppercaseChar().toString() else ch.toString()
        Key.Letter(label = text, text = text, alts = altsMap[ch].orEmpty())
    }

    private fun bottomRow(comma: String, commaAlts: List<String>, periodAlts: List<String>): List<Key> = listOf(
        Key.Page("?123", KeyboardPage.SYMBOLS),
        Key.Letter(comma, comma, commaAlts),
        Key.Language(),
        Key.ChooseKeyboard(),
        Key.Space(),
        Key.Letter(".", ".", periodAlts),
        Key.Enter(),
    )

    private fun english(shifted: Boolean): List<List<Key>> = listOf(
        letters("qwertyuiop", shifted, ENGLISH_ALTS),
        letters("asdfghjkl", shifted, ENGLISH_ALTS),
        listOf(Key.Shift()) + letters("zxcvbnm", shifted, ENGLISH_ALTS) + Key.Delete(),
        bottomRow(
            comma = ",",
            commaAlts = listOf(";", ":", "'"),
            periodAlts = listOf("/", ":", "-", "_", ".com"),
        ),
    )

    private fun arabic(): List<List<Key>> = listOf(
        letters("ضصثقفغعهخحج", altsMap = ARABIC_ALTS),
        letters("شسيبلاتنمكط", altsMap = ARABIC_ALTS),
        letters("ذئءؤرىةوزظد", altsMap = ARABIC_ALTS) + Key.Delete(1.2f),
        bottomRow(
            comma = "،",
            commaAlts = listOf(",", "؛", "؟"),
            periodAlts = listOf("؟", "!", ":"),
        ),
    )

    private fun symbols(): List<List<Key>> = listOf(
        letters("1234567890"),
        letters("@#$%&-+()/"),
        listOf<Key>(Key.Page("=\\<", KeyboardPage.MORE_SYMBOLS)) + letters("*\"':;!?") + Key.Delete(),
        symbolsBottomRow(),
    )

    private fun moreSymbols(): List<List<Key>> = listOf(
        letters("~`|•√π÷×¶∆"),
        letters("£¥€¢^°={}\\"),
        listOf<Key>(Key.Page("?123", KeyboardPage.SYMBOLS)) + letters("%©®™✓[]") + Key.Delete(),
        symbolsBottomRow(),
    )

    private fun symbolsBottomRow(): List<Key> = listOf(
        Key.Page("ABC", KeyboardPage.ENGLISH, 1.3f),
        Key.Page("</>", KeyboardPage.DEV, 1.2f),
        Key.Letter("<", "<", weight = 0.9f),
        Key.Space(3.2f),
        Key.Letter(">", ">", weight = 0.9f),
        Key.Letter("_", "_", weight = 0.9f),
        Key.Enter(),
    )

    private fun numbers(shuffle: Boolean, random: Random): List<List<Key>> {
        val digits = mutableListOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
        if (shuffle) {
            for (i in digits.lastIndex downTo 1) {
                val j = random.nextInt(i + 1)
                val tmp = digits[i]
                digits[i] = digits[j]
                digits[j] = tmp
            }
        }
        return listOf(
            digits.subList(0, 3).map { Key.Letter(it) },
            digits.subList(3, 6).map { Key.Letter(it) },
            digits.subList(6, 9).map { Key.Letter(it) },
            listOf(Key.Letter("."), Key.Letter(digits[9]), Key.Delete(1f), Key.Enter(1f)),
        )
    }

    /** Fast terminal / coding page: navigation, Esc/Tab, and common shell/code symbols. */
    private fun dev(): List<List<Key>> = listOf(
        listOf(
            Key.Special(KeyEvent.KEYCODE_ESCAPE, "Esc", 1.2f),
            Key.Special(KeyEvent.KEYCODE_TAB, "Tab", 1.2f),
            Key.Special(KeyEvent.KEYCODE_DPAD_LEFT, "←", 1f),
            Key.Special(KeyEvent.KEYCODE_DPAD_DOWN, "↓", 1f),
            Key.Special(KeyEvent.KEYCODE_DPAD_UP, "↑", 1f),
            Key.Special(KeyEvent.KEYCODE_DPAD_RIGHT, "→", 1f),
            Key.Special(KeyEvent.KEYCODE_MOVE_HOME, "Home", 1.2f),
            Key.Special(KeyEvent.KEYCODE_MOVE_END, "End", 1.2f),
        ),
        letters("|~`/\\-_=$&"),
        letters("()[]{}<>:") + Key.Delete(1.2f),
        listOf(
            Key.Page("ABC", KeyboardPage.ENGLISH, 1.3f),
            Key.Page("?123", KeyboardPage.SYMBOLS, 1.2f),
            Key.Space(3f),
            Key.Letter(";"),
            Key.Letter("'"),
            Key.Letter("\""),
            Key.Enter(),
        ),
    )
}
