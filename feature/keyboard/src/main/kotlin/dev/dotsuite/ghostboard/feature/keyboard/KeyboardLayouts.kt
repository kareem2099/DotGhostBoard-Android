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
    data class Page(val label: String, val page: KeyboardPage, override val weight: Float = 1.5f) : Key
}

enum class KeyboardPage { ENGLISH, ARABIC, RUSSIAN, FRENCH, GERMAN, SYMBOLS, MORE_SYMBOLS, NUMBERS, DEV }

/**
 * A language the keyboard can type. [code] is what the app's settings store, [keyLabel] is shown
 * on the language key when this language comes next, and [hasCase] says whether Shift applies.
 */
enum class KeyboardLanguage(
    val code: String,
    val page: KeyboardPage,
    val spaceLabel: String,
    val keyLabel: String,
    val hasCase: Boolean,
) {
    ENGLISH("en", KeyboardPage.ENGLISH, "English", "EN", hasCase = true),
    ARABIC("ar", KeyboardPage.ARABIC, "عربي", "ع", hasCase = false),
    RUSSIAN("ru", KeyboardPage.RUSSIAN, "Русский", "RU", hasCase = true),
    FRENCH("fr", KeyboardPage.FRENCH, "Français", "FR", hasCase = true),
    GERMAN("de", KeyboardPage.GERMAN, "Deutsch", "DE", hasCase = true),
    ;

    companion object {
        val DEFAULT = listOf(ENGLISH, ARABIC)

        fun of(page: KeyboardPage): KeyboardLanguage? = entries.firstOrNull { it.page == page }

        /** Known codes in the keyboard's own order, without repeats; the default if none are known. */
        fun parse(codes: Collection<String>): List<KeyboardLanguage> =
            entries.filter { it.code in codes }.ifEmpty { DEFAULT }

        /** The language after [current] in [enabled], wrapping round; the first if [current] isn't one. */
        fun next(enabled: List<KeyboardLanguage>, current: KeyboardPage): KeyboardLanguage {
            val languages = enabled.ifEmpty { DEFAULT }
            val index = languages.indexOfFirst { it.page == current }
            return languages[(index + 1) % languages.size]
        }
    }
}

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

    private val RUSSIAN_ALTS: Map<Char, List<String>> = mapOf(
        'й' to listOf("1"),
        'ц' to listOf("2"),
        'у' to listOf("3"),
        'к' to listOf("4"),
        'е' to listOf("ё", "5"),
        'н' to listOf("6"),
        'г' to listOf("7"),
        'ш' to listOf("8"),
        'щ' to listOf("9"),
        'з' to listOf("0"),
        'ь' to listOf("ъ"),
    )

    private val FRENCH_ALTS: Map<Char, List<String>> = mapOf(
        'a' to listOf("à", "â", "æ", "1"),
        'z' to listOf("2"),
        'e' to listOf("é", "è", "ê", "ë", "3"),
        'r' to listOf("4"),
        't' to listOf("5"),
        'y' to listOf("ÿ", "6"),
        'u' to listOf("ù", "û", "ü", "7"),
        'i' to listOf("î", "ï", "8"),
        'o' to listOf("ô", "œ", "9"),
        'p' to listOf("0"),
        'c' to listOf("ç"),
    )

    private val GERMAN_ALTS: Map<Char, List<String>> = mapOf(
        'q' to listOf("1"),
        'w' to listOf("2"),
        'e' to listOf("€", "3"),
        'r' to listOf("4"),
        't' to listOf("5"),
        'z' to listOf("6"),
        'u' to listOf("7"),
        'i' to listOf("8"),
        'o' to listOf("9"),
        'p' to listOf("0"),
        's' to listOf("ß"),
    )

    /** The letters page for a language such as `ar`, `ar-EG`, `fr_FR`, or `en_US`; English if unknown. */
    fun pageForLanguage(language: String): KeyboardPage {
        val code = language.substringBefore('-').substringBefore('_')
        return KeyboardLanguage.entries.firstOrNull { it.code.equals(code, ignoreCase = true) }?.page
            ?: KeyboardPage.ENGLISH
    }

    fun rows(
        page: KeyboardPage,
        shifted: Boolean,
        shuffleNumbers: Boolean = false,
        random: Random = defaultRandom,
        languageKey: Boolean = true,
    ): List<List<Key>> = when (page) {
        KeyboardPage.ENGLISH -> english(shifted, languageKey)
        KeyboardPage.ARABIC -> arabic(languageKey)
        KeyboardPage.RUSSIAN -> russian(shifted, languageKey)
        KeyboardPage.FRENCH -> french(shifted, languageKey)
        KeyboardPage.GERMAN -> german(shifted, languageKey)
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

    /**
     * No globe key here: it sat next to the spacebar and was hit by mistake. Holding the spacebar
     * opens Android's keyboard menu instead. With one language there's no language key either.
     */
    private fun bottomRow(
        languageKey: Boolean,
        comma: String = ",",
        commaAlts: List<String> = listOf(";", ":", "'"),
        periodAlts: List<String> = listOf("/", ":", "-", "_", ".com"),
    ): List<Key> = listOfNotNull(
        Key.Page("?123", KeyboardPage.SYMBOLS),
        Key.Letter(comma, comma, commaAlts),
        if (languageKey) Key.Language() else null,
        Key.Space(if (languageKey) 5f else 6f),
        Key.Letter(".", ".", periodAlts),
        Key.Enter(),
    )

    private fun english(shifted: Boolean, languageKey: Boolean): List<List<Key>> = listOf(
        letters("qwertyuiop", shifted, ENGLISH_ALTS),
        letters("asdfghjkl", shifted, ENGLISH_ALTS),
        listOf(Key.Shift()) + letters("zxcvbnm", shifted, ENGLISH_ALTS) + Key.Delete(),
        bottomRow(languageKey),
    )

    private fun arabic(languageKey: Boolean): List<List<Key>> = listOf(
        letters("ضصثقفغعهخحج", altsMap = ARABIC_ALTS),
        letters("شسيبلاتنمكط", altsMap = ARABIC_ALTS),
        letters("ذئءؤرىةوزظد", altsMap = ARABIC_ALTS) + Key.Delete(1.2f),
        bottomRow(
            languageKey,
            comma = "،",
            commaAlts = listOf(",", "؛", "؟"),
            periodAlts = listOf("؟", "!", ":"),
        ),
    )

    /** ЙЦУКЕН. Ё is on Е and Ъ on Ь, held down. */
    private fun russian(shifted: Boolean, languageKey: Boolean): List<List<Key>> = listOf(
        letters("йцукенгшщзх", shifted, RUSSIAN_ALTS),
        letters("фывапролджэ", shifted, RUSSIAN_ALTS),
        listOf(Key.Shift(1f)) + letters("ячсмитьбю", shifted, RUSSIAN_ALTS) + Key.Delete(1f),
        bottomRow(languageKey, periodAlts = listOf("!", "?", ":", "-", "…")),
    )

    /** AZERTY. Accented letters are on their base letter, held down. */
    private fun french(shifted: Boolean, languageKey: Boolean): List<List<Key>> = listOf(
        letters("azertyuiop", shifted, FRENCH_ALTS),
        letters("qsdfghjklm", shifted, FRENCH_ALTS),
        listOf(Key.Shift()) + letters("wxcvbn", shifted, FRENCH_ALTS) + Key.Letter("'", "'", listOf("’", "«", "»")) +
            Key.Delete(),
        bottomRow(languageKey, periodAlts = listOf("!", "?", ":", "-", "…", "«", "»")),
    )

    /** QWERTZ with Ü, Ö and Ä on their own keys. ß is on S, held down. */
    private fun german(shifted: Boolean, languageKey: Boolean): List<List<Key>> = listOf(
        letters("qwertzuiopü", shifted, GERMAN_ALTS),
        letters("asdfghjklöä", shifted, GERMAN_ALTS),
        listOf(Key.Shift()) + letters("yxcvbnm", shifted, GERMAN_ALTS) + Key.Delete(),
        bottomRow(languageKey, periodAlts = listOf("!", "?", ":", "-", "…", "„", "“")),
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
