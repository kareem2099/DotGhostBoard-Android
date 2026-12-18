package dev.dotsuite.ghostboard.core.clipboard

import java.util.regex.Pattern

/**
 * `\w`, `\d`, and `\b` with Python's Unicode meaning, so rules match the desktop. Android's
 * regex engine is always Unicode and rejects the flag that the JVM needs for this.
 */
internal fun unicodeRegex(pattern: String): Regex = try {
    Pattern.compile(pattern, Pattern.UNICODE_CHARACTER_CLASS).toRegex()
} catch (_: IllegalArgumentException) {
    Regex(pattern)
}

/** What to do with text seen on the clipboard. */
enum class CaptureDecision {
    /** Ordinary text, so save it to history. */
    HISTORY,

    /** Might be a password. Ask, and if the user says no, it's ordinary text. */
    ASK_THEN_HISTORY,

    /** A secret. Ask, and if the user says no, forget it. It never reaches history. */
    ASK_THEN_DISCARD,

    /** Nothing worth keeping, such as blank or oversized text. */
    IGNORE,
}

/** What the keyboard knows about the focused text field. */
data class FieldInfo(
    val isPassword: Boolean,
    val isNumericPassword: Boolean,
    val noPersonalizedLearning: Boolean,
    val isOwnApp: Boolean,
)

/**
 * Decides what the keyboard may keep. Nothing here stores anything: a password stays in
 * memory until the user accepts it, and is forgotten otherwise.
 */
object CapturePolicy {
    const val MAX_CLIP_LENGTH = 64 * 1024

    private const val MIN_PASSWORD_LENGTH = 4
    private const val MIN_NUMERIC_PASSWORD_LENGTH = 8
    private const val MAX_PASSWORD_LENGTH = 256
    private const val MIN_LIKELY_LENGTH = 8
    private const val MAX_LIKELY_LENGTH = 64

    private val WHITESPACE = Regex("""\s""")
    private val IDENTIFIER_LIKE = Regex("""^[A-Za-z]+(?:[_-][A-Za-z0-9]+)+$""")
    private val HEX_OR_UUID = Regex("""^(?:[0-9a-fA-F]{32,64}|[0-9a-fA-F-]{36})$""")

    fun classifyClip(text: String, markedSensitive: Boolean): CaptureDecision = when {
        text.isBlank() || text.length > MAX_CLIP_LENGTH -> CaptureDecision.IGNORE
        markedSensitive || SecretDetector.isSecret(text) -> CaptureDecision.ASK_THEN_DISCARD
        looksLikePassword(text) -> CaptureDecision.ASK_THEN_HISTORY
        else -> CaptureDecision.HISTORY
    }

    /**
     * A softer check than [SecretDetector], which needs symbols the user's password may not
     * have. Being wrong here costs one question, so it leans toward asking.
     */
    fun looksLikePassword(text: String): Boolean {
        val value = text.trim()
        if (value.length !in MIN_LIKELY_LENGTH..MAX_LIKELY_LENGTH || WHITESPACE.containsMatchIn(value)) return false
        if ("." in value || "/" in value || "\\" in value || "@" in value || ":" in value) return false
        if (IDENTIFIER_LIKE.matches(value) || HEX_OR_UUID.matches(value)) return false
        val hasLetter = value.any { it in 'a'..'z' || it in 'A'..'Z' }
        val hasDigit = value.any { it in '0'..'9' }
        val hasSymbol = value.any { !it.isLetterOrDigit() }
        val isMixedCase = value.any { it in 'a'..'z' } && value.any { it in 'A'..'Z' }
        return hasLetter && (hasDigit || hasSymbol) && (isMixedCase || hasSymbol || hasDigit && value.length >= 10)
    }

    fun readPasswordForOffer(field: FieldInfo, enabled: Boolean, read: () -> String?): String? {
        if (!enabled || !field.isPassword || isPrivateField(field)) return null
        return read()?.takeIf { mayOfferTypedPassword(field, it) }
    }

    /** Whether typed text in this field may be offered for saving. */
    fun mayOfferTypedPassword(field: FieldInfo, value: String): Boolean {
        if (!field.isPassword || field.isOwnApp || field.noPersonalizedLearning) return false
        val minimum = if (field.isNumericPassword) MIN_NUMERIC_PASSWORD_LENGTH else MIN_PASSWORD_LENGTH
        return value.length in minimum..MAX_PASSWORD_LENGTH && value.isNotBlank()
    }

    /** Fields where the keyboard must not look at the clipboard or show clips. */
    fun isPrivateField(field: FieldInfo): Boolean = field.noPersonalizedLearning || field.isOwnApp
}
