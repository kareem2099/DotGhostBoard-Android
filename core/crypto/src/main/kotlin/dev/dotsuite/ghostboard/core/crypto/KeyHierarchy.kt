package dev.dotsuite.ghostboard.core.crypto

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Base64

/** The ways a RootKey can be unlocked. Each is cryptographically separated by its AAD. */
enum class KeySlot(internal val label: String) {
    PASSWORD("password"),
    RECOVERY("recovery"),
    BIOMETRIC("biometric"),
}

/** Keys derived from the RootKey. Each purpose has its own HKDF domain. */
enum class KeyPurpose(internal val info: String) {
    DATABASE("dotghostboard:android:database:v1"),
    VAULT("dotghostboard:android:vault:v1"),
    CAPTURE("dotghostboard:android:capture:v1"),
}

/** `[nonce][ciphertext][tag]` protecting a RootKey. */
class WrappedKey(val bytes: ByteArray) {
    fun encoded(): String = Base64.getEncoder().encodeToString(bytes)

    companion object {
        fun decode(encoded: String) = WrappedKey(Base64.getDecoder().decode(encoded))
    }
}

object KeyHierarchy {
    const val MIN_PASSWORD_LENGTH = 12

    fun newRootKey(): ByteArray = randomBytes(KEY_SIZE)

    fun newSalt(): ByteArray = randomBytes(KDF_SALT_SIZE)

    fun isAcceptablePassword(password: String): Boolean =
        password.isNotBlank() && password.codePointCount(0, password.length) >= MIN_PASSWORD_LENGTH

    /** NFC first, so the same visible password unlocks after a keyboard change. */
    fun passwordKek(password: String, salt: ByteArray): ByteArray {
        val bytes = Normalizer.normalize(password, Normalizer.Form.NFC).toByteArray(Charsets.UTF_8)
        try {
            return PasswordKdf.argon2id(bytes, salt)
        } finally {
            bytes.fill(0)
        }
    }

    fun derive(rootKey: ByteArray, purpose: KeyPurpose): ByteArray =
        Hkdf.sha256(rootKey, purpose.info.toByteArray(Charsets.US_ASCII))

    fun wrap(rootKey: ByteArray, kek: ByteArray, slot: KeySlot): WrappedKey {
        require(rootKey.size == KEY_SIZE) { "RootKey must be $KEY_SIZE bytes." }
        val nonce = randomBytes(GCM_NONCE_SIZE)
        return WrappedKey(nonce + AesGcm.seal(kek, rootKey, slotAad(slot), nonce))
    }

    /** @throws AuthenticationFailedException if the KEK or the slot is wrong. */
    fun unwrap(wrapped: WrappedKey, kek: ByteArray, slot: KeySlot): ByteArray {
        val bytes = wrapped.bytes
        if (bytes.size != GCM_NONCE_SIZE + KEY_SIZE + GCM_TAG_SIZE) {
            throw AuthenticationFailedException(IllegalArgumentException("Invalid wrapped key size."))
        }
        return AesGcm.open(
            kek,
            bytes.copyOfRange(0, GCM_NONCE_SIZE),
            bytes.copyOfRange(GCM_NONCE_SIZE, bytes.size),
            slotAad(slot),
        )
    }

    /** AAD for a slot wrapped outside this class, such as by an Android Keystore cipher. */
    fun slotAad(slot: KeySlot): ByteArray =
        "dotghostboard:android:keyslot:v1:${slot.label}".toByteArray(Charsets.US_ASCII)
}

/**
 * The offline way back in after a forgotten password.
 *
 * 160 random bits plus a 16-bit checksum, in Crockford base32 and groups of 4, so typing
 * mistakes are reported as typos rather than as a wrong key. The value is never stored.
 */
class RecoveryKey private constructor(private val secret: ByteArray) {
    /** The value shown to the user, such as `3F7K-...`. */
    fun display(): String = encode(secret + checksum(secret)).chunked(GROUP_SIZE).joinToString("-")

    /** Payload encoded inside the Emergency Recovery Sheet QR code. */
    fun qrPayload(): String = "$QR_PREFIX${display()}"

    fun kek(): ByteArray = Hkdf.sha256(secret, KEK_INFO.toByteArray(Charsets.US_ASCII))

    internal fun rawSecretCopy(): ByteArray = secret.copyOf()

    fun clear() = secret.fill(0)

    companion object {
        const val QR_PREFIX = "DGBK1:"
        internal const val SECRET_SIZE = 20
        private const val CHECKSUM_SIZE = 2
        private const val GROUP_SIZE = 4
        private const val ENCODED_LENGTH = 36
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private const val KEK_INFO = "dotghostboard:android:recovery-kek:v1"

        fun generate() = RecoveryKey(randomBytes(SECRET_SIZE))

        internal fun fromRawSecret(raw: ByteArray): RecoveryKey {
            require(raw.size == SECRET_SIZE) { "Recovery secret must be $SECRET_SIZE bytes." }
            return RecoveryKey(raw.copyOf())
        }

        /** Parses either a scanned `DGBK1:...` QR payload or a manually typed key. */
        fun parseQrOrText(input: String): RecoveryKey? {
            val trimmed = input.trim()
            val stripped = if (trimmed.startsWith(QR_PREFIX, ignoreCase = true)) {
                trimmed.substring(QR_PREFIX.length)
            } else {
                trimmed
            }
            return parse(stripped)
        }

        /** @return the key, or null if the input has a typo. */
        fun parse(input: String): RecoveryKey? {
            val cleaned = input.uppercase()
                .filterNot { it == '-' || it.isWhitespace() }
                .replace('O', '0')
                .replace('I', '1')
                .replace('L', '1')
            if (cleaned.length != ENCODED_LENGTH) return null
            val decoded = decode(cleaned) ?: return null
            val secret = decoded.copyOfRange(0, SECRET_SIZE)
            val expected = decoded.copyOfRange(SECRET_SIZE, SECRET_SIZE + CHECKSUM_SIZE)
            return if (MessageDigest.isEqual(checksum(secret), expected)) RecoveryKey(secret) else null
        }

        private fun checksum(secret: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(secret).copyOfRange(0, CHECKSUM_SIZE)

        private fun encode(bytes: ByteArray): String {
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

        private fun decode(text: String): ByteArray? {
            val output = ByteArray(SECRET_SIZE + CHECKSUM_SIZE)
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
            return output
        }
    }
}
