package dev.dotsuite.ghostboard.core.clipboard

import kotlin.math.log2
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Port of the desktop's `detect_tags` in `core/security/auto_tagger.py`. */
object AutoTagger {
    private val URL = Regex("""(?i)https?://[^\s"'<>]{3,}|ftp://[^\s"'<>]{3,}""")
    private val EMAIL = unicodeRegex("""\b[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}\b""")
    private val IPV4 = unicodeRegex("""\b(?:(?:25[0-5]|2[0-4]\d|[01]?\d\d?)\.){3}(?:25[0-5]|2[0-4]\d|[01]?\d\d?)\b""")
    private val IPV6 = unicodeRegex("""\b(?:[0-9a-fA-F]{1,4}:){2,7}[0-9a-fA-F]{1,4}\b""")
    private val PATH = Regex("""(?:/[a-zA-Z0-9_.~\-]+){2,}|[A-Za-z]:\\(?:[^\\/:*?"<>|\r\n]+\\?)+""")
    private val HEX_HASH = unicodeRegex("""\b[0-9a-fA-F]{32,64}\b""")
    private val SECRET_PATTERNS = listOf(
        Regex("""ghp_[A-Za-z0-9]{36,}"""),
        Regex("""ghs_[A-Za-z0-9]{36,}"""),
        Regex("""github_pat_[A-Za-z0-9_]{82,}"""),
        Regex("""AKIA[0-9A-Z]{16}"""),
        Regex("""sk-[A-Za-z0-9]{32,}"""),
        Regex("""xox[baprs]-[A-Za-z0-9\-]{10,}"""),
        Regex("""eyJ[A-Za-z0-9\-_]{10,}\.[A-Za-z0-9\-_]{10,}"""),
        Regex("""-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----"""),
    )
    private val CODE_KEYWORDS = unicodeRegex(
        """\b(?:def |class |import |from |function |const |let |var |return |if |else |for |while |printf|cout|System\.out|#include|public static|async |await |lambda |->|=>)\b""",
    )
    private val CODE_BRACKETS = Regex("""[\{\}\[\];]{3,}""")
    private val json = Json

    fun detect(content: String): List<String> {
        if (content.isEmpty()) return emptyList()
        val text = content.trim()
        val tags = LinkedHashSet<String>()
        if (URL.containsMatchIn(text)) tags += "#link"
        if (EMAIL.containsMatchIn(text)) tags += "#email"
        if (IPV4.containsMatchIn(text) || IPV6.containsMatchIn(text)) tags += "#ip"
        if (PATH.containsMatchIn(text) && "#link" !in tags) tags += "#path"
        if (HEX_HASH.containsMatchIn(text)) tags += "#hash"
        if (looksSecret(text)) tags += "#secret"
        if ((text.startsWith("{") || text.startsWith("[")) && isJson(text)) tags += "#json"
        if ("\n" in text && text.length > 40 && (CODE_KEYWORDS.containsMatchIn(text) || CODE_BRACKETS.containsMatchIn(text))) {
            tags += "#code"
        }
        return tags.toList()
    }

    private fun looksSecret(text: String): Boolean {
        if (SECRET_PATTERNS.any { it.containsMatchIn(text) }) return true
        return text.length >= 16 && " " !in text && "\n" !in text && entropyBits(text) >= 90
    }

    private fun entropyBits(text: String): Double {
        var pool = 0
        if (text.any { it in 'a'..'z' }) pool += 26
        if (text.any { it in 'A'..'Z' }) pool += 26
        if (text.any { it in '0'..'9' }) pool += 10
        if (text.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' }) pool += 32
        return log2(pool.toDouble()) * text.codePointCount(0, text.length)
    }

    private fun isJson(text: String): Boolean = try {
        json.parseToJsonElement(text)
        true
    } catch (_: SerializationException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}
