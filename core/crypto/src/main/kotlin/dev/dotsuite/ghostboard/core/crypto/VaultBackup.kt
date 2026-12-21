package dev.dotsuite.ghostboard.core.crypto

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.text.Normalizer
import java.time.Instant
import java.util.Base64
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

/** One pinned clipboard item optionally included in a v3 `.vault` backup. */
data class VaultBackupClip(
    val text: String,
    val pinned: Boolean = true,
)

/** Full decrypted contents of a `.vault` backup (v1/v2 have empty [pinnedClips]). */
data class VaultBackupBundle(
    val items: List<VaultBackupItem>,
    val pinnedClips: List<VaultBackupClip> = emptyList(),
    val formatVersion: Int = 2,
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
 * Reads and writes `.vault` backups.
 *
 * - **`DGBV` v1 (legacy desktop)**: `"DGBV"` + `0x01` + 16B salt + 12B nonce + AES-256-GCM(PBKDF2).
 * - **`DGBV` v2 (desktop & Android standard)**: `"DGBV"` + `0x02` + 16B salt + 12B nonce + AES-256-GCM(Argon2id).
 * - **`DGBR` v1 (dual-unlock disaster recovery & zero-cache auto-mirror)**:
 *   `"DGBR"` + `0x01` + 4B big-endian `headerLen` + UTF-8 JSON header (containing wrapped root-key
 *   slots for Password and/or Recovery Kit plus a per-file random `file_salt`) + 12B nonce +
 *   AES-256-GCM(HKDF(rootKey, file_salt), payload, AAD = whole header + nonce).
 *
 * Using the distinct `"DGBR"` magic preserves the `"DGBV"` version namespace for cross-platform
 * desktop parity while letting `openBundle` transparently restore both standard and recovery files.
 */
object VaultBackup {
    private const val RECOVERY_VERSION = 1
    private const val CURRENT_VERSION = 2
    private const val LEGACY_VERSION = 1
    private const val MIN_PASSPHRASE_LENGTH = 12
    private const val MAX_ITEMS = 100_000
    private const val MAX_CLIPS = 10_000
    private const val MAX_HEADER_BYTES = 16 * 1024
    private const val PREFIX_SIZE = 5
    private const val HEADER_SIZE = PREFIX_SIZE + KDF_SALT_SIZE + GCM_NONCE_SIZE
    private const val V3_PAYLOAD_INFO_PREFIX = "dotghostboard:backup:dgbr:v1:payload:"

    /** Keeps a hostile or mistaken file from exhausting a phone's memory. */
    const val MAX_PACKAGE_BYTES = 64 * 1024 * 1024

    private val MAGIC = "DGBV".toByteArray(Charsets.US_ASCII)
    private val RECOVERY_MAGIC = "DGBR".toByteArray(Charsets.US_ASCII)
    private val json = Json

    /**
     * Opens a standard `DGBV` (v1/v2) backup, preserving exact desktop vector semantics.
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

    /**
     * Opens any `.vault` backup (`DGBV` v1/v2 or `DGBR` dual-unlock recovery) using **either** a
     * passphrase/master password **or** a Recovery Kit key (including `DGBK1:` QR payloads).
     */
    fun openBundle(packageBytes: ByteArray, secretOrRecoveryKey: String): VaultBackupBundle {
        if (packageBytes.size > MAX_PACKAGE_BYTES) throw VaultBackupException(VaultBackupError.TOO_LARGE)
        if (packageBytes.size >= RECOVERY_MAGIC.size &&
            packageBytes.copyOfRange(0, RECOVERY_MAGIC.size).contentEquals(RECOVERY_MAGIC)
        ) {
            return openRecovery(packageBytes, secretOrRecoveryKey)
        }
        val items = open(packageBytes, secretOrRecoveryKey)
        val version = packageBytes[MAGIC.size].toInt() and 0xFF
        return VaultBackupBundle(items = items, pinnedClips = emptyList(), formatVersion = version)
    }

    /** Opens a v1 or v2 backup using exactly the given passphrase, as the desktop does. */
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
            return parsePayload(plaintext, version).items
        } finally {
            plaintext.fill(0)
        }
    }

    /** Creates a desktop-compatible `.vault` v2 package with a fresh salt and nonce. */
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
        val payload = encodePayload(items, emptyList(), CURRENT_VERSION, includePinned = false, exportedAt = exportedAt)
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

    /**
     * Creates a dual-unlock `.vault` v3 disaster-recovery package directly from the active session's
     * [rootKey] and wrapped [slots] (Password + Recovery Kit). Requires zero cached passwords and
     * runs in milliseconds, while decrypting on any fresh phone with either the Master Password or
     * the Recovery Kit.
     */
    fun createRecoveryV3(
        items: List<VaultBackupItem>,
        pinnedClips: List<VaultBackupClip>,
        rootKey: ByteArray,
        slots: KeySlots,
        exportedAt: Instant = Instant.now(),
    ): ByteArray {
        require(rootKey.size == KEY_SIZE) { "RootKey must be $KEY_SIZE bytes." }
        require(items.size <= MAX_ITEMS) { "A backup can hold at most $MAX_ITEMS items." }
        require(pinnedClips.size <= MAX_CLIPS) { "A backup can hold at most $MAX_CLIPS clips." }

        val fileSalt = randomBytes(KDF_SALT_SIZE)
        val nonce = randomBytes(GCM_NONCE_SIZE)
        val headerJson = buildJsonObject {
            put("v", RECOVERY_VERSION)
            put("file_salt", Base64.getEncoder().encodeToString(fileSalt))
            put("pw_salt", Base64.getEncoder().encodeToString(slots.salt))
            put("pw_slot", slots.password.encoded())
            slots.recovery?.let { put("rk_slot", it.encoded()) }
        }.toString().toByteArray(Charsets.UTF_8)

        val lenBytes = ByteBuffer.allocate(4).putInt(headerJson.size).array()
        val prefix = RECOVERY_MAGIC + RECOVERY_VERSION.toByte() + lenBytes + headerJson + nonce
        val payload = encodePayload(items, pinnedClips, version = RECOVERY_VERSION, includePinned = true, exportedAt = exportedAt)
        try {
            if (payload.size > MAX_PACKAGE_BYTES - prefix.size - GCM_TAG_SIZE) {
                throw VaultBackupException(VaultBackupError.TOO_LARGE)
            }
            val payloadKey = deriveV3PayloadKey(rootKey, fileSalt)
            try {
                return prefix + AesGcm.seal(payloadKey, payload, prefix, nonce)
            } finally {
                payloadKey.fill(0)
            }
        } finally {
            payload.fill(0)
        }
    }

    /** Short 8-hex-char SHA-256 verification fingerprint (e.g. `F4A9 · 7C12`). */
    fun shortFingerprint(packageBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(packageBytes)
        val p1 = "%02X%02X".format(digest[0], digest[1])
        val p2 = "%02X%02X".format(digest[2], digest[3])
        return "$p1 · $p2"
    }

    /**
     * Authenticates and verifies a `DGBR` recovery backup in memory using the active session's
     * [rootKey], checking both header AAD and AES-256-GCM ciphertext integrity without touching disk.
     */
    fun verifyRecoveryWithRootKey(packageBytes: ByteArray, rootKey: ByteArray): VaultBackupBundle {
        require(rootKey.size == KEY_SIZE) { "RootKey must be $KEY_SIZE bytes." }
        if (packageBytes.size > MAX_PACKAGE_BYTES) throw VaultBackupException(VaultBackupError.TOO_LARGE)
        if (packageBytes.size < PREFIX_SIZE + 4 + GCM_NONCE_SIZE + GCM_TAG_SIZE) {
            throw VaultBackupException(VaultBackupError.TRUNCATED)
        }
        if (!packageBytes.copyOfRange(0, RECOVERY_MAGIC.size).contentEquals(RECOVERY_MAGIC)) {
            throw VaultBackupException(VaultBackupError.BAD_MAGIC)
        }
        val version = packageBytes[RECOVERY_MAGIC.size].toInt() and 0xFF
        if (version != RECOVERY_VERSION) throw VaultBackupException(VaultBackupError.UNSUPPORTED_VERSION)
        val headerLen = ByteBuffer.wrap(packageBytes, PREFIX_SIZE, 4).int
        if (headerLen <= 0 || headerLen > MAX_HEADER_BYTES) throw VaultBackupException(VaultBackupError.INVALID_PAYLOAD)
        val headerStart = PREFIX_SIZE + 4
        val nonceStart = headerStart + headerLen
        val cipherStart = nonceStart + GCM_NONCE_SIZE
        if (packageBytes.size < cipherStart + GCM_TAG_SIZE) throw VaultBackupException(VaultBackupError.TRUNCATED)

        val headerObj = try {
            json.parseToJsonElement(String(packageBytes, headerStart, headerLen, Charsets.UTF_8)) as? JsonObject
        } catch (error: IllegalArgumentException) {
            throw invalid(error)
        } ?: throw invalid()

        val fileSalt = headerObj.decodeBase64("file_salt", KDF_SALT_SIZE)
        val nonce = packageBytes.copyOfRange(nonceStart, cipherStart)
        val aad = packageBytes.copyOfRange(0, cipherStart)
        val ciphertext = packageBytes.copyOfRange(cipherStart, packageBytes.size)
        val payloadKey = deriveV3PayloadKey(rootKey, fileSalt)
        val plaintext = try {
            AesGcm.open(payloadKey, nonce, ciphertext, aad)
        } catch (error: AuthenticationFailedException) {
            throw VaultBackupException(VaultBackupError.AUTH_FAILED, error)
        } finally {
            payloadKey.fill(0)
        }
        try {
            return parsePayload(plaintext, RECOVERY_VERSION)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun openRecovery(packageBytes: ByteArray, secretOrRecoveryKey: String): VaultBackupBundle {
        if (packageBytes.size < PREFIX_SIZE + 4 + GCM_NONCE_SIZE + GCM_TAG_SIZE) {
            throw VaultBackupException(VaultBackupError.TRUNCATED)
        }
        val version = packageBytes[RECOVERY_MAGIC.size].toInt() and 0xFF
        if (version != RECOVERY_VERSION) {
            throw VaultBackupException(VaultBackupError.UNSUPPORTED_VERSION)
        }
        val headerLen = ByteBuffer.wrap(packageBytes, PREFIX_SIZE, 4).int
        if (headerLen <= 0 || headerLen > MAX_HEADER_BYTES) {
            throw VaultBackupException(VaultBackupError.INVALID_PAYLOAD)
        }
        val headerStart = PREFIX_SIZE + 4
        val nonceStart = headerStart + headerLen
        val cipherStart = nonceStart + GCM_NONCE_SIZE
        if (packageBytes.size < cipherStart + GCM_TAG_SIZE) {
            throw VaultBackupException(VaultBackupError.TRUNCATED)
        }

        val headerObj = try {
            json.parseToJsonElement(String(packageBytes, headerStart, headerLen, Charsets.UTF_8)) as? JsonObject
        } catch (error: IllegalArgumentException) {
            throw invalid(error)
        } ?: throw invalid()

        val fileSalt = headerObj.decodeBase64("file_salt", KDF_SALT_SIZE)
        val pwSalt = headerObj.decodeBase64("pw_salt", KDF_SALT_SIZE)
        val pwSlot = WrappedKey(headerObj.decodeBase64("pw_slot"))
        val rkSlot = (headerObj["rk_slot"] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.let {
            try {
                WrappedKey.decode(it)
            } catch (error: IllegalArgumentException) {
                throw invalid(error)
            }
        }

        val rootKey = unwrapV3RootKey(secretOrRecoveryKey, pwSalt, pwSlot, rkSlot)
        val nonce = packageBytes.copyOfRange(nonceStart, cipherStart)
        val aad = packageBytes.copyOfRange(0, cipherStart)
        val ciphertext = packageBytes.copyOfRange(cipherStart, packageBytes.size)
        val payloadKey = deriveV3PayloadKey(rootKey, fileSalt)
        rootKey.fill(0)

        val plaintext = try {
            AesGcm.open(payloadKey, nonce, ciphertext, aad)
        } catch (error: AuthenticationFailedException) {
            throw VaultBackupException(VaultBackupError.AUTH_FAILED, error)
        } finally {
            payloadKey.fill(0)
        }
        try {
            return parsePayload(plaintext, RECOVERY_VERSION)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun unwrapV3RootKey(
        input: String,
        pwSalt: ByteArray,
        pwSlot: WrappedKey,
        rkSlot: WrappedKey?,
    ): ByteArray {
        // Fast path: if the input parses as a valid checksummed Recovery Key (or DGBK1: QR), try it first.
        if (rkSlot != null) {
            val recovery = RecoveryKey.parseQrOrText(input)
            if (recovery != null) {
                val kek = recovery.kek()
                recovery.clear()
                try {
                    return KeyHierarchy.unwrap(rkSlot, kek, KeySlot.RECOVERY)
                } catch (_: AuthenticationFailedException) {
                    // Fall through in the vanishingly unlikely case the user chose a password shaped like a key.
                } finally {
                    kek.fill(0)
                }
            }
        }
        val kek = KeyHierarchy.passwordKek(input, pwSalt)
        return try {
            KeyHierarchy.unwrap(pwSlot, kek, KeySlot.PASSWORD)
        } catch (error: AuthenticationFailedException) {
            throw VaultBackupException(VaultBackupError.AUTH_FAILED, error)
        } finally {
            kek.fill(0)
        }
    }

    private fun deriveV3PayloadKey(rootKey: ByteArray, fileSalt: ByteArray): ByteArray =
        Hkdf.sha256(rootKey, V3_PAYLOAD_INFO_PREFIX.toByteArray(Charsets.US_ASCII) + fileSalt)

    private fun JsonObject.decodeBase64(field: String, expectedSize: Int? = null): ByteArray {
        val raw = (this[field] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: throw invalid()
        val bytes = try {
            Base64.getDecoder().decode(raw)
        } catch (error: IllegalArgumentException) {
            throw invalid(error)
        }
        if (expectedSize != null && bytes.size != expectedSize) throw invalid()
        return bytes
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

    private fun parsePayload(plaintext: ByteArray, version: Int): VaultBackupBundle {
        val root = try {
            json.parseToJsonElement(plaintext.toString(Charsets.UTF_8))
        } catch (error: IllegalArgumentException) {
            throw invalid(error)
        }
        if (root !is JsonObject) throw invalid()
        val fileVersion = (root["version"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
        if (fileVersion != version) throw invalid()

        val itemsEl = root["items"]
        val items = if (itemsEl == null) {
            emptyList()
        } else {
            if (itemsEl !is JsonArray || itemsEl.size > MAX_ITEMS) throw invalid()
            itemsEl.map(::parseItem)
        }

        val clipsEl = root["pinned_clips"]
        val clips = if (clipsEl == null || clipsEl is JsonNull) {
            emptyList()
        } else {
            if (clipsEl !is JsonArray || clipsEl.size > MAX_CLIPS) throw invalid()
            clipsEl.map(::parseClip)
        }
        return VaultBackupBundle(items = items, pinnedClips = clips, formatVersion = version)
    }

    private fun parseClip(element: JsonElement): VaultBackupClip {
        if (element !is JsonObject) throw invalid()
        val text = element.string("text", "")
        return VaultBackupClip(text = text, pinned = true)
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

    private fun encodePayload(
        items: List<VaultBackupItem>,
        pinnedClips: List<VaultBackupClip>,
        version: Int,
        includePinned: Boolean,
        exportedAt: Instant,
    ): ByteArray {
        val payload = buildJsonObject {
            put("version", version)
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
            if (includePinned && pinnedClips.isNotEmpty()) {
                putJsonArray("pinned_clips") {
                    pinnedClips.forEach { clip ->
                        add(buildJsonObject { put("text", clip.text) })
                    }
                }
            }
        }
        return payload.toString().toByteArray(Charsets.UTF_8)
    }
}
