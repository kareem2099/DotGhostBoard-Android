package dev.dotsuite.ghostboard.core.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.dotsuite.ghostboard.core.crypto.VaultBackupItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LockManagerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var now = 1_000_000L
    private lateinit var manager: LockManager

    @Before
    fun setUp() {
        context.getSharedPreferences("ghost_settings", Context.MODE_PRIVATE).edit().clear().commit()
        LockManager.wipeForTest(context)
        manager = LockManager(context, clock = { now })
    }

    @After
    fun tearDown() {
        manager.lock()
        LockManager.wipeForTest(context)
    }

    @Test
    fun setupRequiresRecoveryKitBeforeUnlocked() = runBlocking<Unit> {
        assertEquals(LockState.NOT_SET_UP, manager.state.value)
        assertTrue(manager.setUp(PASSWORD))
        assertEquals(LockState.RECOVERY_KIT_REQUIRED, manager.state.value)
        assertTrue(manager.confirmRecoveryKit(manager.newRecoveryKit()))
        assertEquals(LockState.UNLOCKED, manager.state.value)
    }

    @Test
    fun unconfirmedKitIsRequiredAgainAfterRestart() = runBlocking<Unit> {
        manager.setUp(PASSWORD)
        manager.lock()
        val restarted = LockManager(context, clock = { now })
        assertEquals(LockState.LOCKED, restarted.state.value)
        assertEquals(UnlockResult.Success, restarted.unlockWithPassword(PASSWORD))
        assertEquals(LockState.RECOVERY_KIT_REQUIRED, restarted.state.value)
        restarted.lock()
    }

    @Test
    fun recordsSurviveLockAndWrongPasswordIsRejected() = runBlocking<Unit> {
        unlockedManager()
        val repository = checkNotNull(manager.repository.value)
        assertTrue(repository.save(repository.newRecord("Title", "password", "the-secret", null)))
        manager.lock()
        assertNull(manager.repository.value)
        assertEquals(LockState.LOCKED, manager.state.value)

        assertEquals(UnlockResult.WrongPassword, manager.unlockWithPassword("wrong-password-value"))
        assertEquals(LockState.LOCKED, manager.state.value)

        assertEquals(UnlockResult.Success, manager.unlockWithPassword(PASSWORD))
        val loaded = checkNotNull(manager.repository.value).records.value
        assertEquals("the-secret", loaded.single().secret)
    }

    @Test
    fun repeatedFailuresForceAWaitAndSuccessClearsThem() = runBlocking<Unit> {
        unlockedManager()
        manager.lock()
        repeat(4) { assertEquals(UnlockResult.WrongPassword, manager.unlockWithPassword("wrong-password-value")) }
        val wait = manager.unlockWithPassword(PASSWORD)
        assertEquals(UnlockResult.Wait(5_000), wait)
        now += 5_000
        assertEquals(UnlockResult.Success, manager.unlockWithPassword(PASSWORD))
        manager.lock()
        assertEquals(UnlockResult.WrongPassword, manager.unlockWithPassword("wrong-password-value"))
    }

    @Test
    fun databaseFileIsEncrypted() = runBlocking<Unit> {
        unlockedManager()
        val repository = checkNotNull(manager.repository.value)
        repository.save(repository.newRecord("VISIBLE-TITLE", "password", "VISIBLE-SECRET", null))
        manager.lock()

        val path = context.getDatabasePath("ghost.db")
        val bytes = path.readBytes()
        assertTrue(bytes.isNotEmpty())
        val text = bytes.toString(Charsets.ISO_8859_1)
        assertFalse(text.contains("VISIBLE"))
        assertFalse(text.contains("SQLite format 3"))
        assertFalse(text.contains("vault_items"))
        assertThrows(SQLiteException::class.java) {
            SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READONLY).use {
                it.rawQuery("SELECT * FROM vault_items", null).close()
            }
        }
    }

    @Test
    fun recoveryKitRestoresAccessAndRequiresNewPasswordAndKit() = runBlocking<Unit> {
        manager.setUp(PASSWORD)
        val kit = manager.newRecoveryKit()
        val display = kit.display
        manager.confirmRecoveryKit(kit)
        val repository = checkNotNull(manager.repository.value)
        repository.save(repository.newRecord("Title", "note", "kept", null))
        manager.lock()

        assertEquals(RecoveryResult.TYPO, manager.unlockWithRecovery("not-a-key"))
        val other = manager.newRecoveryKit().display
        assertEquals(RecoveryResult.WRONG_KEY, manager.unlockWithRecovery(other))
        assertEquals(RecoveryResult.SUCCESS, manager.unlockWithRecovery(display))
        assertEquals(LockState.PASSWORD_RESET_REQUIRED, manager.state.value)

        assertTrue(manager.resetPassword(NEW_PASSWORD))
        assertEquals(LockState.RECOVERY_KIT_REQUIRED, manager.state.value)
        manager.confirmRecoveryKit(manager.newRecoveryKit())
        assertEquals("kept", checkNotNull(manager.repository.value).records.value.single().secret)
        manager.lock()

        assertEquals(UnlockResult.WrongPassword, manager.unlockWithPassword(PASSWORD))
        assertEquals(UnlockResult.Success, manager.unlockWithPassword(NEW_PASSWORD))
        manager.lock()
        assertEquals("The old kit is replaced", RecoveryResult.WRONG_KEY, manager.unlockWithRecovery(display))
    }

    @Test
    fun abandonedNewKitLeavesTheOldOneWorking() = runBlocking<Unit> {
        manager.setUp(PASSWORD)
        val kit = manager.newRecoveryKit()
        val display = kit.display
        manager.confirmRecoveryKit(kit)
        manager.newRecoveryKit()
        manager.lock()
        assertEquals(RecoveryResult.SUCCESS, manager.unlockWithRecovery(display))
    }

    @Test
    fun changePasswordChecksCurrentAndKeepsData() = runBlocking<Unit> {
        unlockedManager()
        val repository = checkNotNull(manager.repository.value)
        repository.save(repository.newRecord("Title", "note", "kept", null))
        assertFalse(manager.changePassword("wrong-password-value", NEW_PASSWORD))
        assertTrue(manager.changePassword(PASSWORD, NEW_PASSWORD))
        manager.lock()
        assertEquals(UnlockResult.WrongPassword, manager.unlockWithPassword(PASSWORD))
        assertEquals(UnlockResult.Success, manager.unlockWithPassword(NEW_PASSWORD))
        assertEquals("kept", checkNotNull(manager.repository.value).records.value.single().secret)
    }

    @Test
    fun writesAfterLockReportFailureInsteadOfCrashing() = runBlocking<Unit> {
        unlockedManager()
        val repository = checkNotNull(manager.repository.value)
        val record = repository.newRecord("Title", "note", "value", null)
        manager.lock()
        assertFalse(repository.save(record))
        assertFalse(repository.delete(record.id))
        assertNull(repository.import(emptyList()))
    }

    @Test
    fun missingSlotsPreserveDatabaseAndPendingCopies() = runBlocking<Unit> {
        unlockedManager()
        manager.lock()
        assertTrue(manager.store(CapturedItem.Clip("note waiting for unlock")))
        val database = context.getDatabasePath(GhostDatabase.FILE_NAME)
        val bytes = database.readBytes()
        val pending = java.io.File(context.noBackupFilesDir, "capture_queue").listFiles()!!.single()
        val queued = pending.readBytes()
        val slots = java.io.File(context.noBackupFilesDir, "keyslots.json")
        assertTrue(slots.delete())
        manager.reload()
        assertEquals(LockState.CORRUPTED, manager.state.value)
        assertFalse(manager.setUp(PASSWORD))
        assertFalse(slots.exists())
        org.junit.Assert.assertArrayEquals(bytes, database.readBytes())
        assertTrue(context.deleteDatabase(GhostDatabase.FILE_NAME))
        val restarted = LockManager(context)
        assertEquals(LockState.CORRUPTED, restarted.state.value)
        assertFalse(restarted.setUp(PASSWORD))
        org.junit.Assert.assertArrayEquals(queued, pending.readBytes())
    }

    @Test
    fun fullQueueReportsFailureAndSameCopyCanBeRetried() = runBlocking<Unit> {
        unlockedManager()
        manager.lock()
        val queue = java.io.File(context.noBackupFilesDir, "capture_queue").apply { mkdirs() }
        val placeholders = (1..500).map { java.io.File(queue, "reserved-$it").apply { createNewFile() } }
        var failures = 0
        val center = CaptureCenter(manager, GhostSettings(context)) { failures++ }
        suspend fun capture(): CaptureResult {
            val result = CompletableDeferred<CaptureResult>()
            center.clipSeen("an ordinary note to keep", false, "Clipboard") { result.complete(it) }
            return withTimeout(10_000) { result.await() }
        }
        assertEquals(CaptureResult.FAILED, capture())
        assertEquals(1, failures)
        placeholders.forEach { assertTrue(it.delete()) }
        assertEquals(CaptureResult.SAVED, capture())
        assertEquals(UnlockResult.Success, manager.unlockWithPassword(PASSWORD))
        assertEquals("an ordinary note to keep", manager.history.value!!.items.value.single().text)
    }

    @Test
    fun corruptedSlotsAreReportedAndNotDeleted() {
        val file = java.io.File(context.noBackupFilesDir, "keyslots.json")
        file.writeText("not json")
        val restarted = LockManager(context, clock = { now })
        assertEquals(LockState.CORRUPTED, restarted.state.value)
        assertEquals("not json", file.readText())
    }

    @Test
    fun importMergesLikeTheDesktop() = runBlocking<Unit> {
        unlockedManager()
        val repository = checkNotNull(manager.repository.value)
        val first = VaultBackupItem(" Mail ", "password", "secret-1", listOf("old", "", "secret-1", "a", "b", "c"), "2030-01-01")
        val items = listOf(
            first,
            first.copy(title = "mail"),
            first.copy(secret = "secret-2"),
            VaultBackupItem("", "generic", "no title", emptyList(), null),
            VaultBackupItem("No secret", "generic", "", emptyList(), null),
        )
        assertEquals(ImportResult(imported = 2, skipped = 3), repository.import(items))
        val record = repository.records.value.first { it.secret == "secret-1" }
        assertEquals("Mail", record.title)
        assertEquals(listOf("old", "a", "b"), record.history)
        assertEquals("2030-01-01", record.expiresAt)
        assertEquals(ImportResult(imported = 0, skipped = 5), repository.import(items))
        assertNotNull(repository.exportItems().firstOrNull { it.secret == "secret-2" })
    }

    @Test
    fun cipherUsedWithoutAPromptFailsWithoutCrashing() = runBlocking<Unit> {
        unlockedManager()
        val cipher = manager.biometricEnrollCipher()
        assumeTrue("Needs an enrolled strong biometric", cipher != null)
        assertFalse(manager.completeBiometricEnroll(checkNotNull(cipher)))
        assertFalse(manager.biometricEnabled())
        assertEquals(LockState.UNLOCKED, manager.state.value)
    }

    @Test
    fun itemsCapturedWhileLockedOpenAfterUnlock() = runBlocking<Unit> {
        unlockedManager()
        manager.lock()
        assertTrue(manager.store(CapturedItem.Clip("LOCKED-CLIP-VALUE")))
        assertTrue(manager.store(CapturedItem.VaultSecret("Chrome", "LOCKED-SECRET-VALUE")))

        val queue = java.io.File(context.noBackupFilesDir, "capture_queue")
        val files = queue.listFiles().orEmpty()
        assertEquals(2, files.size)
        files.forEach { file ->
            val text = file.readBytes().toString(Charsets.ISO_8859_1)
            assertFalse(text.contains("LOCKED"))
            assertFalse(text.contains("clip"))
        }

        assertEquals(UnlockResult.Success, manager.unlockWithPassword(PASSWORD))
        assertEquals("LOCKED-CLIP-VALUE", checkNotNull(manager.history.value).items.value.single().text)
        val saved = checkNotNull(manager.repository.value).records.value.single()
        assertEquals("Chrome", saved.title)
        assertEquals("password", saved.category)
        assertEquals("LOCKED-SECRET-VALUE", saved.secret)
        assertEquals(0, queue.listFiles().orEmpty().size)
    }

    @Test
    fun queueCannotBeReadWithAnotherVaultsKey() = runBlocking<Unit> {
        unlockedManager()
        manager.lock()
        manager.store(CapturedItem.Clip("value"))
        val queue = java.io.File(context.noBackupFilesDir, "capture_queue")
        val file = queue.listFiles().orEmpty().single()
        val changed = file.readBytes().also { it[it.lastIndex] = (it.last() + 1).toByte() }
        file.writeBytes(changed)
        assertEquals(UnlockResult.Success, manager.unlockWithPassword(PASSWORD))
        assertEquals(0, checkNotNull(manager.history.value).items.value.size)
        assertEquals(0, queue.listFiles().orEmpty().size)
    }

    @Test
    fun historyDeduplicatesPinsAndHonorsRetention() = runBlocking<Unit> {
        val small = LockManager(context, { now }, { 2 })
        small.setUp(PASSWORD)
        small.confirmRecoveryKit(small.newRecoveryKit())
        val history = checkNotNull(small.history.value)
        history.add("first https://example.com")
        now++
        history.add("second")
        now++
        history.add("first https://example.com")
        assertEquals(listOf("first https://example.com", "second"), history.items.value.map { it.text })
        assertEquals(listOf("#link"), history.items.value.first().tags)

        history.setPinned(history.items.value.last().id, true)
        now++
        history.add("third")
        now++
        history.add("fourth")
        assertEquals(listOf("second", "fourth", "third"), history.items.value.map { it.text })

        small.lock()
        assertEquals(UnlockResult.Success, small.unlockWithPassword(PASSWORD))
        val reloaded = checkNotNull(small.history.value)
        assertEquals(listOf("second", "fourth", "third"), reloaded.items.value.map { it.text })
        assertTrue(reloaded.items.value.first().pinned)

        assertTrue(reloaded.clearUnpinned())
        assertEquals(listOf("second"), reloaded.items.value.map { it.text })
        small.lock()
    }

    @Test
    fun historyIsEncryptedAtRest() = runBlocking<Unit> {
        unlockedManager()
        checkNotNull(manager.history.value).add("VISIBLE-CLIP-VALUE")
        manager.lock()
        val text = context.getDatabasePath("ghost.db").readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(text.contains("VISIBLE"))
        assertFalse(text.contains("clip_history"))
    }

    @Test
    fun acceptedOffersGoToTheVaultAndDeclinedOnesAreForgotten() = runBlocking<Unit> {
        unlockedManager()
        val settings = GhostSettings(context).apply {
            captureEnabled = true
            offerPasswords = true
            neverOfferPackages = emptySet()
        }
        val center = CaptureCenter(manager, settings)
        val vault = checkNotNull(manager.repository.value)
        val history = checkNotNull(manager.history.value)

        center.clipSeen("P@ssw0rd#Example9", false, "Clipboard")
        assertEquals("P@ssw0rd#Example9", center.offer.value?.secret)
        center.decline()
        settle()
        assertEquals("A declined secret is forgotten", 0, history.items.value.size)

        center.clipSeen("Summer2030Blue", false, "Clipboard")
        center.decline()
        waitUntil { history.items.value.size == 1 }
        assertEquals("Summer2030Blue", history.items.value.single().text)

        center.passwordTyped("typed-password", "Chrome", "com.android.chrome")
        assertEquals(0, vault.records.value.size)
        center.accept()
        waitUntil { vault.records.value.size == 1 }
        assertEquals("typed-password", vault.records.value.single().secret)
        assertNull(center.offer.value)

        center.passwordTyped("other-password", "Chrome", "com.android.chrome")
        center.neverForThisApp()
        center.passwordTyped("third-password", "Chrome", "com.android.chrome")
        assertNull(center.offer.value)
        settings.neverOfferPackages = emptySet()

        center.clipSeen("plain words", false, "Clipboard")
        waitUntil { history.items.value.size == 2 }
    }

    @Test
    fun copyingASecretAgainAsksAgainButCheckingDoesNot() = runBlocking<Unit> {
        unlockedManager()
        val settings = GhostSettings(context).apply { captureEnabled = true }
        val center = CaptureCenter(manager, settings)

        center.clipSeen("P@ssw0rd#Example9", false, "Clipboard", isNewCopy = true)
        center.decline()
        center.clipSeen("P@ssw0rd#Example9", false, "Clipboard", isNewCopy = false)
        assertNull("The keyboard re-reading the clipboard doesn't ask again", center.offer.value)
        center.clipSeen("P@ssw0rd#Example9", false, "Clipboard", isNewCopy = true)
        assertEquals("Copying it again does", "P@ssw0rd#Example9", center.offer.value?.secret)
    }

    @Test
    fun captureOffNeverStoresOrOffers() = runBlocking<Unit> {
        unlockedManager()
        val settings = GhostSettings(context).apply { captureEnabled = false }
        try {
            val center = CaptureCenter(manager, settings)
            center.clipSeen("P@ssw0rd#Example9", false, "Clipboard")
            center.clipSeen("plain words", false, "Clipboard")
            settle()
            assertNull(center.offer.value)
            assertEquals(0, checkNotNull(manager.history.value).items.value.size)
        } finally {
            settings.captureEnabled = true
        }
    }

    @Test
    fun databaseFromVersionOneMigratesAndKeepsVaultItems() = runBlocking<Unit> {
        unlockedManager()
        val repository = checkNotNull(manager.repository.value)
        repository.save(repository.newRecord("Old item", "note", "kept", null))
        manager.lock()

        // Turn the file back into version 1, which is what an existing install has.
        val root = rootKeyForTest()
        val key = dev.dotsuite.ghostboard.core.crypto.KeyHierarchy.derive(root, dev.dotsuite.ghostboard.core.crypto.KeyPurpose.DATABASE)
        val hex = key.joinToString("") { "%02x".format(it) }
        val raw = net.zetetic.database.sqlcipher.SQLiteDatabase.openDatabase(
            context.getDatabasePath("ghost.db").path,
            "x'$hex'".toByteArray(Charsets.US_ASCII),
            null,
            net.zetetic.database.sqlcipher.SQLiteDatabase.OPEN_READWRITE,
            null,
            null,
        )
        raw.execSQL("DROP TABLE clip_history")
        raw.execSQL("PRAGMA user_version = 1")
        raw.close()

        assertEquals(UnlockResult.Success, manager.unlockWithPassword(PASSWORD))
        assertEquals("kept", checkNotNull(manager.repository.value).records.value.single().secret)
        assertTrue(checkNotNull(manager.history.value).add("works after migration"))
    }

    /** Reads the RootKey back through the password slot, using only test knowledge. */
    private fun rootKeyForTest(): ByteArray {
        val slots = dev.dotsuite.ghostboard.core.crypto.KeySlotsCodec.decode(
            java.io.File(context.noBackupFilesDir, "keyslots.json").readText(),
        )
        val kek = dev.dotsuite.ghostboard.core.crypto.KeyHierarchy.passwordKek(PASSWORD, slots.salt)
        return dev.dotsuite.ghostboard.core.crypto.KeyHierarchy.unwrap(
            slots.password,
            kek,
            dev.dotsuite.ghostboard.core.crypto.KeySlot.PASSWORD,
        )
    }

    private suspend fun settle() = delay(300)

    private suspend fun waitUntil(condition: () -> Boolean) {
        repeat(100) {
            if (condition()) return
            delay(50)
        }
        assertTrue("Condition was not met in time", condition())
    }

    private suspend fun unlockedManager() {
        manager.setUp(PASSWORD)
        manager.confirmRecoveryKit(manager.newRecoveryKit())
    }

    private companion object {
        const val PASSWORD = "correct-horse-battery"
        const val NEW_PASSWORD = "another-long-password"
    }
}
