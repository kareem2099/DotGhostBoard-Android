package dev.dotsuite.ghostboard.core.data

import android.content.Context
import android.provider.Settings
import android.util.AtomicFile
import dev.dotsuite.ghostboard.core.crypto.AuthenticationFailedException
import dev.dotsuite.ghostboard.core.crypto.BiometricSlot
import dev.dotsuite.ghostboard.core.crypto.KeyHierarchy
import dev.dotsuite.ghostboard.core.crypto.KeyPurpose
import dev.dotsuite.ghostboard.core.crypto.KeySlot
import dev.dotsuite.ghostboard.core.crypto.KeySlots
import dev.dotsuite.ghostboard.core.crypto.KeySlotsCodec
import dev.dotsuite.ghostboard.core.crypto.RecoveryKey
import dev.dotsuite.ghostboard.core.crypto.SealedBox
import dev.dotsuite.ghostboard.core.crypto.UnlockPolicy
import dev.dotsuite.ghostboard.core.crypto.VaultBackupItem
import java.io.File
import java.io.FileNotFoundException
import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.crypto.Cipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

enum class LockState {
    /** No password exists yet. */
    NOT_SET_UP,
    LOCKED,

    /** The key slot file can't be read. Nothing is deleted automatically. */
    CORRUPTED,

    /** Opened with the Recovery Kit, so a new password must be chosen first. */
    PASSWORD_RESET_REQUIRED,

    /** Unlocked, but no confirmed Recovery Kit exists yet. */
    RECOVERY_KIT_REQUIRED,
    UNLOCKED,
}

sealed interface UnlockResult {
    data object Success : UnlockResult
    data object WrongPassword : UnlockResult
    data class Wait(val millis: Long) : UnlockResult

    /** The device couldn't provide the memory Argon2id needs. */
    data object OutOfMemory : UnlockResult
}

enum class RecoveryResult { SUCCESS, TYPO, WRONG_KEY }

/** A generated kit that doesn't replace the old one until the user confirms writing it down. */
class PendingRecoveryKit internal constructor(internal val key: RecoveryKey) {
    val display: String = key.display()
    val groups: List<String> = display.split('-')
}

/** Owns the unlock flows and the only in-memory copy of the RootKey. */
class LockManager(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
    private val retention: () -> Int = { GhostSettings.DEFAULT_RETENTION },
    private val onExpiry: (Map<String, Long?>, Boolean) -> Unit = { _, _ -> },
) {
    private val appContext = context.applicationContext
    private val slotFile = AtomicFile(File(appContext.noBackupFilesDir, SLOT_FILE))
    private val biometricKeys by lazy { BiometricKeys() }
    private val captureQueue = CaptureQueue(appContext)

    private val _state = MutableStateFlow(LockState.NOT_SET_UP)
    val state: StateFlow<LockState> = _state.asStateFlow()

    private val _repository = MutableStateFlow<VaultRepository?>(null)

    /** The Vault while unlocked, otherwise null. */
    val repository: StateFlow<VaultRepository?> = _repository.asStateFlow()

    private val _history = MutableStateFlow<HistoryRepository?>(null)

    /** Clipboard history while unlocked, otherwise null. */
    val history: StateFlow<HistoryRepository?> = _history.asStateFlow()

    private val sessionLock = Any()
    private var session: Session? = null
    private var lockEpoch = 0L

    private class Session(
        val rootKey: ByteArray,
        val database: GhostDatabase,
        val repository: VaultRepository,
        val history: HistoryRepository,
    )

    init {
        reload()
    }

    /** Re-reads the stored state. Only meaningful while no session is open. */
    fun reload() {
        _state.value = storedState()
    }

    private fun storedState(): LockState = try {
        when {
            readSlots() != null -> LockState.LOCKED
            listOf("", "-wal", "-shm", "-journal").any {
                appContext.getDatabasePath(GhostDatabase.FILE_NAME + it).exists()
            } -> LockState.CORRUPTED
            listOf("", ".bak", ".new").any { File(appContext.noBackupFilesDir, SLOT_FILE + it).exists() } ||
                captureQueue.hasStoredFiles() -> LockState.CORRUPTED
            else -> LockState.NOT_SET_UP
        }
    } catch (_: IllegalArgumentException) {
        LockState.CORRUPTED
    } catch (_: java.io.IOException) {
        LockState.CORRUPTED
    }

    suspend fun setUp(password: String): Boolean = withContext(Dispatchers.Default) {
        require(KeyHierarchy.isAcceptablePassword(password)) { "Password is too short." }
        val rootKey = KeyHierarchy.newRootKey()
        try {
            val salt = KeyHierarchy.newSalt()
            val kek = KeyHierarchy.passwordKek(password, salt)
            val slots = KeySlots(salt, KeyHierarchy.wrap(rootKey, kek, KeySlot.PASSWORD), recovery = null)
            kek.fill(0)
            synchronized(slotFile) {
                val state = storedState()
                if (state == LockState.CORRUPTED) {
                    _state.value = state
                    return@withContext false
                }
                check(state == LockState.NOT_SET_UP) { "Already set up." }
                writeSlots(UnlockPolicy.afterFullUnlock(slots, clock(), bootCount()))
            }
            open(rootKey, LockState.RECOVERY_KIT_REQUIRED, currentEpoch())
            true
        } catch (_: OutOfMemoryError) {
            false
        } finally {
            rootKey.fill(0)
        }
    }

    suspend fun unlockWithPassword(password: String): UnlockResult = withContext(Dispatchers.Default) {
        val slots = checkNotNull(readSlots()) { "Not set up." }
        val wait = UnlockPolicy.retryDelayMs(slots, clock())
        if (wait > 0) return@withContext UnlockResult.Wait(wait)

        val epoch = currentEpoch()
        // Counted before the attempt, so killing the app can't give free guesses.
        val failed = UnlockPolicy.afterFailure(slots, clock())
        writeSlots(failed)
        val rootKey = try {
            unwrapPassword(slots, password)
        } catch (_: OutOfMemoryError) {
            writeSlots(slots)
            return@withContext UnlockResult.OutOfMemory
        } catch (_: AuthenticationFailedException) {
            return@withContext UnlockResult.WrongPassword
        }
        try {
            val unlocked = UnlockPolicy.afterFullUnlock(slots, clock(), bootCount())
            writeSlots(unlocked)
            open(rootKey, stateAfterUnlock(unlocked), epoch)
        } finally {
            rootKey.fill(0)
        }
        UnlockResult.Success
    }

    suspend fun unlockWithRecovery(input: String): RecoveryResult = withContext(Dispatchers.Default) {
        val key = RecoveryKey.parse(input) ?: return@withContext RecoveryResult.TYPO
        val slots = checkNotNull(readSlots()) { "Not set up." }
        val wrapped = slots.recovery ?: return@withContext RecoveryResult.WRONG_KEY
        val epoch = currentEpoch()
        val kek = key.kek()
        key.clear()
        val rootKey = try {
            KeyHierarchy.unwrap(wrapped, kek, KeySlot.RECOVERY)
        } catch (_: AuthenticationFailedException) {
            return@withContext RecoveryResult.WRONG_KEY
        } finally {
            kek.fill(0)
        }
        try {
            open(rootKey, LockState.PASSWORD_RESET_REQUIRED, epoch)
        } finally {
            rootKey.fill(0)
        }
        RecoveryResult.SUCCESS
    }

    /** Finishes recovery. The used kit may be exposed, so a new one is required next. */
    suspend fun resetPassword(newPassword: String): Boolean = withContext(Dispatchers.Default) {
        require(KeyHierarchy.isAcceptablePassword(newPassword)) { "Password is too short." }
        try {
            val updated = rewrapPassword(currentSlots(), newPassword) ?: return@withContext false
            writeSlots(updated.copy(recoveryConfirmed = false))
            setStateIfOpen(LockState.RECOVERY_KIT_REQUIRED)
            true
        } catch (_: OutOfMemoryError) {
            false
        }
    }

    /** @return false if [current] is wrong or the device ran out of memory. */
    suspend fun changePassword(current: String, new: String): Boolean = withContext(Dispatchers.Default) {
        require(KeyHierarchy.isAcceptablePassword(new)) { "Password is too short." }
        val slots = currentSlots()
        try {
            unwrapPassword(slots, current).fill(0)
            val updated = rewrapPassword(slots, new) ?: return@withContext false
            writeSlots(updated)
            true
        } catch (_: AuthenticationFailedException) {
            false
        } catch (_: OutOfMemoryError) {
            false
        }
    }

    fun newRecoveryKit() = PendingRecoveryKit(RecoveryKey.generate())

    /** Replaces any previous kit. Before this call the previous kit keeps working. */
    suspend fun confirmRecoveryKit(kit: PendingRecoveryKit): Boolean = withContext(Dispatchers.Default) {
        val rootKey = sessionRootKey() ?: return@withContext false
        val kek = kit.key.kek()
        kit.key.clear()
        val wrapped = KeyHierarchy.wrap(rootKey, kek, KeySlot.RECOVERY)
        kek.fill(0)
        rootKey.fill(0)
        writeSlots(currentSlots().copy(recovery = wrapped, recoveryConfirmed = true))
        setStateIfOpen(LockState.UNLOCKED)
        true
    }

    /** Whether the biometric button should appear on the unlock screen. */
    fun biometricUnlockAvailable(): Boolean {
        val slots = try {
            readSlots()
        } catch (_: IllegalArgumentException) {
            null
        } ?: return false
        return UnlockPolicy.biometricAllowed(slots, clock(), bootCount())
    }

    fun biometricEnabled(): Boolean = readSlots()?.biometric != null

    /** @return a cipher for the prompt, or null if biometrics must be set up again. */
    fun biometricUnlockCipher(): Cipher? {
        val slots = readSlots() ?: return null
        val slot = slots.biometric ?: return null
        val cipher = biometricKeys.decryptCipher(slot.iv)
        if (cipher == null) {
            biometricKeys.delete()
            writeSlots(slots.copy(biometric = null))
        }
        return cipher
    }

    /** Call with the cipher returned by a successful biometric prompt. */
    suspend fun completeBiometricUnlock(cipher: Cipher): Boolean = withContext(Dispatchers.Default) {
        val slots = readSlots() ?: return@withContext false
        val slot = slots.biometric ?: return@withContext false
        val epoch = currentEpoch()
        val rootKey = biometricOperation(cipher, slot.wrapped) ?: return@withContext false
        try {
            open(rootKey, stateAfterUnlock(slots), epoch)
        } finally {
            rootKey.fill(0)
        }
        true
    }

    fun biometricEnrollCipher(): Cipher? = biometricKeys.encryptCipher()

    /** Call with the cipher returned by a successful biometric prompt. */
    suspend fun completeBiometricEnroll(cipher: Cipher): Boolean = withContext(Dispatchers.Default) {
        val rootKey = sessionRootKey() ?: return@withContext false
        try {
            val iv = cipher.iv
            val wrapped = biometricOperation(cipher, rootKey) ?: return@withContext false
            writeSlots(currentSlots().copy(biometric = BiometricSlot(iv, wrapped)))
            true
        } finally {
            rootKey.fill(0)
        }
    }

    fun disableBiometric() {
        biometricKeys.delete()
        writeSlots(currentSlots().copy(biometric = null))
    }

    /** Erases the keys from memory and closes the database. Safe to call from any thread. */
    fun lock() {
        synchronized(sessionLock) {
            lockEpoch++
            val current = session
            session = null
            _repository.value = null
            _history.value = null
            current?.let {
                it.repository.close()
                it.history.close()
                it.database.close()
                it.rootKey.fill(0)
            }
            if (_state.value != LockState.NOT_SET_UP && _state.value != LockState.CORRUPTED) {
                _state.value = LockState.LOCKED
            }
        }
    }

    /**
     * Runs a Keystore cipher after its prompt. The AAD has to be added here, because a key
     * bound to one authentication rejects every operation before the prompt succeeds.
     *
     * @return null if the Keystore refuses, which is reported to the user rather than a crash.
     */
    private fun biometricOperation(cipher: Cipher, input: ByteArray): ByteArray? = try {
        cipher.updateAAD(KeyHierarchy.slotAad(KeySlot.BIOMETRIC))
        cipher.doFinal(input)
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: ProviderException) {
        null
    } catch (_: IllegalStateException) {
        null
    }

    private fun currentEpoch() = synchronized(sessionLock) { lockEpoch }

    private fun sessionRootKey(): ByteArray? = synchronized(sessionLock) { session?.rootKey?.copyOf() }

    private fun setStateIfOpen(state: LockState) = synchronized(sessionLock) {
        if (session != null) _state.value = state
    }

    private fun stateAfterUnlock(slots: KeySlots) =
        if (slots.recovery != null && slots.recoveryConfirmed) LockState.UNLOCKED else LockState.RECOVERY_KIT_REQUIRED

    /** Opens the session unless the app was locked while the key was being derived. */
    private suspend fun open(rootKey: ByteArray, state: LockState, epoch: Long) {
        val databaseKey = KeyHierarchy.derive(rootKey, KeyPurpose.DATABASE)
        val vaultKey = KeyHierarchy.derive(rootKey, KeyPurpose.VAULT)
        val captureKey = KeyHierarchy.derive(rootKey, KeyPurpose.CAPTURE)
        try {
            val database = GhostDatabase.open(appContext, databaseKey)
            val repository = VaultRepository(database.vaultDao(), vaultKey, clock, onExpiry)
            val history = HistoryRepository(
                database.clipDao(),
                { withContext(Dispatchers.IO) { database.vacuum() } },
                clock,
                retention,
            )
            repository.load()
            history.load()
            captureQueue.drain(captureKey) { store(it, repository, history) }
            rememberCapturePublicKey(captureKey)
            val abandoned = synchronized(sessionLock) {
                if (epoch != lockEpoch) {
                    true
                } else {
                    session = Session(rootKey.copyOf(), database, repository, history)
                    _repository.value = repository
                    _history.value = history
                    _state.value = state
                    false
                }
            }
            if (abandoned) {
                repository.close()
                history.close()
                database.close()
            }
        } finally {
            databaseKey.fill(0)
            vaultKey.fill(0)
            captureKey.fill(0)
        }
    }

    /**
     * Keeps a captured item. While unlocked it goes straight to storage, and while locked it
     * joins the sealed queue. Before the first unlock on this version there's no public key
     * yet, so nothing can be sealed and the item is dropped.
     *
     * @return false if the item couldn't be kept.
     */
    suspend fun store(item: CapturedItem): Boolean = withContext(Dispatchers.IO) {
        val open = synchronized(sessionLock) { session }
        if (open != null && store(item, open.repository, open.history)) return@withContext true
        val publicKey = readSlots()?.capturePublicKey ?: return@withContext false
        captureQueue.add(item, publicKey, clock())
    }

    private suspend fun store(item: CapturedItem, vault: VaultRepository, history: HistoryRepository): Boolean =
        when (item) {
            is CapturedItem.Clip -> history.add(item.text)
            is CapturedItem.VaultSecret ->
                vault.import(listOf(VaultBackupItem(item.title, PASSWORD_CATEGORY, item.secret, emptyList(), null))) != null
        }

    private fun rememberCapturePublicKey(captureKey: ByteArray) {
        val slots = readSlots() ?: return
        if (slots.capturePublicKey == null) writeSlots(slots.copy(capturePublicKey = SealedBox.publicKey(captureKey)))
    }

    private fun unwrapPassword(slots: KeySlots, password: String): ByteArray {
        val kek = KeyHierarchy.passwordKek(password, slots.salt)
        try {
            return KeyHierarchy.unwrap(slots.password, kek, KeySlot.PASSWORD)
        } finally {
            kek.fill(0)
        }
    }

    private fun rewrapPassword(slots: KeySlots, password: String): KeySlots? {
        val rootKey = sessionRootKey() ?: return null
        val salt = KeyHierarchy.newSalt()
        val kek = KeyHierarchy.passwordKek(password, salt)
        try {
            val wrapped = KeyHierarchy.wrap(rootKey, kek, KeySlot.PASSWORD)
            return UnlockPolicy.afterFullUnlock(slots.copy(salt = salt, password = wrapped), clock(), bootCount())
        } finally {
            kek.fill(0)
            rootKey.fill(0)
        }
    }

    private fun currentSlots(): KeySlots = checkNotNull(readSlots()) { "Not set up." }

    private fun readSlots(): KeySlots? = synchronized(slotFile) {
        val text = try {
            slotFile.readFully().toString(Charsets.UTF_8)
        } catch (_: FileNotFoundException) {
            return null
        }
        KeySlotsCodec.decode(text)
    }

    private fun writeSlots(slots: KeySlots) = synchronized(slotFile) {
        val stream = slotFile.startWrite()
        try {
            stream.write(KeySlotsCodec.encode(slots).toByteArray(Charsets.UTF_8))
            slotFile.finishWrite(stream)
        } catch (error: Exception) {
            slotFile.failWrite(stream)
            throw error
        }
    }

    private fun bootCount(): Int =
        Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1)

    companion object {
        private const val SLOT_FILE = "keyslots.json"
        private const val PASSWORD_CATEGORY = "password"

        /** Removes every stored key and the database. Used only by tests. */
        fun wipeForTest(context: Context) {
            File(context.noBackupFilesDir, SLOT_FILE).delete()
            context.deleteDatabase(GhostDatabase.FILE_NAME)
            CaptureQueue(context).clear()
        }
    }
}
