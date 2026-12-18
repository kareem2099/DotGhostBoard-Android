package dev.dotsuite.ghostboard.core.crypto

import java.security.SecureRandom
import kotlin.math.log2

enum class PasswordStrength { WEAK, FAIR, GOOD, STRONG }

object PasswordTools {
    const val MIN_GENERATED_LENGTH = 8
    const val MAX_GENERATED_LENGTH = 64

    private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    private const val DIGITS = "0123456789"
    private const val SYMBOLS = "!@#\$%^&*()-_=+[]{}|;:,.<>?"
    private const val OTHER_POOL_SIZE = 32

    private val random = SecureRandom()

    /** Generates a password containing at least one character from each selected group. */
    fun generate(
        length: Int = 20,
        upper: Boolean = true,
        lower: Boolean = true,
        digits: Boolean = true,
        symbols: Boolean = true,
    ): String {
        require(length in MIN_GENERATED_LENGTH..MAX_GENERATED_LENGTH) { "Unsupported password length." }
        val groups = buildList {
            if (upper) add(UPPER)
            if (lower) add(LOWER)
            if (digits) add(DIGITS)
            if (symbols) add(SYMBOLS)
        }.ifEmpty { listOf(UPPER + LOWER + DIGITS) }
        val pool = groups.joinToString("")
        val characters = CharArray(length) { index ->
            val source = groups.getOrNull(index) ?: pool
            source[random.nextInt(source.length)]
        }
        for (index in characters.lastIndex downTo 1) {
            val other = random.nextInt(index + 1)
            val swapped = characters[index]
            characters[index] = characters[other]
            characters[other] = swapped
        }
        return String(characters)
    }

    /** The desktop's estimate: log2(character pool) x length. */
    fun entropyBits(password: String): Double {
        if (password.isEmpty()) return 0.0
        var pool = 0
        if (password.any { it in LOWER }) pool += LOWER.length
        if (password.any { it in UPPER }) pool += UPPER.length
        if (password.any { it in DIGITS }) pool += DIGITS.length
        if (password.any { it !in LOWER && it !in UPPER && it !in DIGITS }) pool += OTHER_POOL_SIZE
        return log2(pool.toDouble()) * password.codePointCount(0, password.length)
    }

    fun strength(password: String): PasswordStrength {
        val bits = entropyBits(password)
        return when {
            bits < 45 -> PasswordStrength.WEAK
            bits < 65 -> PasswordStrength.FAIR
            bits < 90 -> PasswordStrength.GOOD
            else -> PasswordStrength.STRONG
        }
    }
}
