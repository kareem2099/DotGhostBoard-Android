package dev.dotsuite.ghostboard.core.crypto

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * One-time passwords for two-factor authentication, matching DotGhostBoard for Linux
 * (`core/security/totp.py`) byte for byte:
 *
 *  - HOTP (RFC 4226) and TOTP (RFC 6238) with SHA-1, SHA-256 and SHA-512, 6 to 10 digits.
 *  - Steam Guard: TOTP written as 5 characters (`encoder=steam`).
 *  - `otpauth://` links, parsed strictly and written back in one canonical form. That
 *    canonical link is what the Vault stores, encrypted, as a 2FA account's secret.
 *  - Google Authenticator "Transfer accounts" QR codes (`otpauth-migration://offline`).
 *
 * Shared vectors: `src/test/resources/vectors/totp_v1.json`.
 */
class OtpException(message: String) : IllegalArgumentException(message)

object Otp {
    const val VAULT_CATEGORY = "2fa"
    const val STEAM = "steam"
    const val STEAM_DIGITS = 5
    const val STEAM_ALPHABET = "23456789BCDFGHJKMNPQRTVWXY"
    const val MIN_DIGITS = 6
    const val MAX_DIGITS = 10
    const val MIN_SECRET_BYTES = 5
    const val MAX_SECRET_BYTES = 128
    const val MAX_LABEL = 200
    val ALGORITHMS = setOf("SHA1", "SHA256", "SHA512")

    private const val BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    // ── Codes ──

    fun hotp(secret: ByteArray, counter: Long, digits: Int = 6, algorithm: String = "SHA1"): String {
        val binary = truncated(secret, counter, algorithm)
        var mod = 1L
        repeat(digits) { mod *= 10 }
        return (binary % mod).toString().padStart(digits, '0')
    }

    fun steamCode(secret: ByteArray, counter: Long, algorithm: String = "SHA1"): String {
        var value = truncated(secret, counter, algorithm)
        val out = StringBuilder()
        repeat(STEAM_DIGITS) {
            out.append(STEAM_ALPHABET[(value % STEAM_ALPHABET.length).toInt()])
            value /= STEAM_ALPHABET.length
        }
        return out.toString()
    }

    private fun truncated(secret: ByteArray, counter: Long, algorithm: String): Long {
        val name = "Hmac" + algorithm
        val mac = Mac.getInstance(name).apply { init(SecretKeySpec(secret, name)) }
            .doFinal(ByteBuffer.allocate(8).putLong(counter).array())
        val offset = mac.last().toInt() and 0x0F
        return ((mac[offset].toLong() and 0x7F) shl 24) or
            ((mac[offset + 1].toLong() and 0xFF) shl 16) or
            ((mac[offset + 2].toLong() and 0xFF) shl 8) or
            (mac[offset + 3].toLong() and 0xFF)
    }

    fun totpCounter(period: Int, nowSeconds: Double): Long = Math.floor(nowSeconds / period).toLong()

    private fun codeAt(account: OtpAccount, counter: Long): String =
        if (account.isSteam) steamCode(account.secret, counter, account.algorithm)
        else hotp(account.secret, counter, account.digits, account.algorithm)

    /** The code to type right now (TOTP) or for the stored counter (HOTP). */
    fun codeFor(account: OtpAccount, nowSeconds: Double = System.currentTimeMillis() / 1000.0): String {
        val counter = if (account.kind == "hotp") account.counter else totpCounter(account.period, nowSeconds)
        return codeAt(account, counter)
    }

    /** Seconds until the current TOTP code changes (0 for HOTP). */
    fun secondsLeft(account: OtpAccount, nowSeconds: Double = System.currentTimeMillis() / 1000.0): Double {
        if (account.kind == "hotp") return 0.0
        val rem = nowSeconds % account.period
        return account.period - (if (rem < 0) rem + account.period else rem)
    }

    /** "482913" → "482 913"; "12345678" → "1234 5678"; Steam codes stay in one piece. */
    fun formatCode(code: String): String {
        if (code.length == STEAM_DIGITS) return code
        if (code.length % 3 == 0) return code.chunked(3).joinToString(" ")
        val half = (code.length + 1) / 2
        return code.substring(0, half) + " " + code.substring(half)
    }

    /** Checks a typed code, allowing [window] periods of clock drift. */
    fun verify(account: OtpAccount, code: String, nowSeconds: Double, window: Int = 1): Boolean {
        var typed = code.filterNot(Char::isWhitespace)
        if (account.isSteam) typed = typed.uppercase()
        if (account.kind == "hotp") return constantEquals(typed, codeFor(account))
        val base = totpCounter(account.period, nowSeconds)
        return (-window..window).any { constantEquals(typed, codeAt(account, base + it)) }
    }

    private fun constantEquals(a: String, b: String) =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    // ── Secrets ──

    /** Base32 secret as sites show it: spaces, dashes and lowercase allowed. */
    fun decodeSecret(text: String): ByteArray {
        val cleaned = text.filterNot(Char::isWhitespace).replace("-", "").uppercase().trimEnd('=')
        if (cleaned.isEmpty()) throw OtpException("Enter the secret key.")
        if (cleaned.any { it !in BASE32 }) {
            throw OtpException("The secret key has characters that aren't Base32 (A–Z, 2–7).")
        }
        if (cleaned.length % 8 in setOf(1, 3, 6)) throw OtpException("The secret key isn't valid Base32.")
        val out = ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in cleaned) {
            buffer = (buffer shl 5) or BASE32.indexOf(c)
            bits += 5
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    fun encodeSecret(secret: ByteArray): String {
        val out = StringBuilder()
        var buffer = 0
        var bits = 0
        for (b in secret) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                out.append(BASE32[(buffer shr bits) and 31])
            }
        }
        if (bits > 0) out.append(BASE32[(buffer shl (5 - bits)) and 31])
        return out.toString()
    }

    // ── Links ──

    fun looksLikeOtpauth(text: String): Boolean {
        val head = text.trim().take(24).lowercase()
        return head.startsWith("otpauth://") || head.startsWith("otpauth-migration://")
    }

    private class Uri(val scheme: String, val netloc: String, val path: String, val query: String)

    private fun split(uri: String): Uri {
        val noFragment = uri.substringBefore('#')
        val schemeEnd = noFragment.indexOf("://")
        if (schemeEnd <= 0) return Uri("", "", "", "")
        val scheme = noFragment.substring(0, schemeEnd)
        val rest = noFragment.substring(schemeEnd + 3)
        val query = rest.substringAfter('?', "")
        val beforeQuery = rest.substringBefore('?')
        val slash = beforeQuery.indexOf('/')
        val netloc = if (slash < 0) beforeQuery else beforeQuery.substring(0, slash)
        val path = if (slash < 0) "" else beforeQuery.substring(slash)
        return Uri(scheme, netloc, path, query)
    }

    /** Like Python's urllib.parse.unquote: invalid escapes are kept as written. */
    internal fun unquote(text: String, plus: Boolean = false): String {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '%' && i + 2 < text.length && text[i + 1].isHex() && text[i + 2].isHex()) {
                out.write(text.substring(i + 1, i + 3).toInt(16))
                i += 3
                continue
            }
            val s = if (plus && c == '+') " " else c.toString()
            out.write(s.toByteArray(Charsets.UTF_8))
            i++
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun Char.isHex() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    /** Like Python's urllib.parse.quote with the given extra [safe] characters. */
    internal fun quote(text: String, safe: String = ""): String {
        val out = StringBuilder()
        for (b in text.toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in "_.-~" || c in safe) out.append(c)
            else out.append('%').append(String.format("%02X", b.toInt() and 0xFF))
        }
        return out.toString()
    }

    private fun parseQuery(query: String, strict: Boolean): List<Pair<String, String>> {
        if (query.isEmpty()) return emptyList()
        return query.split('&').mapNotNull { field ->
            if (field.isEmpty()) {
                if (strict) throw OtpException("The link's parameters are malformed.")
                return@mapNotNull null
            }
            if ('=' !in field) {
                if (strict) throw OtpException("The link's parameters are malformed.")
                return@mapNotNull null
            }
            unquote(field.substringBefore('='), plus = true) to unquote(field.substringAfter('='), plus = true)
        }
    }

    fun parseOtpauth(uri: String): OtpAccount {
        val parts = split(uri.trim())
        if (parts.scheme.lowercase() != "otpauth") throw OtpException("Not an otpauth:// link.")
        var kind = parts.netloc.lowercase()
        var encoder = ""
        if (kind == STEAM) {
            kind = "totp"
            encoder = STEAM
        }
        if (kind != "totp" && kind != "hotp") {
            throw OtpException("Unsupported OTP type: ${parts.netloc.ifEmpty { "missing" }}.")
        }
        val pairs = parseQuery(parts.query, strict = parts.query.isNotEmpty())
        pairs.groupBy { it.first }.forEach { (name, values) ->
            if (values.size > 1) throw OtpException("The link repeats the $name parameter.")
        }
        val get = LinkedHashMap<String, String>()
        pairs.forEach { (k, v) -> get[k.lowercase()] = v }
        val encoderParam = get["encoder"].orEmpty()
        if (encoderParam.lowercase() == STEAM) encoder = STEAM
        else if (encoderParam.isNotEmpty()) throw OtpException("Unsupported code style: $encoderParam.")

        val label = unquote(parts.path.trimStart('/'))
        val colon = label.indexOf(':')
        val labelIssuer = if (colon < 0) "" else label.substring(0, colon)
        val accountName = if (colon < 0) label else label.substring(colon + 1)
        val issuer = get["issuer"].orEmpty().trim().ifEmpty { labelIssuer.trim() }

        fun number(key: String, default: String): Long =
            get[key]?.trim()?.toLongOrNull() ?: if (get.containsKey(key)) {
                throw OtpException("Digits, period and counter must be numbers.")
            } else default.toLong()
        val digits = if (encoder.isNotEmpty()) STEAM_DIGITS.toLong() else number("digits", "6")
        val period = number("period", "30")
        val counter = number("counter", "0")
        if (kind == "hotp" && !get.containsKey("counter")) throw OtpException("HOTP links need a counter.")
        if (digits !in Int.MIN_VALUE..Int.MAX_VALUE || period !in Int.MIN_VALUE..Int.MAX_VALUE) {
            throw OtpException("Codes must have $MIN_DIGITS to $MAX_DIGITS digits.")
        }
        return OtpAccount(
            secret = decodeSecret(get["secret"].orEmpty()),
            issuer = issuer,
            account = accountName.trim(),
            kind = kind,
            algorithm = get["algorithm"].orEmpty().ifEmpty { "SHA1" }.uppercase().replace("-", ""),
            digits = digits.toInt(),
            period = period.toInt(),
            counter = counter,
            encoder = encoder,
        )
    }

    /** Canonical link: what the Vault stores and what other apps import. */
    fun toOtpauth(account: OtpAccount): String {
        val label = quote(
            if (account.issuer.isNotEmpty()) "${account.issuer}:${account.account}" else account.account,
            safe = "@:",
        )
        val params = mutableListOf("secret" to account.secretBase32)
        if (account.issuer.isNotEmpty()) params += "issuer" to account.issuer
        params += "algorithm" to account.algorithm
        params += "digits" to account.digits.toString()
        params += if (account.kind == "hotp") "counter" to account.counter.toString()
        else "period" to account.period.toString()
        if (account.isSteam) params += "encoder" to STEAM
        val query = params.joinToString("&") { (k, v) -> quote(k) + "=" + quote(v) }
        return "otpauth://${account.kind}/$label?$query"
    }

    // ── Google Authenticator transfer QR codes ──

    private val MIGRATION_ALGORITHMS = mapOf(0L to "SHA1", 1L to "SHA1", 2L to "SHA256", 3L to "SHA512")
    private val MIGRATION_DIGITS = mapOf(0L to 6, 1L to 6, 2L to 8)
    private val MIGRATION_TYPES = mapOf(0L to "totp", 1L to "hotp", 2L to "totp")

    private fun damaged(): Nothing = throw OtpException("The transfer code is damaged.")

    private fun varint(data: ByteArray, start: Int): Pair<Long, Int> {
        var value = 0L
        var shift = 0
        var pos = start
        while (true) {
            if (pos >= data.size || shift > 63) damaged()
            val byte = data[pos].toInt() and 0xFF
            pos++
            value = value or ((byte and 0x7F).toLong() shl shift)
            if (byte and 0x80 == 0) return value to pos
            shift += 7
        }
    }

    /** Protobuf fields: Long for varints, ByteArray otherwise. */
    private fun fields(data: ByteArray): List<Pair<Int, Any>> {
        val out = mutableListOf<Pair<Int, Any>>()
        var pos = 0
        while (pos < data.size) {
            val (tag, afterTag) = varint(data, pos)
            pos = afterTag
            val number = (tag shr 3).toInt()
            val value: Any
            when ((tag and 7).toInt()) {
                0 -> varint(data, pos).also { value = it.first; pos = it.second }
                2 -> {
                    val (length, afterLength) = varint(data, pos)
                    if (length < 0 || afterLength + length > data.size) damaged()
                    value = data.copyOfRange(afterLength, afterLength + length.toInt())
                    pos = afterLength + length.toInt()
                }
                1 -> { if (pos + 8 > data.size) damaged(); value = data.copyOfRange(pos, pos + 8); pos += 8 }
                5 -> { if (pos + 4 > data.size) damaged(); value = data.copyOfRange(pos, pos + 4); pos += 4 }
                else -> damaged()
            }
            out += number to value
        }
        return out
    }

    data class MigrationBatch(
        val accounts: List<OtpAccount>,
        val batchIndex: Int = 0,
        val batchSize: Int = 1,
        val skipped: Int = 0,
    )

    fun parseMigration(uri: String): MigrationBatch {
        val parts = split(uri.trim())
        if (parts.scheme.lowercase() != "otpauth-migration" || parts.netloc.lowercase() != "offline") {
            throw OtpException("Not a Google Authenticator transfer code.")
        }
        val data = parseQuery(parts.query, strict = false).filter { it.first == "data" }
        if (data.size != 1) throw OtpException("The transfer code has no data.")
        val raw = data[0].second.replace(" ", "+").filter { it.isLetterOrDigit() || it == '+' || it == '/' }
        val payload = try {
            Base64.getDecoder().decode(raw + "=".repeat((4 - raw.length % 4) % 4))
        } catch (_: IllegalArgumentException) {
            damaged()
        }
        val accounts = mutableListOf<OtpAccount>()
        var skipped = 0
        var batchIndex = 0
        var batchSize = 1
        for ((number, value) in fields(payload)) {
            if (number == 1 && value is ByteArray) {
                val p = HashMap<Int, Any>()
                fields(value).forEach { (n, v) -> p[n] = v }
                val algorithm = MIGRATION_ALGORITHMS[(p[4] as? Long) ?: 0L]
                val digits = MIGRATION_DIGITS[(p[5] as? Long) ?: 0L]
                val kind = MIGRATION_TYPES[(p[6] as? Long) ?: 0L]
                val name = ((p[2] as? ByteArray) ?: ByteArray(0)).toString(Charsets.UTF_8)
                val issuer = ((p[3] as? ByteArray) ?: ByteArray(0)).toString(Charsets.UTF_8)
                val colon = name.indexOf(':')
                val labelIssuer = if (colon < 0) "" else name.substring(0, colon)
                val accountName = if (colon < 0) name else name.substring(colon + 1)
                try {
                    if (algorithm == null || digits == null || kind == null) throw OtpException("unsupported")
                    accounts += OtpAccount(
                        secret = (p[1] as? ByteArray) ?: ByteArray(0),
                        issuer = issuer.ifEmpty { labelIssuer }.trim(),
                        account = accountName.trim(),
                        kind = kind,
                        algorithm = algorithm,
                        digits = digits,
                        counter = (p[7] as? Long) ?: 0L,
                    )
                } catch (_: OtpException) {
                    skipped++
                }
            } else if (number == 3 && value is Long) {
                batchSize = maxOf(1, value.toInt())
            } else if (number == 4 && value is Long) {
                batchIndex = value.toInt()
            }
        }
        if (accounts.isEmpty() && skipped == 0) throw OtpException("The transfer code has no accounts.")
        return MigrationBatch(accounts, batchIndex, batchSize, skipped)
    }

    /** Accounts from an otpauth:// link or a Google transfer code. */
    fun parseAny(text: String): List<OtpAccount> {
        val trimmed = text.trim()
        if (trimmed.lowercase().startsWith("otpauth-migration://")) return parseMigration(trimmed).accounts
        return listOf(parseOtpauth(trimmed))
    }
}

/** A 2FA account. [secret] is never included in [toString]. */
class OtpAccount(
    secret: ByteArray,
    val issuer: String = "",
    val account: String = "",
    val kind: String = "totp",
    val algorithm: String = "SHA1",
    val digits: Int = 6,
    val period: Int = 30,
    val counter: Long = 0,
    val encoder: String = "",
) {
    private val key = secret.copyOf()
    val secret: ByteArray get() = key.copyOf()

    init {
        if (kind != "totp" && kind != "hotp") throw OtpException("Unsupported OTP type: $kind.")
        if (algorithm !in Otp.ALGORITHMS) throw OtpException("Unsupported algorithm: $algorithm.")
        if (encoder != "" && encoder != Otp.STEAM) throw OtpException("Unsupported code style: $encoder.")
        if (encoder == Otp.STEAM) {
            if (kind != "totp" || digits != Otp.STEAM_DIGITS) {
                throw OtpException("Steam Guard codes are time-based with 5 characters.")
            }
        } else if (digits !in Otp.MIN_DIGITS..Otp.MAX_DIGITS) {
            throw OtpException("Codes must have ${Otp.MIN_DIGITS} to ${Otp.MAX_DIGITS} digits.")
        }
        if (kind == "totp" && period !in 1..300) throw OtpException("The period must be between 1 and 300 seconds.")
        if (counter < 0) throw OtpException("The counter can't be negative.")
        if (key.size !in Otp.MIN_SECRET_BYTES..Otp.MAX_SECRET_BYTES) {
            throw OtpException("The secret is too short or too long.")
        }
        for (text in listOf(issuer, account)) {
            if (text.length > Otp.MAX_LABEL || text.any { it.code < 32 }) {
                throw OtpException("The account name or issuer is invalid.")
            }
        }
    }

    val isSteam: Boolean get() = encoder == Otp.STEAM
    val secretBase32: String get() = Otp.encodeSecret(key)

    /** How the account is named in the Vault. */
    val title: String
        get() = when {
            issuer.isNotEmpty() && account.isNotEmpty() -> "$issuer ($account)"
            else -> issuer.ifEmpty { account }.ifEmpty { "2FA account" }
        }

    fun withCounter(value: Long) = OtpAccount(key, issuer, account, kind, algorithm, digits, period, value, encoder)

    fun withNames(newIssuer: String, newAccount: String) =
        OtpAccount(key, newIssuer.trim(), newAccount.trim(), kind, algorithm, digits, period, counter, encoder)

    override fun equals(other: Any?): Boolean = other is OtpAccount &&
        MessageDigest.isEqual(key, other.key) && issuer == other.issuer && account == other.account &&
        kind == other.kind && algorithm == other.algorithm && digits == other.digits &&
        period == other.period && counter == other.counter && encoder == other.encoder

    override fun hashCode(): Int = listOf(issuer, account, kind, algorithm, digits, period, counter, encoder).hashCode()

    override fun toString(): String = "OtpAccount(issuer=$issuer, account=$account, kind=$kind)"
}
