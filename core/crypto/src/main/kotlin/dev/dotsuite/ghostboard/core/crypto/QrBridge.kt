package dev.dotsuite.ghostboard.core.crypto

import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.bouncycastle.crypto.generators.SCrypt

/**
 * QR bridge (DGBQ1): Vault items between DotGhostBoard for Android and Linux with no network.
 * The format is documented in the desktop repository, `docs/mobile/qr-bridge.md`, and both
 * apps run `src/test/resources/vectors/bridge_v1.json`.
 */
open class BridgeException(message: String) : Exception(message)

class BridgeWrongCode(message: String) : BridgeException(message)

object QrBridge {
    const val PREFIX = "DGBQ1"
    const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    const val CODE_LENGTH = 10
    const val CHUNK_BYTES = 600

    /** Smaller parts for a laptop webcam reading a phone screen. */
    const val PHONE_CHUNK_BYTES = 280
    const val MAX_PARTS = 64
    const val MAX_AGE_S = 10 * 60L
    const val MAX_SKEW_S = 2 * 60L
    private const val N = 1 shl 15
    private const val R = 8
    private const val P = 1
    private const val SALT_LEN = 16
    private const val NONCE_LEN = 12
    private const val MAX_PLAIN = 256 * 1024
    private val PART = Regex("""^DGBQ1:([0-9a-f]{8}):([0-9]{1,2})/([0-9]{1,2}):([A-Za-z0-9_-]+)$""")
    private val random = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true }

    fun newCode(): String = String(CharArray(CODE_LENGTH) { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] })

    fun normalizeCode(text: String): String {
        val code = text.replace(Regex("""[\s-]+"""), "").uppercase()
        if (code.length != CODE_LENGTH || code.any { it !in CODE_ALPHABET }) {
            throw BridgeWrongCode("Type the 10-character transfer code shown on the other device.")
        }
        return code
    }

    fun formatCode(code: String): String = normalizeCode(code).let { it.substring(0, 5) + "-" + it.substring(5) }

    private fun key(code: String, salt: ByteArray): ByteArray =
        SCrypt.generate(normalizeCode(code).toByteArray(Charsets.US_ASCII), salt, N, R, P, 32)

    private fun aad(id: String) = "$PREFIX:$id".toByteArray(Charsets.US_ASCII)

    fun looksLikePart(text: String): Boolean = text.startsWith("$PREFIX:")

    // ── Sending ──

    fun packPlain(items: List<VaultBackupItem>, sender: String, nowSeconds: Long): ByteArray {
        val doc = buildJsonObject {
            put("v", 1)
            put("created", nowSeconds)
            put("from", sender)
            putJsonArray("items") {
                items.forEach { item ->
                    add(buildJsonObject {
                        put("title", item.title)
                        put("category", item.category)
                        put("secret", item.secret)
                        putJsonArray("history") { item.history.take(VaultRecord.MAX_HISTORY).forEach { add(JsonPrimitive(it)) } }
                        put("expires_at", item.expiresAt?.let(::JsonPrimitive) ?: JsonNull)
                    })
                }
            }
        }
        val input = doc.toString().toByteArray(Charsets.UTF_8)
        val deflater = Deflater(9)
        try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    fun seal(
        compressed: ByteArray,
        code: String,
        id: String,
        salt: ByteArray = randomBytes(SALT_LEN),
        nonce: ByteArray = randomBytes(NONCE_LEN),
    ): ByteArray {
        val key = key(code, salt)
        try {
            return salt + nonce + AesGcm.seal(key, compressed, aad(id), nonce)
        } finally {
            key.fill(0)
        }
    }

    fun split(blob: ByteArray, id: String, chunkBytes: Int = CHUNK_BYTES): List<String> {
        require(chunkBytes in 1..CHUNK_BYTES)
        val chunks = blob.toList().chunked(chunkBytes).map { it.toByteArray() }
        if (chunks.size > MAX_PARTS) throw BridgeException("Too much to send at once. Send fewer items.")
        val encoder = Base64.getUrlEncoder().withoutPadding()
        return chunks.mapIndexed { i, chunk -> "$PREFIX:$id:${i + 1}/${chunks.size}:" + encoder.encodeToString(chunk) }
    }

    class Outgoing(val code: String, val parts: List<String>, val count: Int)

    fun buildTransfer(
        items: List<VaultBackupItem>,
        sender: String = "android",
        nowSeconds: Long,
        chunkBytes: Int = PHONE_CHUNK_BYTES,
    ): Outgoing {
        if (items.isEmpty()) throw BridgeException("There is nothing to send.")
        val code = newCode()
        val id = randomBytes(4).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        return Outgoing(code, split(seal(packPlain(items, sender, nowSeconds), code, id), id, chunkBytes), items.size)
    }

    // ── Receiving ──

    /** Collects the parts of one transfer, in any order. */
    class Receiver {
        var transferId: String? = null
            private set
        var total = 0
            private set
        private val parts = HashMap<Int, ByteArray>()

        val received: Int get() = parts.size
        val complete: Boolean get() = total > 0 && parts.size == total

        /** Adds one scanned part; returns true if it was new. */
        fun add(text: String): Boolean {
            val match = PART.matchEntire(text.trim()) ?: throw BridgeException("This isn't a DotGhostBoard transfer code.")
            val (id, indexText, totalText, data) = match.destructured
            val index = indexText.toInt()
            val count = totalText.toInt()
            if (index < 1 || index > count || count > MAX_PARTS) throw BridgeException("This transfer part is damaged.")
            if (transferId == null) {
                transferId = id
                total = count
            } else if (id != transferId || count != total) {
                throw BridgeException("This part belongs to another transfer. Start again.")
            }
            if (index in parts) return false
            parts[index] = try {
                Base64.getUrlDecoder().decode(data)
            } catch (_: IllegalArgumentException) {
                throw BridgeException("This transfer part is damaged.")
            }
            return true
        }

        fun missing(): List<Int> = (1..total).filter { it !in parts }

        fun open(code: String, nowSeconds: Long): List<VaultBackupItem> {
            if (!complete) throw BridgeException("Scan every part first.")
            val out = ByteArrayOutputStream()
            (1..total).forEach { out.write(parts.getValue(it)) }
            return openBlob(out.toByteArray(), code, transferId!!, nowSeconds)
        }

        fun clear() {
            parts.values.forEach { it.fill(0) }
            parts.clear()
            transferId = null
            total = 0
        }
    }

    fun openBlob(blob: ByteArray, code: String, id: String, nowSeconds: Long): List<VaultBackupItem> {
        if (blob.size < SALT_LEN + NONCE_LEN + 16) throw BridgeException("The transfer is damaged.")
        val salt = blob.copyOfRange(0, SALT_LEN)
        val nonce = blob.copyOfRange(SALT_LEN, SALT_LEN + NONCE_LEN)
        val key = key(code, salt)
        val compressed = try {
            AesGcm.open(key, nonce, blob.copyOfRange(SALT_LEN + NONCE_LEN, blob.size), aad(id))
        } catch (_: AuthenticationFailedException) {
            throw BridgeWrongCode("Wrong transfer code.")
        } finally {
            key.fill(0)
        }
        val plain = inflate(compressed)
        val doc = try {
            json.parseToJsonElement(plain.toString(Charsets.UTF_8)) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: throw BridgeException("The transfer is damaged.")
        if ((doc["v"] as? JsonPrimitive)?.contentOrNull != "1") {
            throw BridgeException("This transfer was made by a newer version. Update DotGhostBoard.")
        }
        val created = (doc["created"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        val age = created?.let { nowSeconds - it }
        if (age == null || age < -MAX_SKEW_S || age > MAX_AGE_S) throw BridgeException("This transfer has expired. Send it again.")
        val items = doc["items"] as? JsonArray ?: throw BridgeException("The transfer is damaged.")
        return items.map { element ->
            val item = element as? JsonObject ?: unreadable()
            fun text(key: String): String {
                val value = item[key] as? JsonPrimitive ?: unreadable()
                if (!value.isString) unreadable()
                return value.content
            }
            val history = when (val raw = item["history"]) {
                null, is JsonNull -> emptyList()
                is JsonArray -> raw.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: unreadable() }
                else -> unreadable()
            }
            val expires = when (val raw = item["expires_at"]) {
                null, is JsonNull -> null
                is JsonPrimitive -> if (raw.isString) raw.content else unreadable()
                else -> unreadable()
            }
            VaultBackupItem(text("title"), text("category"), text("secret"), history.take(VaultRecord.MAX_HISTORY), expires)
        }
    }

    private fun unreadable(): Nothing = throw BridgeException("The transfer holds an unreadable item.")

    private fun inflate(data: ByteArray): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(data)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) throw BridgeException("The transfer is damaged.")
                out.write(buffer, 0, n)
                if (out.size() > MAX_PLAIN) throw BridgeException("The transfer is too large.")
            }
            return out.toByteArray()
        } catch (_: java.util.zip.DataFormatException) {
            throw BridgeException("The transfer is damaged.")
        } finally {
            inflater.end()
        }
    }
}
