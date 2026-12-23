package dev.dotsuite.ghostboard.core.data

import android.content.Context
import android.provider.Settings
import android.util.AtomicFile
import dev.dotsuite.ghostboard.core.clipboard.ImageFormats
import dev.dotsuite.ghostboard.core.crypto.AuthenticationFailedException
import dev.dotsuite.ghostboard.core.crypto.BiometricSlot
import dev.dotsuite.ghostboard.core.crypto.GuardianShard
import dev.dotsuite.ghostboard.core.crypto.KeyHierarchy
import dev.dotsuite.ghostboard.core.crypto.KeyPurpose
import dev.dotsuite.ghostboard.core.crypto.KeySlot
import dev.dotsuite.ghostboard.core.crypto.KeySlots
import dev.dotsuite.ghostboard.core.crypto.KeySlotsCodec
import dev.dotsuite.ghostboard.core.crypto.RecoveryKey
import dev.dotsuite.ghostboard.core.crypto.SealedBox
import dev.dotsuite.ghostboard.core.crypto.ShamirRecovery
import dev.dotsuite.ghostboard.core.crypto.UnlockPolicy
import dev.dotsuite.ghostboard.core.crypto.VaultBackup
import dev.dotsuite.ghostboard.core.crypto.VaultBackupBundle
import dev.dotsuite.ghostboard.core.crypto.VaultBackupException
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

    /** Opt-in auto-wipe erased local storage after repeated failed password attempts. */
    data object Wiped : UnlockResult
}

enum class RecoveryResult { SUCCESS, TYPO, WRONG_KEY }

/** A generated kit that doesn't replace the old one until the user confirms writing it down. */
class PendingRecoveryKit internal constructor(internal val key: RecoveryKey) {
    val display: String = key.display()
    val qrPayload: String = key.qrPayload()
    val groups: List<String> = display.split('-')

    /** Splits this Recovery Key into 3 information-theoretic 2-of-3 Shamir Guardian Shards. */
    fun splitGuardianShards(): List<GuardianShard> = ShamirRecovery.split(key)
}

/** Owns the unlock flows and the only in-memory copy of the RootKey. */
class LockManager(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
    private val retention: () -> Int = { GhostSettings.DEFAULT_RETENTION },
    private val onExpiry: (Map<String, Long?>, Boolean) -> Unit = { _, _ -> },
    private val autoWipeEnabled: () -> Boolean = { false },
    private val auditLog: SecurityAuditLog? = null,
) {
    private val appContext = context.applicationContext
    private val slotFile = AtomicFile(File(appContext.noBackupFilesDir, SLOT_FILE))
    private val biometricKeys by lazy { BiometricKeys() }
    private val captureQueue = CaptureQueue(appContext)
    private val imageStore = ImageStore(appContext)

    private val _state = MutableStateFlow(LockState.NOT_SET_UP)
    val state: StateFlow<LockState> = _state.asStateFlow()

    private val _repository = MutableStateFlow<VaultRepository?>(null)

    /** The Vault while unlocked, otherwise null. */
    val repository: StateFlow<VaultRepository?> = _repository.asStateFlow()

    private val _history = MutableStateFlow<HistoryRepository?>(null)

    /** Clipboard history while unlocked, otherwise null. */
    val history: StateFlow<HistoryRepository?> = _history.asStateFlow()

    private val _images = MutableStateFlow<ImageGallery?>(null)

    /** Saved images, while unlocked. */
    val images: StateFlow<ImageGallery?> = _images.asStateFlow()

    private val sessionLock = Any()
    private var session: Session? = null
    private var lockEpoch = 0L

    private class Session(
        val rootKey: ByteArray,
        val database: GhostDatabase,
        val repository: VaultRepository,
        val history: HistoryRepository,
        val images: ImageGallery,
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
            auditLog?.record(AuditEventType.UNLOCK_FAILED)
            if (autoWipeEnabled() && failed.failedAttempts >= AUTO_WIPE_MAX_FAILURES) {
                wipeLocalVault()
                auditLog?.record(AuditEventType.AUTO_WIPE_TRIGGERED)
                return@withContext UnlockResult.Wiped
            }
            return@withContext UnlockResult.WrongPassword
        }
        try {
            val unlocked = UnlockPolicy.afterFullUnlock(slots, clock(), bootCount())
            writeSlots(unlocked)
            open(rootKey, stateAfterUnlock(unlocked), epoch)
            auditLog?.record(AuditEventType.UNLOCK_PASSWORD)
        } finally {
            rootKey.fill(0)
        }
        UnlockResult.Success
    }

    /** Remaining wrong password attempts before opt-in auto-wipe triggers, or null if inactive. */
    fun remainingAttemptsBeforeWipe(): Int? {
        if (!autoWipeEnabled()) return null
        val failures = readSlots()?.failedAttempts ?: return null
        if (failures <= 0) return null
        return (AUTO_WIPE_MAX_FAILURES - failures).coerceAtLeast(1)
    }

    private fun wipeLocalVault() {
        synchronized(sessionLock) {
            lockEpoch++
            session?.let {
                it.repository.close()
                it.history.close()
                it.images.close()
                it.database.close()
                it.rootKey.fill(0)
            }
            session = null
            _repository.value = null
            _history.value = null
            _images.value = null
        }
        runCatching { biometricKeys.delete() }
        synchronized(slotFile) {
            File(appContext.noBackupFilesDir, SLOT_FILE).delete()
            File(appContext.noBackupFilesDir, "$SLOT_FILE.bak").delete()
            File(appContext.noBackupFilesDir, "$SLOT_FILE.new").delete()
        }
        appContext.deleteDatabase(GhostDatabase.FILE_NAME)
        captureQueue.clear()
        imageStore.clear()
        _state.value = LockState.NOT_SET_UP
    }

    suspend fun setUpAndRestore(password: String, bundle: VaultBackupBundle): Boolean {
        if (!setUp(password)) return false
        val vault = _repository.value ?: return false
        val clips = _history.value ?: return false
        if (bundle.items.isNotEmpty()) vault.import(bundle.items)
        if (bundle.pinnedClips.isNotEmpty()) clips.importPinnedClips(bundle.pinnedClips)
        return true
    }

    /**
     * Creates a dual-unlock `.vault` v3 disaster-recovery package from the open session without
     * exposing the RootKey or requiring any cached password.
     */
    suspend fun createRecoveryBackupV3(includePinned: Boolean): ByteArray? = withContext(Dispatchers.Default) {
        val current = synchronized(sessionLock) { session } ?: return@withContext null
        val rootKey = sessionRootKey() ?: return@withContext null
        val slots = readSlots() ?: run {
            rootKey.fill(0)
            return@withContext null
        }
        try {
            val items = current.repository.exportItems()
            val pinned = if (includePinned) current.history.exportPinnedClips() else emptyList()
            VaultBackup.createRecoveryV3(items, pinned, rootKey, slots)
        } finally {
            rootKey.fill(0)
        }
    }

    /** Authenticates and verifies a `DGBR` backup in memory using the active session's RootKey. */
    suspend fun verifyRecoveryBackup(packageBytes: ByteArray): VaultBackupBundle? = withContext(Dispatchers.Default) {
        val rootKey = sessionRootKey() ?: return@withContext null
        try {
            VaultBackup.verifyRecoveryWithRootKey(packageBytes, rootKey)
        } catch (_: VaultBackupException) {
            null
        } finally {
            rootKey.fill(0)
        }
    }

    suspend fun unlockWithRecovery(input: String): RecoveryResult = withContext(Dispatchers.Default) {
        val key = RecoveryKey.parseQrOrText(input) ?: return@withContext RecoveryResult.TYPO
        val slots = checkNotNull(readSlots()) { "Not set up." }
        val wrapped = slots.recovery ?: return@withContext RecoveryResult.WRONG_KEY
        val epoch = currentEpoch()
        val kek = key.kek()
        key.clear()
        val rootKey = try {
            KeyHierarchy.unwrap(wrapped, kek, KeySlot.RECOVERY)
        } catch (_: AuthenticationFailedException) {
            auditLog?.record(AuditEventType.UNLOCK_FAILED)
            return@withContext RecoveryResult.WRONG_KEY
        } finally {
            kek.fill(0)
        }
        try {
            open(rootKey, LockState.PASSWORD_RESET_REQUIRED, epoch)
            auditLog?.record(AuditEventType.RECOVERY_USED)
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
            auditLog?.record(AuditEventType.PASSWORD_CHANGED)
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
            auditLog?.record(AuditEventType.PASSWORD_CHANGED)
            true
        } catch (_: AuthenticationFailedException) {
            false
        } catch (_: OutOfMemoryError) {
            false
        }
    }

    @Volatile
    private var confirmedUntilMs = 0L

    @Volatile
    private var confirmFailures = 0

    /** True for two minutes after [confirmPassword] succeeded in this session. */
    fun recentlyConfirmed(): Boolean = _repository.value != null && clock() < confirmedUntilMs

    val confirmTriesLeft: Int get() = (CONFIRM_MAX_FAILURES - confirmFailures).coerceAtLeast(0)

    /**
     * Checks the master password again while unlocked, before 2FA secrets leave the app (a QR
     * code for another device, or an export file). Nothing is reopened or written. Three wrong
     * passwords lock the session.
     */
    suspend fun confirmPassword(password: String): Boolean = withContext(Dispatchers.Default) {
        if (_repository.value == null || password.isEmpty()) return@withContext false
        val slots = readSlots() ?: return@withContext false
        try {
            unwrapPassword(slots, password).fill(0)
            confirmFailures = 0
            confirmedUntilMs = clock() + CONFIRM_GRACE_MS
            true
        } catch (_: AuthenticationFailedException) {
            confirmFailures++
            auditLog?.record(AuditEventType.UNLOCK_FAILED)
            if (confirmFailures >= CONFIRM_MAX_FAILURES) lock()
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
        auditLog?.record(AuditEventType.RECOVERY_KIT_ROTATED)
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
            auditLog?.record(AuditEventType.UNLOCK_BIOMETRIC)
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
            confirmedUntilMs = 0L
            confirmFailures = 0
            val current = session
            session = null
            _repository.value = null
            _history.value = null
            _images.value = null
            current?.let {
                it.repository.close()
                it.history.close()
                it.images.close()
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
            val images = ImageGallery(imageStore, captureKey.copyOf())
            repository.load()
            history.load()
            images.load()
            captureQueue.drain(captureKey) { store(it, repository, history) }
            rememberCapturePublicKey(captureKey)
            val abandoned = synchronized(sessionLock) {
                if (epoch != lockEpoch) {
                    true
                } else {
                    session = Session(rootKey.copyOf(), database, repository, history, images)
                    _repository.value = repository
                    _history.value = history
                    _images.value = images
                    _state.value = state
                    false
                }
            }
            if (abandoned) {
                repository.close()
                history.close()
                images.close()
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

    /**
     * Keeps an image, locked or not: it's sealed to the capture public key either way. While
     * unlocked, an image already kept isn't saved twice. Before the first unlock on this version
     * there's no public key yet, so nothing can be saved.
     */
    suspend fun storeImage(bytes: ByteArray): ImageResult = withContext(Dispatchers.Default) {
        if (bytes.size > ImageFormats.MAX_IMAGE_BYTES) return@withContext ImageResult.TOO_LARGE
        val image = PreparedImage.from(bytes) ?: return@withContext ImageResult.NOT_AN_IMAGE
        val publicKey = readSlots()?.capturePublicKey ?: return@withContext ImageResult.NOT_READY
        val gallery = synchronized(sessionLock) { session?.images }
        gallery?.add(image, publicKey, clock())?.let { return@withContext it }
        withContext(Dispatchers.IO) { imageStore.add(image, publicKey, clock()) }
        ImageResult.SAVED
    }

    /** Deletes every saved image, pinned ones too. Works locked or not. */
    suspend fun clearImages() {
        val gallery = synchronized(sessionLock) { session?.images }
        if (gallery?.clear() != true) withContext(Dispatchers.IO) { imageStore.clear() }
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
        /** The largest image [storeImage] keeps. */
        const val MAX_IMAGE_BYTES = ImageFormats.MAX_IMAGE_BYTES
        const val AUTO_WIPE_MAX_FAILURES = 10
        const val CONFIRM_MAX_FAILURES = 3
        const val CONFIRM_GRACE_MS = 120_000L
        private const val SLOT_FILE = "keyslots.json"
        private const val PASSWORD_CATEGORY = "password"

        /** Removes every stored key and the database. Used only by tests. */
        fun wipeForTest(context: Context) {
            File(context.noBackupFilesDir, SLOT_FILE).delete()
            context.deleteDatabase(GhostDatabase.FILE_NAME)
            CaptureQueue(context).clear()
            ImageStore(context).clear()
        }
    }
}
