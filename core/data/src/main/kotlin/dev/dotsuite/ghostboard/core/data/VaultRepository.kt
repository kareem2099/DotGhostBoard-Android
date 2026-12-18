package dev.dotsuite.ghostboard.core.data

import dev.dotsuite.ghostboard.core.crypto.AuthenticationFailedException
import dev.dotsuite.ghostboard.core.crypto.VaultBackupItem
import dev.dotsuite.ghostboard.core.crypto.VaultRecord
import dev.dotsuite.ghostboard.core.crypto.VaultRecordCodec
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ImportResult(val imported: Int, val skipped: Int)

/**
 * Decrypted Vault access for one unlocked session.
 *
 * Writes return false when the session has been locked in the meantime, because locking can
 * happen at any moment from the screen turning off.
 */
class VaultRepository internal constructor(
    private val dao: VaultDao,
    vaultKey: ByteArray,
    private val clock: () -> Long,
    private val onExpiry: (Map<String, Long?>, Boolean) -> Unit = { _, _ -> },
) {
    private val key = vaultKey.copyOf()
    private val mutex = Mutex()

    @Volatile
    private var closed = false

    private val _records = MutableStateFlow<List<VaultRecord>>(emptyList())
    val records: StateFlow<List<VaultRecord>> = _records.asStateFlow()

    private val _unreadableCount = MutableStateFlow(0)

    /** Rows that failed authentication. They are kept, never silently removed. */
    val unreadableCount: StateFlow<Int> = _unreadableCount.asStateFlow()

    internal suspend fun load() = guarded {
        var unreadable = 0
        val records = dao.all().mapNotNull { row ->
            try {
                VaultRecordCodec.open(row.id, row.sealed, key)
            } catch (_: AuthenticationFailedException) {
                unreadable++
                null
            }
        }
        reportExpiry(records, replace = unreadable == 0)
        _unreadableCount.value = unreadable
        _records.value = records.sortedByDescending { it.updatedAtMs }
    }

    fun newRecord(title: String, category: String, secret: String, expiresAt: String?): VaultRecord {
        val now = clock()
        return VaultRecord(
            id = UUID.randomUUID().toString(),
            title = title,
            category = category,
            secret = secret,
            expiresAt = expiresAt,
            createdAtMs = now,
            updatedAtMs = now,
        )
    }

    fun now(): Long = clock()

    suspend fun save(record: VaultRecord): Boolean = guarded {
        dao.upsert(listOf(VaultRow(record.id, VaultRecordCodec.seal(record, key))))
        reportExpiry(listOf(record))
        _records.update { current ->
            (current.filterNot { it.id == record.id } + record).sortedByDescending { it.updatedAtMs }
        }
    }

    suspend fun delete(id: String): Boolean = guarded {
        dao.delete(id)
        onExpiry(mapOf(id to null), false)
        _records.update { current -> current.filterNot { it.id == id } }
    }

    /** Merges a backup, skipping incomplete entries and exact duplicates like the desktop. */
    suspend fun import(items: List<VaultBackupItem>): ImportResult? {
        var imported = 0
        var skipped = 0
        val saved = guarded {
            val existing = _records.value.mapTo(HashSet()) { it.duplicateKey() }
            val now = clock()
            val added = items.mapNotNull { item ->
                val title = item.title.trim()
                val category = item.category.trim()
                val record = VaultRecord(
                    id = UUID.randomUUID().toString(),
                    title = title,
                    category = category,
                    secret = item.secret,
                    history = item.history.filter { it.isNotEmpty() && it != item.secret }.take(VaultRecord.MAX_HISTORY),
                    expiresAt = item.expiresAt,
                    createdAtMs = now,
                    updatedAtMs = now,
                )
                if (title.isEmpty() || item.secret.isEmpty() || !existing.add(record.duplicateKey())) {
                    skipped++
                    null
                } else {
                    imported++
                    record
                }
            }
            dao.upsert(added.map { VaultRow(it.id, VaultRecordCodec.seal(it, key)) })
            reportExpiry(added)
            _records.update { current -> (current + added).sortedByDescending { it.updatedAtMs } }
        }
        return if (saved) ImportResult(imported, skipped) else null
    }

    private fun reportExpiry(records: List<VaultRecord>, replace: Boolean = false) {
        val zone = java.time.ZoneId.systemDefault()
        onExpiry(records.associate { record ->
            record.id to record.expiresAt?.takeIf { record.category.equals("token", ignoreCase = true) }
                ?.let { dev.dotsuite.ghostboard.core.crypto.VaultExpiry.parse(it, zone)?.epochSecond }
        }, replace)
    }

    fun exportItems(): List<VaultBackupItem> = _records.value.map {
        VaultBackupItem(it.title, it.category, it.secret, it.history, it.expiresAt)
    }

    internal fun close() {
        closed = true
        key.fill(0)
        _records.value = emptyList()
        _unreadableCount.value = 0
    }

    private fun VaultRecord.duplicateKey() = Triple(title.trim().lowercase(), category.trim().lowercase(), secret)

    private suspend fun guarded(block: suspend () -> Unit): Boolean = mutex.withLock {
        if (closed) return false
        try {
            block()
            !closed
        } catch (error: IllegalStateException) {
            // Room reports a database closed by a concurrent lock this way.
            if (closed) false else throw error
        }
    }
}
