package dev.dotsuite.ghostboard.core.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class VaultBackupV3Test {
    private fun createSlotsAndRoot(password: String): Triple<ByteArray, KeySlots, String> {
        val rootKey = KeyHierarchy.newRootKey()
        val salt = KeyHierarchy.newSalt()
        val pwKek = KeyHierarchy.passwordKek(password, salt)
        val pwSlot = KeyHierarchy.wrap(rootKey, pwKek, KeySlot.PASSWORD)
        pwKek.fill(0)

        val recovery = RecoveryKey.generate()
        val recoveryDisplay = recovery.display()
        val rkKek = recovery.kek()
        val rkSlot = KeyHierarchy.wrap(rootKey, rkKek, KeySlot.RECOVERY)
        rkKek.fill(0)
        recovery.clear()

        return Triple(rootKey, KeySlots(salt, pwSlot, rkSlot, recoveryConfirmed = true), recoveryDisplay)
    }

    @Test
    fun v3BackupUnlocksWithMasterPasswordOrRecoveryKeyOrQr() {
        val password = "correct-horse-battery-staple"
        val (rootKey, slots, recoveryDisplay) = createSlotsAndRoot(password)
        val items = listOf(
            VaultBackupItem("GitHub PAT", "token", "ghp_example1234567890", listOf("old_tok"), "2027-01-01T23:59:59Z"),
            VaultBackupItem("Server SSH", "key", "-----BEGIN KEY-----\nabc\n-----END KEY-----", emptyList(), null),
        )
        val clips = listOf(
            VaultBackupClip("ssh deploy@10.0.0.42"),
            VaultBackupClip("https://dotsuite.dev/en"),
        )

        val bytes = VaultBackup.createRecoveryV3(items, clips, rootKey, slots)
        rootKey.fill(0)

        // 1. Unlock with Master Password
        val fromPassword = VaultBackup.openBundle(bytes, password)
        assertEquals(1, fromPassword.formatVersion)
        assertEquals(items, fromPassword.items)
        assertEquals(clips, fromPassword.pinnedClips)

        // 2. Unlock with typed Recovery Key
        val fromRecovery = VaultBackup.openBundle(bytes, recoveryDisplay)
        assertEquals(items, fromRecovery.items)
        assertEquals(clips, fromRecovery.pinnedClips)

        // 3. Unlock with scanned QR Recovery Kit payload (`DGBK1:...`)
        val fromQr = VaultBackup.openBundle(bytes, "${RecoveryKey.QR_PREFIX}$recoveryDisplay")
        assertEquals(items, fromQr.items)
        assertEquals(clips, fromQr.pinnedClips)
    }

    @Test
    fun v3RejectsWrongSecretsAndTamperedHeader() {
        val password = "correct-horse-battery-staple"
        val (rootKey, slots, _) = createSlotsAndRoot(password)
        val bytes = VaultBackup.createRecoveryV3(
            items = listOf(VaultBackupItem("Mail", "password", "s3cr3t!", emptyList(), null)),
            pinnedClips = emptyList(),
            rootKey = rootKey,
            slots = slots,
        )
        rootKey.fill(0)

        val wrongPw = assertThrows(VaultBackupException::class.java) {
            VaultBackup.openBundle(bytes, "wrong-password-1234")
        }
        assertEquals(VaultBackupError.AUTH_FAILED, wrongPw.error)

        val wrongRecovery = RecoveryKey.generate().display()
        val wrongRk = assertThrows(VaultBackupException::class.java) {
            VaultBackup.openBundle(bytes, wrongRecovery)
        }
        assertEquals(VaultBackupError.AUTH_FAILED, wrongRk.error)

        // Tampering a byte in the ciphertext must fail GCM authentication.
        val tampered = bytes.copyOf()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()
        val authErr = assertThrows(VaultBackupException::class.java) {
            VaultBackup.openBundle(tampered, password)
        }
        assertEquals(VaultBackupError.AUTH_FAILED, authErr.error)
    }

    @Test
    fun recoveryQrParserHandlesPrefixAndRejectsGarbage() {
        val key = RecoveryKey.generate()
        val qr = key.qrPayload()
        assertNotNull(RecoveryKey.parseQrOrText(qr))
        assertNotNull(RecoveryKey.parseQrOrText(key.display()))
        assertNull(RecoveryKey.parseQrOrText("DGB1:A0779FED773B33F521B21AB9704610D5:1893499200"))
        key.clear()
    }

    @Test
    fun v2BackupsStillOpenCleanlyThroughOpenBundle() {
        val items = listOf(VaultBackupItem("Legacy", "generic", "hello-world", emptyList(), null))
        val v2 = VaultBackup.create(items, "another-long-passphrase")
        val bundle = VaultBackup.openBundle(v2, "another-long-passphrase")
        assertEquals(2, bundle.formatVersion)
        assertEquals(items, bundle.items)
        assertEquals(emptyList<VaultBackupClip>(), bundle.pinnedClips)
    }
}
