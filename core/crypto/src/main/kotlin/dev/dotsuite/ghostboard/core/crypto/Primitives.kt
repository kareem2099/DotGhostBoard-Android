package dev.dotsuite.ghostboard.core.crypto

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.KeyParameter

const val KEY_SIZE = 32
const val GCM_NONCE_SIZE = 12
const val GCM_TAG_SIZE = 16
const val KDF_SALT_SIZE = 16

private const val ARGON2_MEMORY_KIB = 65_536
private const val ARGON2_ITERATIONS = 3
private const val ARGON2_LANES = 1

private val secureRandom = SecureRandom()

internal fun randomBytes(size: Int): ByteArray = ByteArray(size).also(secureRandom::nextBytes)

/** Thrown when a key is wrong or the ciphertext, nonce, or AAD was changed. */
class AuthenticationFailedException(cause: Throwable) : Exception("Authentication failed.", cause)

object PasswordKdf {
    /** The only accepted Argon2id profile. It matches desktop Vault passwords and `.vault` v2. */
    fun argon2id(password: ByteArray, salt: ByteArray): ByteArray {
        require(salt.size == KDF_SALT_SIZE) { "Argon2id salt must be $KDF_SALT_SIZE bytes." }
        val parameters = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(ARGON2_MEMORY_KIB)
            .withIterations(ARGON2_ITERATIONS)
            .withParallelism(ARGON2_LANES)
            .withSalt(salt)
            .build()
        val key = ByteArray(KEY_SIZE)
        Argon2BytesGenerator().apply { init(parameters) }.generateBytes(password, key)
        return key
    }

    /** Reads legacy `.vault` v1 only. New data never uses this. */
    internal fun legacyPbkdf2(password: ByteArray, salt: ByteArray): ByteArray {
        val generator = PKCS5S2ParametersGenerator(SHA256Digest())
        generator.init(password, salt, LEGACY_PBKDF2_ITERATIONS)
        return (generator.generateDerivedParameters(KEY_SIZE * 8) as KeyParameter).key
    }

    private const val LEGACY_PBKDF2_ITERATIONS = 100_000
}

object Hkdf {
    fun sha256(inputKey: ByteArray, info: ByteArray, length: Int = KEY_SIZE, salt: ByteArray? = null): ByteArray {
        val output = ByteArray(length)
        HKDFBytesGenerator(SHA256Digest()).apply {
            init(HKDFParameters(inputKey, salt, info))
        }.generateBytes(output, 0, length)
        return output
    }
}

object AesGcm {
    fun seal(
        key: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray? = null,
        nonce: ByteArray = randomBytes(GCM_NONCE_SIZE),
    ): ByteArray {
        val cipher = cipher(Cipher.ENCRYPT_MODE, key, nonce, aad)
        return cipher.doFinal(plaintext)
    }

    fun open(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray? = null): ByteArray =
        try {
            cipher(Cipher.DECRYPT_MODE, key, nonce, aad).doFinal(ciphertext)
        } catch (error: GeneralSecurityException) {
            throw AuthenticationFailedException(error)
        }

    /** Desktop token format: URL-safe base64 of `[nonce][ciphertext][tag]`. */
    fun sealToken(key: ByteArray, plaintext: String, aad: ByteArray? = null): String {
        val nonce = randomBytes(GCM_NONCE_SIZE)
        val sealed = seal(key, plaintext.toByteArray(Charsets.UTF_8), aad, nonce)
        return Base64.getUrlEncoder().encodeToString(nonce + sealed)
    }

    fun openToken(key: ByteArray, token: String, aad: ByteArray? = null): String {
        val raw = try {
            Base64.getUrlDecoder().decode(token)
        } catch (error: IllegalArgumentException) {
            throw AuthenticationFailedException(error)
        }
        if (raw.size < GCM_NONCE_SIZE + GCM_TAG_SIZE) {
            throw AuthenticationFailedException(IllegalArgumentException("Token is too short."))
        }
        val plaintext = open(
            key,
            raw.copyOfRange(0, GCM_NONCE_SIZE),
            raw.copyOfRange(GCM_NONCE_SIZE, raw.size),
            aad,
        )
        return plaintext.toString(Charsets.UTF_8)
    }

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, aad: ByteArray?): Cipher {
        require(key.size == KEY_SIZE) { "AES key must be $KEY_SIZE bytes." }
        require(nonce.size == GCM_NONCE_SIZE) { "GCM nonce must be $GCM_NONCE_SIZE bytes." }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_SIZE * 8, nonce))
            aad?.let(::updateAAD)
        }
    }
}
