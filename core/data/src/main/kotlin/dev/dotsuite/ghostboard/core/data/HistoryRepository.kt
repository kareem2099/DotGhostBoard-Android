package dev.dotsuite.ghostboard.core.data

import dev.dotsuite.ghostboard.core.clipboard.AutoTagger
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ClipItem(
    val id: String,
    val text: String,
    val tags: List<String>,
    val pinned: Boolean,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

/** Clipboard history for one unlocked session. Writes return false after a lock. */
class HistoryRepository internal constructor(
    private val dao: ClipDao,
    private val vacuum: suspend () -> Unit,
    private val clock: () -> Long,
    private val retention: () -> Int,
) {
    private val mutex = Mutex()

    @Volatile
    private var closed = false

    private val _items = MutableStateFlow<List<ClipItem>>(emptyList())

    /** Pinned first, then newest first. */
    val items: StateFlow<List<ClipItem>> = _items.asStateFlow()

    internal suspend fun load() = guarded {
        _items.value = dao.all().map { it.toItem() }.sortedForDisplay()
    }

    /** Saves a clip. Copying the same text again moves the existing item to the top. */
    suspend fun add(text: String): Boolean = guarded {
        val now = clock()
        val existing = _items.value.firstOrNull { it.text == text }
        // The desktop's `#secret` entropy rule also matches emails and paths. A real secret
        // never reaches history here, so showing that tag would only mislead.
        val item = existing?.copy(updatedAtMs = now) ?: ClipItem(
            id = UUID.randomUUID().toString(),
            text = text,
            tags = AutoTagger.detect(text) - "#secret",
            pinned = false,
            createdAtMs = now,
            updatedAtMs = now,
        )
        dao.upsert(item.toRow())
        val merged = (_items.value.filterNot { it.id == item.id } + item).sortedForDisplay()
        val limit = retention()
        val removed = merged.filterNot { it.pinned }.drop(limit)
        removed.forEach { dao.delete(it.id) }
        _items.value = merged - removed.toSet()
    }

    suspend fun setPinned(id: String, pinned: Boolean): Boolean = guarded {
        val item = _items.value.firstOrNull { it.id == id } ?: return@guarded
        val updated = item.copy(pinned = pinned)
        dao.upsert(updated.toRow())
        _items.value = _items.value.map { if (it.id == id) updated else it }.sortedForDisplay()
    }

    suspend fun delete(id: String): Boolean = guarded {
        dao.delete(id)
        _items.value = _items.value.filterNot { it.id == id }
    }

    /** Removes everything not pinned, then rebuilds the file so old pages don't linger. */
    suspend fun clearUnpinned(): Boolean = guarded {
        dao.deleteUnpinned()
        _items.value = _items.value.filter { it.pinned }
        vacuum()
    }

    internal fun close() {
        closed = true
        _items.value = emptyList()
    }

    private fun List<ClipItem>.sortedForDisplay() =
        sortedWith(compareByDescending<ClipItem> { it.pinned }.thenByDescending { it.updatedAtMs })

    private fun ClipItem.toRow() = ClipRow(id, text, tags.joinToString(" "), pinned, createdAtMs, updatedAtMs)

    private fun ClipRow.toItem() = ClipItem(
        id = id,
        text = content,
        tags = tags.split(' ').filter { it.isNotEmpty() },
        pinned = pinned,
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
    )

    private suspend fun guarded(block: suspend () -> Unit): Boolean = mutex.withLock {
        if (closed) return false
        try {
            block()
            !closed
        } catch (error: IllegalStateException) {
            if (closed) false else throw error
        }
    }
}
