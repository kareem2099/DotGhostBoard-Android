package dev.dotsuite.ghostboard.core.crypto

import java.security.MessageDigest

/** One Guardian Shard of a 2-of-3 Shamir-split Recovery Key. */
data class GuardianShard(
    val index: Int,
    val threshold: Int,
    val total: Int,
    val code: String,
) {
    /** Formatted QR / clipboard payload, e.g. `DGBS1:1:XXXX-XXXX-...`. */
    val payload: String get() = "${ShamirRecovery.SHARD_PREFIX}$index:$code"
}

enum class ShardCombineError {
    INVALID_SHARD,
    DUPLICATE_INDEX,
    INCOMPATIBLE_SET,
}

sealed interface ShardCombineResult {
    data class Success(val key: RecoveryKey) : ShardCombineResult
    data class Failure(val error: ShardCombineError) : ShardCombineResult
}

/**
 * Information-theoretic **2-of-3 Shamir's Secret Sharing** over `GF(2^8)` using the AES Rijndael
 * irreducible polynomial `x^8 + x^4 + x^3 + x + 1` (`0x11B`).
 *
 * Any single shard reveals **zero bits** of the 160-bit Recovery Key; any 2 distinct shards
 * reconstruct the exact original Recovery Key via Lagrange interpolation at `x = 0`.
 */
object ShamirRecovery {
    const val SHARD_PREFIX = "DGBS1:"
    const val THRESHOLD = 2
    const val TOTAL = 3

    private const val PAYLOAD_BYTES = 25 // [1B index][1B threshold][1B total][20B share][2B checksum]
    private const val CHECKSUM_SIZE = 2
    private const val ENCODED_LENGTH = 40 // 25 bytes = 200 bits = 40 base32 chars
    private const val GROUP_SIZE = 4
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    /** Splits [key] into 3 independent 2-of-3 Guardian Shards. */
    fun split(key: RecoveryKey): List<GuardianShard> {
        val secret = key.rawSecretCopy()
        val slopes = randomBytes(RecoveryKey.SECRET_SIZE)
        try {
            return (1..TOTAL).map { x ->
                val share = ByteArray(RecoveryKey.SECRET_SIZE) { i ->
                    val s = secret[i].toInt() and 0xFF
                    val a = slopes[i].toInt() and 0xFF
                    (s xor gfMul(a, x)).toByte()
                }
                try {
                    val raw = ByteArray(PAYLOAD_BYTES)
                    raw[0] = x.toByte()
                    raw[1] = THRESHOLD.toByte()
                    raw[2] = TOTAL.toByte()
                    System.arraycopy(share, 0, raw, 3, RecoveryKey.SECRET_SIZE)
                    val sum = checksum(raw, 0, 3 + RecoveryKey.SECRET_SIZE)
                    raw[23] = sum[0]
                    raw[24] = sum[1]
                    val code = encodeBase32(raw).chunked(GROUP_SIZE).joinToString("-")
                    raw.fill(0)
                    GuardianShard(index = x, threshold = THRESHOLD, total = TOTAL, code = code)
                } finally {
                    share.fill(0)
                }
            }
        } finally {
            secret.fill(0)
            slopes.fill(0)
        }
    }

    /** Returns true if [input] is a valid checksummed `DGBS1:` Guardian Shard. */
    fun isValidShard(input: String): Boolean = parseRaw(input)?.also { it.share.fill(0) } != null

    /** Normalizes a scanned or typed shard into its canonical `DGBS1:<idx>:<grouped>` payload. */
    fun normalizePayload(input: String): String? {
        val parsed = parseRaw(input) ?: return null
        try {
            val raw = ByteArray(PAYLOAD_BYTES)
            raw[0] = parsed.index.toByte()
            raw[1] = parsed.threshold.toByte()
            raw[2] = parsed.total.toByte()
            System.arraycopy(parsed.share, 0, raw, 3, RecoveryKey.SECRET_SIZE)
            val sum = checksum(raw, 0, 3 + RecoveryKey.SECRET_SIZE)
            raw[23] = sum[0]
            raw[24] = sum[1]
            val code = encodeBase32(raw).chunked(GROUP_SIZE).joinToString("-")
            raw.fill(0)
            return "$SHARD_PREFIX${parsed.index}:$code"
        } finally {
            parsed.share.fill(0)
        }
    }

    /** Reconstructs the original [RecoveryKey] from any two distinct valid Guardian Shards. */
    fun combine(firstInput: String, secondInput: String): ShardCombineResult {
        val a = parseRaw(firstInput) ?: return ShardCombineResult.Failure(ShardCombineError.INVALID_SHARD)
        val b = parseRaw(secondInput) ?: run {
            a.share.fill(0)
            return ShardCombineResult.Failure(ShardCombineError.INVALID_SHARD)
        }
        try {
            if (a.threshold != THRESHOLD || b.threshold != THRESHOLD || a.total != b.total) {
                return ShardCombineResult.Failure(ShardCombineError.INCOMPATIBLE_SET)
            }
            if (a.index == b.index) {
                return ShardCombineResult.Failure(ShardCombineError.DUPLICATE_INDEX)
            }
            val x1 = a.index
            val x2 = b.index
            val denom = x1 xor x2
            val l1 = gfDiv(x2, denom)
            val l2 = gfDiv(x1, denom)
            val recovered = ByteArray(RecoveryKey.SECRET_SIZE) { i ->
                val y1 = a.share[i].toInt() and 0xFF
                val y2 = b.share[i].toInt() and 0xFF
                (gfMul(y1, l1) xor gfMul(y2, l2)).toByte()
            }
            return try {
                ShardCombineResult.Success(RecoveryKey.fromRawSecret(recovered))
            } finally {
                recovered.fill(0)
            }
        } finally {
            a.share.fill(0)
            b.share.fill(0)
        }
    }

    private class ParsedShard(val index: Int, val threshold: Int, val total: Int, val share: ByteArray)

    private fun parseRaw(input: String): ParsedShard? {
        var text = input.trim().uppercase()
        var declaredIndex: Int? = null
        if (text.startsWith(SHARD_PREFIX)) {
            text = text.substring(SHARD_PREFIX.length)
            val colon = text.indexOf(':')
            if (colon > 0) {
                declaredIndex = text.substring(0, colon).toIntOrNull()
                text = text.substring(colon + 1)
            }
        }
        val cleaned = text
            .filterNot { it == '-' || it.isWhitespace() }
            .replace('O', '0')
            .replace('I', '1')
            .replace('L', '1')
        if (cleaned.length != ENCODED_LENGTH) return null
        val decoded = decodeBase32(cleaned) ?: return null
        try {
            val expectedSum = checksum(decoded, 0, 3 + RecoveryKey.SECRET_SIZE)
            val actualSum = decoded.copyOfRange(23, 25)
            if (!MessageDigest.isEqual(expectedSum, actualSum)) return null

            val index = decoded[0].toInt() and 0xFF
            val threshold = decoded[1].toInt() and 0xFF
            val total = decoded[2].toInt() and 0xFF
            if (index !in 1..total || threshold != THRESHOLD || total != TOTAL) return null
            if (declaredIndex != null && declaredIndex != index) return null
            return ParsedShard(index, threshold, total, decoded.copyOfRange(3, 3 + RecoveryKey.SECRET_SIZE))
        } finally {
            decoded.fill(0)
        }
    }

    private fun checksum(data: ByteArray, offset: Int, length: Int): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update("dotghostboard:shamir:v1:".toByteArray(Charsets.US_ASCII))
        md.update(data, offset, length)
        return md.digest().copyOfRange(0, CHECKSUM_SIZE)
    }

    /** Russian peasant multiplication in GF(2^8) with polynomial 0x11B (x^8 + x^4 + x^3 + x + 1). */
    private fun gfMul(aIn: Int, bIn: Int): Int {
        var a = aIn and 0xFF
        var b = bIn and 0xFF
        var p = 0
        repeat(8) {
            if ((b and 1) != 0) p = p xor a
            val hi = a and 0x80
            a = (a shl 1) and 0xFF
            if (hi != 0) a = a xor 0x1B
            b = b ushr 1
        }
        return p
    }

    /** Multiplicative inverse in GF(2^8) via Fermat's Little Theorem: a^(254) = a^(-1). */
    private fun gfPow(baseIn: Int, expIn: Int): Int {
        var base = baseIn and 0xFF
        var exp = expIn
        var result = 1
        while (exp > 0) {
            if ((exp and 1) != 0) result = gfMul(result, base)
            base = gfMul(base, base)
            exp = exp ushr 1
        }
        return result
    }

    private fun gfDiv(a: Int, b: Int): Int {
        require((b and 0xFF) != 0) { "Division by zero in GF(256)." }
        return gfMul(a, gfPow(b, 254))
    }

    private fun encodeBase32(bytes: ByteArray): String {
        val output = StringBuilder(ENCODED_LENGTH)
        var buffer = 0
        var bits = 0
        for (byte in bytes) {
            buffer = (buffer shl 8) or (byte.toInt() and 0xFF)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                output.append(ALPHABET[(buffer shr bits) and 0x1F])
            }
            buffer = buffer and ((1 shl bits) - 1)
        }
        if (bits > 0) output.append(ALPHABET[(buffer shl (5 - bits)) and 0x1F])
        return output.toString()
    }

    private fun decodeBase32(text: String): ByteArray? {
        val output = ByteArray(PAYLOAD_BYTES)
        var index = 0
        var buffer = 0
        var bits = 0
        for (char in text) {
            val value = ALPHABET.indexOf(char)
            if (value < 0) return null
            buffer = (buffer shl 5) or value
            bits += 5
            if (bits >= 8) {
                bits -= 8
                output[index++] = (buffer shr bits).toByte()
                buffer = buffer and ((1 shl bits) - 1)
            }
        }
        return if (index == PAYLOAD_BYTES) output else null
    }
}
