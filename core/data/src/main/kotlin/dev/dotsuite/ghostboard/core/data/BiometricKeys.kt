package dev.dotsuite.ghostboard.core.data

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The Keystore key behind biometric unlock. It can only be used after a strong biometric
 * prompt for that specific cipher, and adding a new fingerprint destroys it.
 */
internal class BiometricKeys {
    private val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    /** @return null if a key can't be created, for example with no enrolled biometric. */
    fun encryptCipher(): Cipher? {
        delete()
        return initCipher { it.init(Cipher.ENCRYPT_MODE, createKey()) }
    }

    /** @return null if the key has been invalidated or no longer exists. */
    fun decryptCipher(iv: ByteArray): Cipher? {
        val key = keyStore.getKey(ALIAS, null) as? SecretKey ?: return null
        return initCipher { it.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv)) }
    }

    fun delete() {
        if (keyStore.containsAlias(ALIAS)) keyStore.deleteEntry(ALIAS)
    }

    private fun initCipher(init: (Cipher) -> Unit): Cipher? {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        return try {
            init(cipher)
            cipher
        } catch (_: GeneralSecurityException) {
            // Includes an invalidated key, and no enrolled biometric when creating one.
            null
        } catch (_: ProviderException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun createKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(KEY_BITS)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .setUnlockedDeviceRequired(true)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                } else {
                    setUserAuthenticationValidityDurationSeconds(-1)
                }
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "dotghostboard_biometric_kek_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BITS = 256
        const val TAG_BITS = 128
    }
}
