package dev.dotsuite.ghostboard.core.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

enum class AuditEventType {
    UNLOCK_PASSWORD,
    UNLOCK_BIOMETRIC,
    UNLOCK_FAILED,
    RECOVERY_USED,
    PASSWORD_CHANGED,
    RECOVERY_KIT_ROTATED,
    BACKUP_SYNCED,
    BACKUP_VERIFIED,
    BACKUP_EXPORTED,
    AUTO_WIPE_TRIGGERED,
}

data class AuditEntry(
    val type: AuditEventType,
    val timestampMs: Long,
    val detail: String? = null,
)

/**
 * Privacy-safe local security & intrusion audit log (ring buffer of last 50 events).
 * Never logs secrets, titles, or key material — only event types, timestamps, and short hashes.
 */
class SecurityAuditLog(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _entries = MutableStateFlow(loadEntries())
    val entries: StateFlow<List<AuditEntry>> = _entries.asStateFlow()

    private val _unseenFailures = MutableStateFlow(prefs.getInt(KEY_UNSEEN_FAILURES, 0))
    val unseenFailures: StateFlow<Int> = _unseenFailures.asStateFlow()

    fun record(type: AuditEventType, detail: String? = null) {
        synchronized(lock) {
            val updated = (listOf(AuditEntry(type, clock(), detail)) + _entries.value).take(MAX_ENTRIES)
            val unseen = if (type == AuditEventType.UNLOCK_FAILED) _unseenFailures.value + 1 else _unseenFailures.value
            prefs.edit()
                .putString(KEY_ENTRIES, encodeEntries(updated))
                .putInt(KEY_UNSEEN_FAILURES, unseen)
                .apply()
            _entries.value = updated
            _unseenFailures.value = unseen
        }
    }

    fun acknowledgeFailures() {
        synchronized(lock) {
            if (_unseenFailures.value == 0) return
            prefs.edit().putInt(KEY_UNSEEN_FAILURES, 0).apply()
            _unseenFailures.value = 0
        }
    }

    private fun loadEntries(): List<AuditEntry> {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return emptyList()
        return try {
            val arr = Json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
            arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val typeName = (obj["t"] as? JsonPrimitive)?.content ?: return@mapNotNull null
                val type = runCatching { AuditEventType.valueOf(typeName) }.getOrNull() ?: return@mapNotNull null
                val ts = (obj["ts"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
                val detail = (obj["d"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                AuditEntry(type, ts, detail)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeEntries(entries: List<AuditEntry>): String = buildJsonArray {
        entries.forEach { entry ->
            add(
                buildJsonObject {
                    put("t", entry.type.name)
                    put("ts", entry.timestampMs)
                    entry.detail?.let { put("d", it) }
                },
            )
        }
    }.toString()

    private companion object {
        const val PREFS_NAME = "ghost_security_audit"
        const val KEY_ENTRIES = "entries"
        const val KEY_UNSEEN_FAILURES = "unseen_failures"
        const val MAX_ENTRIES = 50
    }
}
