package dev.dotsuite.ghostboard.core.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import dev.dotsuite.ghostboard.core.crypto.VaultBackup
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class BackupHealth {
    /** Auto-mirror folder is connected and up to date. */
    MIRROR_SYNCED,
    /** Auto-mirror folder is currently syncing. */
    SYNCING,
    /** Auto-mirror folder (e.g. USB drive) could not be reached. */
    FOLDER_UNAVAILABLE,
    /** Manual backup is up to date. */
    MANUAL_CURRENT,
    /** Vault has changes newer than the last backup. */
    OUTDATED,
    /** No backup has ever been created yet. */
    NEVER_BACKED_UP,
}

data class BackupStatus(
    val health: BackupHealth,
    val folderLabel: String?,
    val hasFolder: Boolean,
    val lastBackupAtMs: Long,
    val includePinned: Boolean,
    val fingerprint: String?,
)

sealed interface VerifyBackupResult {
    data class Verified(
        val secretCount: Int,
        val pinnedCount: Int,
        val fingerprint: String,
        val matchesRecordedFingerprint: Boolean,
    ) : VerifyBackupResult

    data object TamperedOrCorrupt : VerifyBackupResult
    data object Missing : VerifyBackupResult
    data object Locked : VerifyBackupResult
}

/**
 * Maintains an encrypted, dual-unlock `.vault` (`DGBR`) rolling mirror (`dotghostboard-auto.vault`
 * + previous generation `dotghostboard-prev.vault`) in any user-selected Android SAF folder
 * (local Documents, USB-C flash drive, SD card, Syncthing folder, etc.) with zero network or
 * legacy storage permissions.
 */
class AutoBackupManager(
    context: Context,
    private val lockManager: LockManager,
    private val settings: GhostSettings,
    private val auditLog: SecurityAuditLog? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val appContext = context.applicationContext
    private val writeMutex = Mutex()
    private var debounceJob: Job? = null
    private var folderUnavailable = false
    private var syncing = false

    private val _status = MutableStateFlow(computeStatus())
    val status: StateFlow<BackupStatus> = _status.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun startObserving() {
        scope.launch {
            val recordsFlow = lockManager.repository.flatMapLatest { it?.records ?: flowOf(emptyList()) }
            val pinnedFlow = lockManager.history.flatMapLatest { repo ->
                repo?.items ?: flowOf(emptyList())
            }
            combine(lockManager.state, recordsFlow, pinnedFlow) { state, records, clips ->
                Triple(state, records.map { it.id to it.updatedAtMs }, clips.filter { it.pinned }.map { it.id })
            }
                .drop(1)
                .collect { (state, records, _) ->
                    if (state != LockState.UNLOCKED) return@collect
                    if (records.isNotEmpty()) {
                        val newest = records.maxOfOrNull { it.second } ?: 0L
                        if (newest > settings.lastDataChangeAtMs) {
                            settings.lastDataChangeAtMs = newest
                        }
                    }
                    refreshStatus()
                    if (settings.autoBackupTreeUri != null) {
                        scheduleSync()
                    }
                }
        }
    }

    /** Connects a SAF folder chosen via `OpenDocumentTree` and writes an initial mirror backup. */
    fun connectFolder(treeUri: Uri) {
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            appContext.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: SecurityException) {
            // Some providers grant temporary access; syncNow will report if access fails.
        }
        settings.autoBackupTreeUri = treeUri.toString()
        settings.autoBackupFolderLabel = readableFolderName(treeUri)
        folderUnavailable = false
        refreshStatus()
        scope.launch { syncNow() }
    }

    fun disconnectFolder() {
        val previous = settings.autoBackupTreeUri
        settings.autoBackupTreeUri = null
        settings.autoBackupFolderLabel = null
        folderUnavailable = false
        if (previous != null) {
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                appContext.contentResolver.releasePersistableUriPermission(Uri.parse(previous), flags)
            } catch (_: SecurityException) {
                // Ignore if already revoked.
            }
        }
        refreshStatus()
    }

    fun setIncludePinned(include: Boolean) {
        settings.autoBackupIncludePinned = include
        refreshStatus()
        if (settings.autoBackupTreeUri != null) {
            scope.launch { syncNow() }
        }
    }

    /** Records a successful manual export or restore so Backup Health stays accurate. */
    fun markManualBackupDone(fingerprint: String? = null, timestampMs: Long = System.currentTimeMillis()) {
        settings.lastBackupAtMs = timestampMs
        if (fingerprint != null) settings.lastBackupFingerprint = fingerprint
        auditLog?.record(AuditEventType.BACKUP_EXPORTED, fingerprint)
        refreshStatus()
    }

    fun scheduleSync() {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(DEBOUNCE_MS)
            syncNow()
        }
    }

    /** Writes a rolling `prev` snapshot + fresh `DGBR` mirror immediately. Returns true on success. */
    suspend fun syncNow(): Boolean = writeMutex.withLock {
        val rawUri = settings.autoBackupTreeUri ?: return false
        if (lockManager.state.value != LockState.UNLOCKED) return false
        syncing = true
        refreshStatus()
        try {
            val bytes = lockManager.createRecoveryBackupV3(settings.autoBackupIncludePinned) ?: return false
            val ok = writeRollingToTree(Uri.parse(rawUri), bytes)
            if (ok) {
                folderUnavailable = false
                val fp = VaultBackup.shortFingerprint(bytes)
                settings.lastBackupAtMs = System.currentTimeMillis()
                settings.lastBackupFingerprint = fp
                auditLog?.record(AuditEventType.BACKUP_SYNCED, fp)
            } else {
                folderUnavailable = true
            }
            ok
        } finally {
            syncing = false
            refreshStatus()
        }
    }

    /**
     * Reads `dotghostboard-auto.vault` back from the SAF folder, checks its SHA-256 fingerprint,
     * and authenticates its full AES-256-GCM ciphertext in memory using the active session's RootKey.
     */
    suspend fun verifyMirrorNow(): VerifyBackupResult = writeMutex.withLock {
        val rawUri = settings.autoBackupTreeUri ?: return VerifyBackupResult.Missing
        if (lockManager.state.value != LockState.UNLOCKED) return VerifyBackupResult.Locked
        val bytes = readFromTree(Uri.parse(rawUri), MIRROR_FILE_NAME) ?: run {
            folderUnavailable = true
            refreshStatus()
            return VerifyBackupResult.Missing
        }
        val fp = VaultBackup.shortFingerprint(bytes)
        val bundle = lockManager.verifyRecoveryBackup(bytes) ?: return VerifyBackupResult.TamperedOrCorrupt
        val recorded = settings.lastBackupFingerprint
        val matches = recorded == null || recorded == fp
        folderUnavailable = false
        auditLog?.record(AuditEventType.BACKUP_VERIFIED, fp)
        refreshStatus()
        VerifyBackupResult.Verified(
            secretCount = bundle.items.size,
            pinnedCount = bundle.pinnedClips.size,
            fingerprint = fp,
            matchesRecordedFingerprint = matches,
        )
    }

    fun refreshStatus() {
        _status.value = computeStatus()
    }

    private fun computeStatus(): BackupStatus {
        val hasFolder = settings.autoBackupTreeUri != null
        val lastBackup = settings.lastBackupAtMs
        val lastChange = settings.lastDataChangeAtMs
        val health = when {
            syncing -> BackupHealth.SYNCING
            hasFolder && folderUnavailable -> BackupHealth.FOLDER_UNAVAILABLE
            hasFolder && lastBackup > 0L && lastBackup >= lastChange -> BackupHealth.MIRROR_SYNCED
            !hasFolder && lastBackup > 0L && lastBackup >= lastChange -> BackupHealth.MANUAL_CURRENT
            lastBackup > 0L -> BackupHealth.OUTDATED
            else -> BackupHealth.NEVER_BACKED_UP
        }
        return BackupStatus(
            health = health,
            folderLabel = settings.autoBackupFolderLabel,
            hasFolder = hasFolder,
            lastBackupAtMs = lastBackup,
            includePinned = settings.autoBackupIncludePinned,
            fingerprint = settings.lastBackupFingerprint,
        )
    }

    private suspend fun writeRollingToTree(treeUri: Uri, bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        try {
            val resolver = appContext.contentResolver
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)

            // Preserve previous snapshot before overwriting, protecting against mid-write power loss or accidental deletion.
            val existingAutoUri = findChildByName(treeUri, treeDocId, MIRROR_FILE_NAME)
            if (existingAutoUri != null) {
                val previousBytes = readStreamLimited(existingAutoUri)
                if (previousBytes != null && previousBytes.isNotEmpty()) {
                    val prevUri = findChildByName(treeUri, treeDocId, PREV_FILE_NAME)
                        ?: DocumentsContract.createDocument(resolver, parentDocUri, BACKUP_MIME_TYPE, PREV_FILE_NAME)
                    if (prevUri != null) {
                        runCatching {
                            resolver.openOutputStream(prevUri, "wt")?.use { it.write(previousBytes) }
                        }
                    }
                }
            }

            val targetUri = existingAutoUri ?: DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                BACKUP_MIME_TYPE,
                MIRROR_FILE_NAME,
            ) ?: return@withContext false

            val stream = resolver.openOutputStream(targetUri, "wt") ?: return@withContext false
            stream.use { it.write(bytes) }
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private suspend fun readFromTree(treeUri: Uri, fileName: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = findChildByName(treeUri, treeDocId, fileName) ?: return@withContext null
            readStreamLimited(docUri)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun readStreamLimited(uri: Uri): ByteArray? = try {
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (output.size() <= VaultBackup.MAX_PACKAGE_BYTES) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private fun findChildByName(treeUri: Uri, parentDocId: String, targetName: String): Uri? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            if (idCol < 0 || nameCol < 0) return null
            while (cursor.moveToNext()) {
                if (cursor.getString(nameCol) == targetName) {
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idCol))
                }
            }
        }
        return null
    }

    private fun readableFolderName(treeUri: Uri): String {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val afterColon = docId.substringAfter(':', docId)
            val clean = afterColon.trim('/').ifEmpty { docId.substringBefore(':') }
            clean.ifEmpty { treeUri.lastPathSegment ?: "Backup folder" }
        } catch (_: IllegalArgumentException) {
            treeUri.lastPathSegment ?: "Backup folder"
        }
    }

    companion object {
        const val MIRROR_FILE_NAME = "dotghostboard-auto.vault"
        const val PREV_FILE_NAME = "dotghostboard-prev.vault"
        private const val BACKUP_MIME_TYPE = "application/octet-stream"
        private const val DEBOUNCE_MS = 2_000L
    }
}
