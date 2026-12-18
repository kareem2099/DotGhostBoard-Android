package dev.dotsuite.ghostboard.core.clipboard

import kotlin.math.log2

/**
 * Port of the desktop's `core/security/detector.py`. The shared vectors keep both in step,
 * so change the desktop rules first.
 */
object SecretDetector {
    private const val STANDALONE_SYMBOLS = "!@#$^~"
    private const val MAX_TEXT_LENGTH = 100_000
    private const val MAX_STANDALONE_TEXT_LENGTH = 1_000

    private val IDENTIFIER_LIKE = Regex("""^[A-Za-z0-9]+(?:[_-][A-Za-z0-9]+)+$""")
    private val CODE_CALL = unicodeRegex("""^[\w.]+\(.*\);?$""")
    private val ISO_TIMESTAMP = unicodeRegex("""^\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}""")
    private val MAC_ADDRESS = Regex("""^([0-9A-Fa-f]{2}[:-]){5}([0-9A-Fa-f]{2})$""")
    private val ASSIGNMENT = Regex(
        """(?i)(?<![A-Za-z0-9])(?:password|passwd|master_pass|secret_pass|user_pass|admin_pass)\s*[:=]\s*['"]?([^\r\n'"]{4,128})['"]?""",
    )
    private val UUID = Regex("""^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$""")
    private val HEX_HASH = Regex("""^[0-9a-fA-F]{32,64}$""")
    private val EMAIL = Regex("""^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$""")
    private val FILE_LINE = unicodeRegex("""\b\w+\.\w+:\d+""")
    private val WINDOWS_PATH = Regex("""^[a-zA-Z]:[\\/]""")
    private val WHITESPACE = Regex("""\s+""")

    private val PATTERNS = listOf(
        "ssh_or_pem_private_key" to Regex("""-----BEGIN\s+(?:[A-Z0-9_-]+\s+)?PRIVATE KEY-----"""),
        "github_token" to unicodeRegex("""\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{36,}\b"""),
        "github_fine_grained_pat" to unicodeRegex("""\bgithub_pat_[A-Za-z0-9_]{80,}\b"""),
        "aws_access_key" to unicodeRegex("""\b(?:AKIA|AGPA|AIDA|AROA|AIPA|ANPA|ANVA|ASIA)[A-Z0-9]{16}\b"""),
        "aws_secret_key" to unicodeRegex("""(?i)\baws_secret_access_key\s*[:=]\s*['"]?([A-Za-z0-9/+=]{40})['"]?"""),
        "slack_token" to unicodeRegex("""\bxox[baprs]-[0-9A-Za-z]{10,48}\b"""),
        "google_api_key" to unicodeRegex("""\bAIza[0-9A-Za-z_-]{35}\b"""),
        "ai_api_key" to unicodeRegex("""\bsk-(?:ant-)?[a-zA-Z0-9_-]{20,}\b"""),
        "jwt_token" to unicodeRegex("""\beyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9._-]{10,}\.[A-Za-z0-9._-]{10,}\b"""),
        "generic_api_secret" to Regex(
            """(?i)(?<![A-Za-z0-9])(?:api_key|apikey|secret_key|auth_token|bearer_token|access_token)\s*[:=]\s*['"]?([A-Za-z0-9_\-\.]{20,})['"]?""",
        ),
    )

    /** @return the secret type, or null if the text doesn't look like a known secret. */
    fun analyze(text: String): String? {
        if (text.isEmpty() || text.codePointLength() > MAX_TEXT_LENGTH) return null
        PATTERNS.firstOrNull { (_, pattern) -> pattern.containsMatchIn(text) }?.let { return it.first }
        return passwordHeuristic(text)
    }

    fun isSecret(text: String): Boolean = analyze(text) != null

    fun shannonEntropy(text: String): Double {
        val points = text.codePoints().toArray()
        if (points.isEmpty()) return 0.0
        return points.groupBy { it }.values.sumOf { group ->
            val share = group.size.toDouble() / points.size
            -share * log2(share)
        }
    }

    private fun passwordHeuristic(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        if (ASSIGNMENT.findAll(trimmed).any { validAssignment(it.groupValues[1]) }) return "password_assignment"
        if (trimmed.codePointLength() > MAX_STANDALONE_TEXT_LENGTH) return null

        val tokens = trimmed.split(WHITESPACE)
        if (tokens.size > 2) return null
        val found = tokens.any { token ->
            val clean = token.trim(',', ';', ':', '(', ')', '[', ']', '{', '}', '\'', '"', '`')
            standaloneLooksSecret(clean)
        }
        return if (found) "high_entropy_password" else null
    }

    private fun standaloneLooksSecret(clean: String): Boolean {
        if (clean.codePointLength() !in 10..64 || "." in clean) return false
        if (IDENTIFIER_LIKE.matches(clean) || ISO_TIMESTAMP.containsMatchIn(clean) || MAC_ADDRESS.matches(clean)) return false
        if ("/" in clean || "\\" in clean || "(" in clean || ")" in clean) return false
        if (clean.startsWith("http://") || clean.startsWith("https://") || clean.startsWith("ftp://") || clean.startsWith("file://")) return false
        if (FILE_LINE.containsMatchIn(clean)) return false
        if (UUID.matches(clean) || HEX_HASH.matches(clean) || EMAIL.matches(clean)) return false
        if (clean.first() in "{}[]") return false

        val hasSymbol = clean.any { it in STANDALONE_SYMBOLS }
        if (!hasSymbol) return false
        val classes = listOf(
            clean.any { it in 'A'..'Z' },
            clean.any { it in 'a'..'z' },
            clean.any { it in '0'..'9' },
            true,
        ).count { it }
        return classes >= 3 && shannonEntropy(clean) >= 3.0
    }

    private fun validAssignment(raw: String): Boolean {
        var value = raw.trim().trimEnd(',', ';')
        if (value.isNotEmpty() && value.first() in "'\"" && value.last() in "'\"") {
            value = value.drop(1).dropLast(1).trim()
        }
        val first = value.split(WHITESPACE, limit = 2).firstOrNull().orEmpty()
        val lower = first.lowercase()
        val isPath = PATH_PREFIXES.any { first.startsWith(it) } || WINDOWS_PATH.containsMatchIn(first)
        val isPlaceholder = first.startsWith("\${") ||
            (first.startsWith("<") && first.endsWith(">")) ||
            first.startsWith("***") ||
            lower in PLACEHOLDERS
        if (isPath || CODE_CALL.matches(first) || isPlaceholder || first.codePointLength() < 6) return false
        val hasDigitOrSymbol = first.any { it.isDigit() || it in STANDALONE_SYMBOLS }
        return hasDigitOrSymbol && !(first.isAllUppercase() && "_" in first)
    }

    private fun String.isAllUppercase() = any(Char::isLetter) && none(Char::isLowerCase)

    private fun String.codePointLength() = codePointCount(0, length)

    private val PATH_PREFIXES = listOf("/", "~/", "./", "../", "file://", "http://", "https://")
    private val PLACEHOLDERS = setOf(
        "null", "none", "true", "false", "undefined", "required", "optional",
        "todo", "fixme", "password", "changeme", "string", "text",
    )
}
