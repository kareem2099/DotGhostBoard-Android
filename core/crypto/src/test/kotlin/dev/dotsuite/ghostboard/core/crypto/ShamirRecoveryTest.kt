package dev.dotsuite.ghostboard.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShamirRecoveryTest {
    @Test
    fun anyTwoOfThreeShardsReconstructExactRecoveryKeyAndUnlockDgbrBackup() {
        val original = RecoveryKey.generate()
        val originalDisplay = original.display()
        val originalKek = original.kek()
        val shards = ShamirRecovery.split(original)

        assertEquals(3, shards.size)
        assertEquals(listOf(1, 2, 3), shards.map { it.index })
        // Each shard code must differ from every other shard and from the original key.
        assertNotEquals(shards[0].code, shards[1].code)
        assertNotEquals(shards[1].code, shards[2].code)
        assertNotEquals(shards[0].code, originalDisplay)

        // All 3 combinations (1,2), (1,3), (2,3) and reversed order must reconstruct identically.
        val pairs = listOf(
            shards[0].payload to shards[1].payload,
            shards[0].payload to shards[2].payload,
            shards[1].payload to shards[2].payload,
            shards[2].payload to shards[0].payload,
        )
        for ((a, b) in pairs) {
            val result = ShamirRecovery.combine(a, b)
            assertTrue("Expected success for pair", result is ShardCombineResult.Success)
            val recovered = (result as ShardCombineResult.Success).key
            assertEquals(originalDisplay, recovered.display())
            assertArrayEquals(originalKek, recovered.kek())
            recovered.clear()
        }

        // End-to-end: reconstruct from shards (2, 3) and decrypt a DGBR backup!
        val rootKey = KeyHierarchy.newRootKey()
        val salt = KeyHierarchy.newSalt()
        val pwKek = KeyHierarchy.passwordKek("correct-horse-battery", salt)
        val slots = KeySlots(
            salt = salt,
            password = KeyHierarchy.wrap(rootKey, pwKek, KeySlot.PASSWORD),
            recovery = KeyHierarchy.wrap(rootKey, originalKek, KeySlot.RECOVERY),
            recoveryConfirmed = true,
        )
        pwKek.fill(0)
        val items = listOf(VaultBackupItem("Root CA", "key", "super-secret-pem", emptyList(), null))
        val clips = listOf(VaultBackupClip("ssh admin@10.0.0.1"))
        val backupBytes = VaultBackup.createRecoveryV3(items, clips, rootKey, slots)

        // Verify root-key integrity check + short fingerprint
        val verified = VaultBackup.verifyRecoveryWithRootKey(backupBytes, rootKey)
        assertEquals(items, verified.items)
        assertEquals(clips, verified.pinnedClips)
        assertTrue(VaultBackup.shortFingerprint(backupBytes).matches(Regex("[0-9A-F]{4} · [0-9A-F]{4}")))

        val combined = ShamirRecovery.combine(shards[1].payload, shards[2].payload) as ShardCombineResult.Success
        val unlocked = VaultBackup.openBundle(backupBytes, combined.key.display())
        assertEquals(items, unlocked.items)
        assertEquals(clips, unlocked.pinnedClips)

        combined.key.clear()
        original.clear()
        originalKek.fill(0)
        rootKey.fill(0)
    }

    @Test
    fun duplicateAndCorruptedShardsAreRejected() {
        val key = RecoveryKey.generate()
        val shards = ShamirRecovery.split(key)
        key.clear()

        val dup = ShamirRecovery.combine(shards[0].payload, shards[0].payload)
        assertEquals(ShardCombineResult.Failure(ShardCombineError.DUPLICATE_INDEX), dup)

        // Flip one character in shard 1 -> checksum must fail.
        val badChar = if (shards[0].code.last() == 'A') 'B' else 'A'
        val corrupted = "${ShamirRecovery.SHARD_PREFIX}1:${shards[0].code.dropLast(1)}$badChar"
        assertFalse(ShamirRecovery.isValidShard(corrupted))
        assertEquals(
            ShardCombineResult.Failure(ShardCombineError.INVALID_SHARD),
            ShamirRecovery.combine(corrupted, shards[1].payload),
        )
    }
}
