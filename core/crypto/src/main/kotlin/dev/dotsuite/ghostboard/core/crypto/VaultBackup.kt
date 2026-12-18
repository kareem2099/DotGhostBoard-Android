package dev.dotsuite.ghostboard.core.crypto

import java.text.Normalizer
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** One Vault entry in a `.vault` backup. */
data class VaultBackupItem(
    val title: String,
    val category: String,
    val secret: String,
    val history: List<String>,
    val expiresAt: String?,
)

enum class VaultBackupError {
    TRUNCATED,
    BAD_MAGIC,
    UNSUPPORTED_VERSION,
    AUTH_FAILED,
    INVALID_PAYLOAD,
    TOO_LARGE,
}

class VaultBackupException(val error: VaultBackupError, cause: Throwable? = null) :
    Exception("Vault backup error: $error", cause)

/**
 * Reads and writes the desktop `.vault` format.
 *
 * Layout: `"DGBV"`, version byte, 16-byte salt, 12-byte nonce, AES-256-GCM ciphertext and tag.
 * Version 2 uses Argon2id with the whole header as AAD. Legacy version 1 uses PBKDF2, a
 * stripped passphrase, and only the magic and version as AAD.
 */
object VaultBackup {
    private const val CURRENT_VERSION = 2
    private const val LEGACY_VERSION = 1
    private const val MIN_PASSPHRASE_LENGTH = 12
    private const val MAX_ITEMS = 100_000
    private const val PREFIX_SIZE = 5
    private const val HEADER_SIZE = PREFIX_SIZE + KDF_SALT_SIZE + GCM_NONCE_SIZE

    /** Keeps a hostile or mistaken file from exhausting a phone's memory. */
    const val MAX_PACKAGE_BYTES = 64 * 1024 * 1024

    private val MAGIC = "DGBV".toByteArray(Charsets.US_ASCII)
    private val json = Json

    /**
     * Opens a backup, trying the passphrase as typed and then its NFC and NFD forms.
     *
     * The desktop hashes raw UTF-8 without normalizing, while keyboards can differ in how
     * they produce the same visible text. Each failed form costs one full key derivation.
     */
    fun open(packageBytes: ByteArray, passphrase: String): List<VaultBackupItem> {
        val candidates = linkedSetOf(
            passphrase,
            Normalizer.normalize(passphrase, Normalizer.Form.NFC),
            Normalizer.normalize(passphrase, Normalizer.Form.NFD),
        )
        var failure: VaultBackupException? = null
        for (candidate in candidates) {
            try {
                return openExact(packageBytes, candidate)
            } catch (error: VaultBackupException) {
                if (error.error != VaultBackupError.AUTH_FAILED) throw error
                failure = error
            }
        }
        throw checkNotNull(failure)
    }

    /** Opens a backup using exactly the given passphrase, as the desktop does. */
    fun openExact(packageBytes: ByteArray, passphrase: String): List<VaultBackupItem> {
        if (packageBytes.size > MAX_PACKAGE_BYTES) throw VaultBackupException(VaultBackupError.TOO_LARGE)
        if (packageBytes.size < HEADER_SIZE + GCM_TAG_SIZE) throw VaultBackupException(VaultBackupError.TRUNCATED)
        if (!packageBytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            throw VaultBackupException(VaultBackupError.BAD_MAGIC)
        }
        val version = packageBytes[MAGIC.size].toInt() and 0xFF
        if (version != CURRENT_VERSION && version != LEGACY_VERSION) {
            throw VaultBackupException(VaultBackupError.UNSUPPORTED_VERSION)
        }

        val salt = packageBytes.copyOfRange(PREFIX_SIZE, PREFIX_SIZE + KDF_SALT_SIZE)
        val nonce = packageBytes.copyOfRange(PREFIX_SIZE + KDF_SALT_SIZE, HEADER_SIZE)
        val ciphertext = packageBytes.copyOfRange(HEADER_SIZE, packageBytes.size)
        val aadSize = if (version == LEGACY_VERSION) PREFIX_SIZE else HEADER_SIZE
        val aad = packageBytes.copyOfRange(0, aadSize)

        val key = deriveKey(passphrase, salt, version)
        val plaintext = try {
            AesGcm.open(key, nonce, ciphertext, aad)
        } catch (error: AuthenticationFailedException) {
            throw VaultBackupException(VaultBackupError.AUTH_FAILED, error)
        } finally {
            key.fill(0)
        }
        try {
            return parsePayload(plaintext, version)
        } finally {
            plaintext.fill(0)
        }
    }

    /** Creates a `.vault` v2 package with a fresh salt and nonce. */
    fun create(
        items: List<VaultBackupItem>,
        passphrase: String,
        exportedAt: Instant = Instant.now(),
    ): ByteArray {
        require(passphrase.isNotBlank() && passphrase.codePointCount(0, passphrase.length) >= MIN_PASSPHRASE_LENGTH) {
            "Use a passphrase of at least $MIN_PASSPHRASE_LENGTH characters."
        }
        require(items.size <= MAX_ITEMS) { "A backup can hold at most $MAX_ITEMS items." }
        val salt = randomBytes(KDF_SALT_SIZE)
        val nonce = randomBytes(GCM_NONCE_SIZE)
        val header = MAGIC + CURRENT_VERSION.toByte() + salt + nonce
        val payload = encodePayload(items, exportedAt)
        try {
            if (payload.size > MAX_PACKAGE_BYTES - HEADER_SIZE - GCM_TAG_SIZE) {
                throw VaultBackupException(VaultBackupError.TOO_LARGE)
            }
            val key = deriveKey(passphrase, salt, CURRENT_VERSION)
            try {
                return header + AesGcm.seal(key, payload, header, nonce)
            } finally {
                key.fill(0)
            }
        } finally {
            payload.fill(0)
        }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, version: Int): ByteArray {
        val text = if (version == LEGACY_VERSION) passphrase.trim() else passphrase
        val password = text.toByteArray(Charsets.UTF_8)
        try {
            return if (version == LEGACY_VERSION) {
                PasswordKdf.legacyPbkdf2(password, salt)
            } else {
                PasswordKdf.argon2id(password, salt)
            }
        } finally {
            password.fill(0)
        }
    }

    private fun parsePayload(plaintext: ByteArray, version: Int): List<VaultBackupItem> {
        val root = try {
            json.parseToJsonElement(plaintext.toString(Charsets.UTF_8))
        } catch (error: IllegalArgumentException) {
            throw invalid(error)
        }
        if (root !is JsonObject) throw invalid()
        val fileVersion = (root["version"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
        if (fileVersion != version) throw invalid()

        val items = root["items"] ?: return emptyList()
        if (items !is JsonArray || items.size > MAX_ITEMS) throw invalid()
        return items.map(::parseItem)
    }

    private fun parseItem(element: JsonElement): VaultBackupItem {
        if (element !is JsonObject) throw invalid()
        val history = element["history"] ?: JsonArray(emptyList())
        if (history !is JsonArray) throw invalid()
        return VaultBackupItem(
            title = element.string("title", ""),
            category = element.string("category", "generic"),
            secret = element.string("secret", ""),
            history = history.map { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: throw invalid() },
            expiresAt = element["expires_at"].let { value ->
                if (value == null || value is JsonNull) {
                    null
                } else {
                    (value as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: throw invalid()
                }
            },
        )
    }

    private fun JsonObject.string(name: String, default: String): String {
        val value = this[name] ?: return default
        return (value as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: throw invalid()
    }

    private fun invalid(cause: Throwable? = null) = VaultBackupException(VaultBackupError.INVALID_PAYLOAD, cause)

    private fun encodePayload(items: List<VaultBackupItem>, exportedAt: Instant): ByteArray {
        val payload = buildJsonObject {
            put("version", CURRENT_VERSION)
            put("app", "DotGhostBoard")
            put("type", "vault_backup")
            put("exported_at", exportedAt.toString())
            putJsonArray("items") {
                items.forEach { item ->
                    add(
                        buildJsonObject {
                            put("title", item.title)
                            put("category", item.category)
                            put("secret", item.secret)
                            putJsonArray("history") { item.history.forEach { add(JsonPrimitive(it)) } }
                            put("expires_at", item.expiresAt)
                        },
                    )
                }
            }
        }
        return payload.toString().toByteArray(Charsets.UTF_8)
    }
}
