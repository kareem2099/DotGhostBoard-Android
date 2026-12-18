package dev.dotsuite.ghostboard.core.crypto

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters

/**
 * Lets a locked app write items it can't read back.
 *
 * The locked side holds only the public key, so a stolen phone's queue stays unreadable.
 * Layout: `[ephemeral public key][nonce][ciphertext][tag]`.
 */
object SealedBox {
    const val KEY_SIZE_X25519 = 32

    private const val INFO = "dotghostboard:android:sealed-box:v1"
    private const val OVERHEAD = KEY_SIZE_X25519 + GCM_NONCE_SIZE + GCM_TAG_SIZE

    /** Derives the public key for a 32-byte private key, such as one derived from the RootKey. */
    fun publicKey(privateKey: ByteArray): ByteArray =
        X25519PrivateKeyParameters(privateKey, 0).generatePublicKey().encoded

    fun seal(recipientPublicKey: ByteArray, plaintext: ByteArray): ByteArray {
        val ephemeralPrivate = randomBytes(KEY_SIZE_X25519)
        val ephemeralPublic = publicKey(ephemeralPrivate)
        val key = sharedKey(ephemeralPrivate, recipientPublicKey, ephemeralPublic, recipientPublicKey)
        ephemeralPrivate.fill(0)
        val nonce = randomBytes(GCM_NONCE_SIZE)
        try {
            return ephemeralPublic + nonce + AesGcm.seal(key, plaintext, ephemeralPublic, nonce)
        } finally {
            key.fill(0)
        }
    }

    /** @throws AuthenticationFailedException if the key is wrong or the data was changed. */
    fun open(recipientPrivateKey: ByteArray, sealed: ByteArray): ByteArray {
        if (sealed.size < OVERHEAD) throw AuthenticationFailedException(IllegalArgumentException("Too short."))
        val ephemeralPublic = sealed.copyOfRange(0, KEY_SIZE_X25519)
        val nonce = sealed.copyOfRange(KEY_SIZE_X25519, KEY_SIZE_X25519 + GCM_NONCE_SIZE)
        val ciphertext = sealed.copyOfRange(KEY_SIZE_X25519 + GCM_NONCE_SIZE, sealed.size)
        val key = sharedKey(recipientPrivateKey, ephemeralPublic, ephemeralPublic, publicKey(recipientPrivateKey))
        try {
            return AesGcm.open(key, nonce, ciphertext, ephemeralPublic)
        } finally {
            key.fill(0)
        }
    }

    private fun sharedKey(
        privateKey: ByteArray,
        peerPublic: ByteArray,
        ephemeralPublic: ByteArray,
        recipientPublic: ByteArray,
    ): ByteArray {
        val shared = ByteArray(KEY_SIZE_X25519)
        val agreement = X25519Agreement().apply { init(X25519PrivateKeyParameters(privateKey, 0)) }
        val succeeded = try {
            agreement.calculateAgreement(X25519PublicKeyParameters(peerPublic, 0), shared, 0)
            true
        } catch (_: IllegalStateException) {
            // BouncyCastle rejects low-order public keys, which an attacker could supply.
            false
        }
        if (!succeeded) throw AuthenticationFailedException(IllegalArgumentException("Invalid public key."))
        try {
            return Hkdf.sha256(shared, INFO.toByteArray(Charsets.US_ASCII), salt = ephemeralPublic + recipientPublic)
        } finally {
            shared.fill(0)
        }
    }
}
