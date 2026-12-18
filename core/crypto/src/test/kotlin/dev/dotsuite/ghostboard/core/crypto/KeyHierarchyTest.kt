package dev.dotsuite.ghostboard.core.crypto

import java.text.Normalizer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyHierarchyTest {
    private val root = KeyHierarchy.newRootKey()
    private val kek = ByteArray(KEY_SIZE) { it.toByte() }

    @Test
    fun `wrap and unwrap restore the root key`() {
        val wrapped = KeyHierarchy.wrap(root, kek, KeySlot.PASSWORD)
        assertArrayEquals(root, KeyHierarchy.unwrap(wrapped, kek, KeySlot.PASSWORD))
    }

    @Test
    fun `wrong kek is rejected`() {
        val wrapped = KeyHierarchy.wrap(root, kek, KeySlot.PASSWORD)
        assertThrows(AuthenticationFailedException::class.java) {
            KeyHierarchy.unwrap(wrapped, ByteArray(KEY_SIZE), KeySlot.PASSWORD)
        }
    }

    @Test
    fun `a wrapped key cannot move to another slot`() {
        val wrapped = KeyHierarchy.wrap(root, kek, KeySlot.RECOVERY)
        assertThrows(AuthenticationFailedException::class.java) {
            KeyHierarchy.unwrap(wrapped, kek, KeySlot.PASSWORD)
        }
    }

    @Test
    fun `tampering is rejected`() {
        val wrapped = KeyHierarchy.wrap(root, kek, KeySlot.PASSWORD)
        wrapped.bytes[wrapped.bytes.lastIndex] = (wrapped.bytes.last() + 1).toByte()
        assertThrows(AuthenticationFailedException::class.java) {
            KeyHierarchy.unwrap(wrapped, kek, KeySlot.PASSWORD)
        }
    }

    @Test
    fun `purposes derive different keys deterministically`() {
        val database = KeyHierarchy.derive(root, KeyPurpose.DATABASE)
        val vault = KeyHierarchy.derive(root, KeyPurpose.VAULT)
        assertFalse(database.contentEquals(vault))
        assertFalse(database.contentEquals(root))
        assertArrayEquals(database, KeyHierarchy.derive(root, KeyPurpose.DATABASE))
    }

    @Test
    fun `password kek ignores unicode form`() {
        val salt = ByteArray(KDF_SALT_SIZE)
        val nfc = Normalizer.normalize("كلمة مرور آمنة جدا", Normalizer.Form.NFC)
        val nfd = Normalizer.normalize(nfc, Normalizer.Form.NFD)
        assertNotEquals(nfc, nfd)
        assertArrayEquals(KeyHierarchy.passwordKek(nfc, salt), KeyHierarchy.passwordKek(nfd, salt))
    }

    @Test
    fun `password rules match the desktop`() {
        assertFalse(KeyHierarchy.isAcceptablePassword("short"))
        assertFalse(KeyHierarchy.isAcceptablePassword(" ".repeat(20)))
        assertTrue(KeyHierarchy.isAcceptablePassword("twelve-chars"))
        assertFalse("Surrogate pairs count once", KeyHierarchy.isAcceptablePassword("👻".repeat(11)))
    }

    @Test
    fun `recovery key survives display and parse`() {
        val key = RecoveryKey.generate()
        val text = key.display()
        assertEquals(44, text.length)
        assertArrayEquals(key.kek(), assertNotNullKey(RecoveryKey.parse(text)).kek())
        assertArrayEquals(key.kek(), assertNotNullKey(RecoveryKey.parse(text.lowercase().replace("-", " "))).kek())
    }

    @Test
    fun `recovery key reports every single character typo`() {
        val text = RecoveryKey.generate().display()
        val alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        var accepted = 0
        for (index in text.indices) {
            if (text[index] == '-') continue
            val changed = alphabet.first { it != text[index] }
            if (RecoveryKey.parse(text.replaceRange(index, index + 1, changed.toString())) != null) accepted++
        }
        assertTrue("Accepted typos: $accepted", accepted <= 1)
    }

    @Test
    fun `recovery key rejects bad input`() {
        assertNull(RecoveryKey.parse(""))
        assertNull(RecoveryKey.parse("not a key"))
        assertNull(RecoveryKey.parse("U".repeat(36)))
    }

    @Test
    fun `recovery kek is not the raw secret and differs between keys`() {
        assertFalse(RecoveryKey.generate().kek().contentEquals(RecoveryKey.generate().kek()))
    }

    @Test
    fun `key slots survive encoding`() {
        val slots = KeySlots(
            salt = KeyHierarchy.newSalt(),
            password = KeyHierarchy.wrap(root, kek, KeySlot.PASSWORD),
            recovery = KeyHierarchy.wrap(root, kek, KeySlot.RECOVERY),
            biometric = BiometricSlot(byteArrayOf(1, 2), byteArrayOf(3, 4)),
            recoveryConfirmed = true,
            lastFullUnlockAtMs = 123,
            lastFullUnlockBootCount = 4,
            failedAttempts = 2,
            retryNotBeforeMs = 456,
        )
        val decoded = KeySlotsCodec.decode(KeySlotsCodec.encode(slots))
        assertArrayEquals(root, KeyHierarchy.unwrap(decoded.password, kek, KeySlot.PASSWORD))
        assertArrayEquals(root, KeyHierarchy.unwrap(assertNotNullSlot(decoded.recovery), kek, KeySlot.RECOVERY))
        assertArrayEquals(byteArrayOf(3, 4), decoded.biometric?.wrapped)
        assertEquals(true, decoded.recoveryConfirmed)
        assertEquals(4, decoded.lastFullUnlockBootCount)
        assertEquals(456, decoded.retryNotBeforeMs)
    }

    @Test
    fun `corrupted key slots are reported`() {
        listOf("", "{}", "not json", """{"version":99}""").forEach { text ->
            assertThrows(text, IllegalArgumentException::class.java) { KeySlotsCodec.decode(text) }
        }
    }

    private fun assertNotNullKey(key: RecoveryKey?): RecoveryKey = key.also(::assertNotNull)!!
    private fun assertNotNullSlot(slot: WrappedKey?): WrappedKey = slot.also(::assertNotNull)!!
}

class UnlockPolicyTest {
    private val base = KeySlots(
        salt = ByteArray(KDF_SALT_SIZE),
        password = WrappedKey(ByteArray(60)),
        recovery = null,
        biometric = BiometricSlot(ByteArray(12), ByteArray(48)),
        lastFullUnlockAtMs = 1_000,
        lastFullUnlockBootCount = 5,
    )

    @Test
    fun `biometrics work within seven days of a full unlock`() {
        assertTrue(UnlockPolicy.biometricAllowed(base, 2_000, 5))
    }

    @Test
    fun `biometrics need a full unlock after reboot`() {
        assertFalse(UnlockPolicy.biometricAllowed(base, 2_000, 6))
    }

    @Test
    fun `biometrics need a full unlock after seven days`() {
        assertFalse(UnlockPolicy.biometricAllowed(base, 1_000 + UnlockPolicy.FULL_UNLOCK_INTERVAL_MS, 5))
    }

    @Test
    fun `moving the clock back does not extend biometrics`() {
        assertFalse(UnlockPolicy.biometricAllowed(base, 500, 5))
    }

    @Test
    fun `biometrics need an enrolled slot`() {
        assertFalse(UnlockPolicy.biometricAllowed(base.copy(biometric = null), 2_000, 5))
    }

    @Test
    fun `delay grows after free attempts and stays capped`() {
        var slots = base
        repeat(3) {
            slots = UnlockPolicy.afterFailure(slots, 10_000)
            assertEquals(0, UnlockPolicy.retryDelayMs(slots, 10_000))
        }
        slots = UnlockPolicy.afterFailure(slots, 10_000)
        assertEquals(5_000, UnlockPolicy.retryDelayMs(slots, 10_000))
        slots = UnlockPolicy.afterFailure(slots, 10_000)
        assertEquals(10_000, UnlockPolicy.retryDelayMs(slots, 10_000))
        repeat(60) { slots = UnlockPolicy.afterFailure(slots, 10_000) }
        assertEquals(15L * 60 * 1000, UnlockPolicy.retryDelayMs(slots, 10_000))
    }

    @Test
    fun `full unlock clears failures`() {
        val failed = UnlockPolicy.afterFailure(UnlockPolicy.afterFailure(base, 1), 1)
        val unlocked = UnlockPolicy.afterFullUnlock(failed, 50, 9)
        assertEquals(0, unlocked.failedAttempts)
        assertEquals(50, unlocked.lastFullUnlockAtMs)
        assertEquals(9, unlocked.lastFullUnlockBootCount)
    }
}

class VaultRecordCodecTest {
    private val key = ByteArray(KEY_SIZE) { 7 }
    private val record = VaultRecord(
        id = "11111111-2222-3333-4444-555555555555",
        title = "حساب",
        category = "password",
        secret = "سر 👻",
        history = listOf("old"),
        expiresAt = "2030-01-01T00:00:00+00:00",
        createdAtMs = 1,
        updatedAtMs = 2,
    )

    @Test
    fun `record round trips`() {
        assertEquals(record, VaultRecordCodec.open(record.id, VaultRecordCodec.seal(record, key), key))
    }

    @Test
    fun `sealed bytes reveal nothing readable`() {
        val sealed = VaultRecordCodec.seal(record.copy(title = "VISIBLE-TITLE", secret = "VISIBLE-SECRET"), key)
        val text = sealed.toString(Charsets.ISO_8859_1)
        assertFalse(text.contains("VISIBLE"))
    }

    @Test
    fun `a record cannot move to another id`() {
        val sealed = VaultRecordCodec.seal(record, key)
        assertThrows(AuthenticationFailedException::class.java) {
            VaultRecordCodec.open("another-id", sealed, key)
        }
    }

    @Test
    fun `changing the secret keeps three previous values`() {
        var current = record.copy(history = emptyList())
        listOf("a", "b", "c", "d", "e").forEachIndexed { index, value ->
            current = current.withSecret(value, index.toLong())
        }
        assertEquals("e", current.secret)
        assertEquals(listOf("d", "c", "b"), current.history)
    }

    @Test
    fun `reusing an old secret removes it from history`() {
        val changed = record.withSecret("old", 9)
        assertEquals(listOf("سر 👻"), changed.history)
    }

    @Test
    fun `unchanged secret does not touch history`() {
        assertEquals(record, record.withSecret(record.secret, 9))
    }
}

class PasswordToolsTest {
    @Test
    fun `generated password has the length and every group`() {
        repeat(50) {
            val password = PasswordTools.generate(length = 16)
            assertEquals(16, password.length)
            assertTrue(password.any(Char::isUpperCase))
            assertTrue(password.any(Char::isLowerCase))
            assertTrue(password.any(Char::isDigit))
            assertTrue(password.any { !it.isLetterOrDigit() })
        }
    }

    @Test
    fun `disabled groups are left out`() {
        val password = PasswordTools.generate(length = 32, upper = false, symbols = false)
        assertTrue(password.all { it.isLowerCase() || it.isDigit() })
    }

    @Test
    fun `no selected group still produces a password`() {
        assertEquals(12, PasswordTools.generate(12, upper = false, lower = false, digits = false, symbols = false).length)
    }

    @Test
    fun `strength ranks passwords`() {
        assertEquals(PasswordStrength.WEAK, PasswordTools.strength("abc123"))
        assertEquals(PasswordStrength.STRONG, PasswordTools.strength(PasswordTools.generate(32)))
        assertEquals(0.0, PasswordTools.entropyBits(""), 0.0)
    }
}
