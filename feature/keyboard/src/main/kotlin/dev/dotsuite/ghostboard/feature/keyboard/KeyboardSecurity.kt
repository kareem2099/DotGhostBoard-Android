package dev.dotsuite.ghostboard.feature.keyboard

import dev.dotsuite.ghostboard.core.clipboard.CapturePolicy
import dev.dotsuite.ghostboard.core.clipboard.FieldInfo
import dev.dotsuite.ghostboard.core.crypto.Otp
import dev.dotsuite.ghostboard.core.crypto.OtpException
import dev.dotsuite.ghostboard.core.crypto.VaultRecord
import kotlin.math.truncate

/**
 * Pure security and interaction policies for the DotGhostBoard keyboard.
 *
 * Kept free of Android framework dependencies so every rule is fast to verify with JVM unit tests.
 */
object KeyboardSecurity {
    private val GENERIC_PACKAGE_SEGMENTS = setOf(
        "com", "org", "net", "io", "dev", "app", "android", "mobile", "client",
        "free", "pro", "lite", "beta", "alpha", "release", "debug", "google",
    )

    private val TOKEN_SPLIT = Regex("""[^A-Za-z0-9\u0600-\u06FF]+""")

    /**
     * Whether the IME window must set FLAG_SECURE to block screenshots and screen recordings.
     *
     * Always secured in password or private/incognito fields, while the Vault or an offer is
     * visible, while a typed password sits in memory, or whenever the session is unlocked.
     */
    fun shouldSecureWindow(
        locked: Boolean,
        field: FieldInfo,
        vaultOpen: Boolean,
        hasOffer: Boolean,
        hasTypedPassword: Boolean,
    ): Boolean =
        field.isPassword ||
            CapturePolicy.isPrivateField(field) ||
            vaultOpen ||
            hasOffer ||
            hasTypedPassword ||
            !locked

    /**
     * Suppresses bright key press highlights in password and private fields to reduce
     * shoulder-surfing and camera capture risk.
     */
    fun shouldSuppressKeyFeedback(field: FieldInfo): Boolean =
        field.isPassword || CapturePolicy.isPrivateField(field)

    /** Guard preventing Vault panel access or secret insertion when locked or inside DotGhostBoard. */
    fun canAccessVault(locked: Boolean, field: FieldInfo): Boolean =
        !locked && !field.isOwnApp

    /** Password generator is only offered in unlocked third-party password fields. */
    fun canGeneratePassword(locked: Boolean, field: FieldInfo): Boolean =
        !locked && field.isPassword && !CapturePolicy.isPrivateField(field)

    /**
     * Inserting a Vault secret into a non-password field (such as a chat or search bar) requires
     * a deliberate second tap to prevent accidental secret leaks.
     */
    fun requiresNonPasswordConfirmation(field: FieldInfo): Boolean = !field.isPassword

    private val CODE_HINT = Regex("""(?i)(?:\bcode\b|otp|2fa|mfa|two[- ]?factor|verification|authenticat|token|رمز|كود)""")

    /** Whether a focused field probably wants a sign-in code, so 2FA accounts are listed first. */
    fun looksLikeCodeField(hint: String?, fieldName: String?, numeric: Boolean): Boolean =
        numeric || listOfNotNull(hint, fieldName).any { CODE_HINT.containsMatchIn(it) }

    /**
     * What the keyboard types for [record]: the current code for a time-based 2FA account, never
     * its `otpauth://` link. Null when there is nothing safe to type: a broken link, or a
     * counter-based account, whose counter only the app advances.
     */
    fun textToType(record: VaultRecord, nowSeconds: Double): String? {
        if (record.category != Otp.VAULT_CATEGORY) return record.secret
        return try {
            val account = Otp.parseOtpauth(record.secret)
            if (account.kind != "totp") null else Otp.codeFor(account, nowSeconds)
        } catch (_: OtpException) {
            null
        }
    }

    /** A 2FA code lives 30 seconds, so it is typed without the extra tap other secrets need. */
    fun needsConfirmBeforeTyping(record: VaultRecord, field: FieldInfo): Boolean =
        record.category != Otp.VAULT_CATEGORY && requiresNonPasswordConfirmation(field)

    /** Whether a Vault record matches the currently focused app by title or package name. */
    fun matchesFocusedApp(record: VaultRecord, appTitle: String?, packageName: String?): Boolean {
        val hay = record.title.lowercase()
        val tokens = focusedAppTokens(appTitle, packageName)
        return tokens.any { token -> token in hay }
    }

    /**
     * Filters Vault records by [query] and ranks records matching the focused app first while
     * preserving existing recency order inside each tier.
     */
    fun rankVaultRecords(
        records: List<VaultRecord>,
        query: String,
        appTitle: String?,
        packageName: String?,
        maxResults: Int,
        codeField: Boolean = false,
    ): List<Pair<VaultRecord, Boolean>> {
        val trimmed = query.trim()
        val usable = records.filter { it.category != Otp.VAULT_CATEGORY || textToType(it, 0.0) != null }
        val ordered = if (codeField) usable.sortedBy { it.category != Otp.VAULT_CATEGORY } else usable
        val filtered = if (trimmed.isEmpty()) {
            ordered
        } else {
            ordered.filter {
                it.title.contains(trimmed, ignoreCase = true) ||
                    it.category.contains(trimmed, ignoreCase = true)
            }
        }
        val tokens = focusedAppTokens(appTitle, packageName)
        if (tokens.isEmpty()) {
            return filtered.take(maxResults).map { it to false }
        }
        val matched = ArrayList<Pair<VaultRecord, Boolean>>()
        val others = ArrayList<Pair<VaultRecord, Boolean>>()
        for (record in filtered) {
            val titleLower = record.title.lowercase()
            if (tokens.any { it in titleLower }) {
                matched += record to true
            } else {
                others += record to false
            }
        }
        return (matched + others).take(maxResults)
    }

    /** Extracts meaningful lowercase tokens from an app's display name and package name. */
    fun focusedAppTokens(appTitle: String?, packageName: String?): Set<String> {
        val result = LinkedHashSet<String>()
        appTitle?.trim()?.takeIf { it.length >= 3 }?.let { title ->
            val lower = title.lowercase()
            result += lower
            TOKEN_SPLIT.split(lower)
                .filter { it.length >= 3 && it !in GENERIC_PACKAGE_SEGMENTS }
                .forEach { result += it }
        }
        packageName?.trim()?.lowercase()?.let { pkg ->
            pkg.split('.')
                .filter { it.length >= 3 && it !in GENERIC_PACKAGE_SEGMENTS }
                .forEach { result += it }
        }
        return result
    }

    /**
     * Computes how many characters to remove when swiping left on backspace to delete one word.
     * Removes trailing spaces plus the preceding word/symbol run.
     */
    fun wordDeleteLength(textBeforeCursor: CharSequence?): Int {
        if (textBeforeCursor.isNullOrEmpty()) return 0
        var index = textBeforeCursor.length
        while (index > 0 && textBeforeCursor[index - 1].isWhitespace()) {
            index--
        }
        if (index == 0) return textBeforeCursor.length
        val wordChar = isWordChar(textBeforeCursor[index - 1])
        while (index > 0 && !textBeforeCursor[index - 1].isWhitespace() && isWordChar(textBeforeCursor[index - 1]) == wordChar) {
            index--
        }
        return textBeforeCursor.length - index
    }

    /**
     * Converts accumulated horizontal drag pixels on the spacebar into discrete cursor steps
     * and the remaining pixel fraction.
     */
    fun cursorSteps(accumulatedPx: Float, stepPx: Float): Pair<Int, Float> {
        if (stepPx <= 0f) return 0 to accumulatedPx
        val steps = truncate((accumulatedPx / stepPx).toDouble()).toInt()
        return steps to (accumulatedPx - steps * stepPx)
    }

    private fun isWordChar(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'
}
