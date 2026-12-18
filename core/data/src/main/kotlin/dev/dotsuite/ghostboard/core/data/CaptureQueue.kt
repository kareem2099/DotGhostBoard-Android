package dev.dotsuite.ghostboard.core.data

import android.content.Context
import android.util.AtomicFile
import dev.dotsuite.ghostboard.core.crypto.AuthenticationFailedException
import dev.dotsuite.ghostboard.core.crypto.SealedBox
import java.io.File
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Something to keep. [title] is only used for Vault items. */
sealed interface CapturedItem {
    data class Clip(val text: String) : CapturedItem
    data class VaultSecret(val title: String, val secret: String) : CapturedItem
}

/**
 * Items captured while locked. Each is sealed to the capture public key, so the locked app
 * can add to this queue but can never read it, and neither can a thief with the files.
 */
internal class CaptureQueue(context: Context) {
    private val directory = File(context.noBackupFilesDir, DIRECTORY)

    fun hasStoredFiles(): Boolean = directory.exists() && directory.list()?.isEmpty() != true

    /** @return false if the queue is full, which drops the item rather than growing forever. */
    @Synchronized
    fun add(item: CapturedItem, publicKey: ByteArray, nowMs: Long): Boolean {
        directory.mkdirs()
        if ((directory.list()?.size ?: 0) >= MAX_ITEMS) return false
        val sealed = SealedBox.seal(publicKey, encode(item))
        val file = AtomicFile(File(directory, "%016d-%s".format(nowMs, UUID.randomUUID())))
        val stream = file.startWrite()
        try {
            stream.write(sealed)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
        return true
    }

    /** Opens each item in capture order. An item is removed only after [store] succeeds. */
    suspend fun drain(privateKey: ByteArray, store: suspend (CapturedItem) -> Boolean) {
        val files = synchronized(this) {
            directory.listFiles()?.filter { it.isFile && !it.name.endsWith(".bak") && !it.name.endsWith(".new") }
                ?.sortedBy { it.name }
        } ?: return
        for (file in files) {
            val item = try {
                decode(SealedBox.open(privateKey, file.readBytes()))
            } catch (_: AuthenticationFailedException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            // An item that can't be opened can never be recovered, so it's only clutter.
            if (item == null || store(item)) file.delete()
        }
    }

    fun clear() {
        directory.deleteRecursively()
    }

    private fun encode(item: CapturedItem): ByteArray = buildJsonObject {
        when (item) {
            is CapturedItem.Clip -> {
                put("kind", KIND_CLIP)
                put("text", item.text)
            }
            is CapturedItem.VaultSecret -> {
                put("kind", KIND_VAULT)
                put("title", item.title)
                put("text", item.secret)
            }
        }
    }.toString().toByteArray(Charsets.UTF_8)

    private fun decode(bytes: ByteArray): CapturedItem? {
        val root = Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
        val text = root["text"]?.jsonPrimitive?.content ?: return null
        return when (root["kind"]?.jsonPrimitive?.content) {
            KIND_CLIP -> CapturedItem.Clip(text)
            KIND_VAULT -> CapturedItem.VaultSecret(root["title"]?.jsonPrimitive?.content.orEmpty(), text)
            else -> null
        }
    }

    private companion object {
        const val DIRECTORY = "capture_queue"
        const val MAX_ITEMS = 500
        const val KIND_CLIP = "clip"
        const val KIND_VAULT = "vault"
    }
}
