package dev.dotsuite.ghostboard.core.crypto

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** A decrypted Vault entry. [history] is newest first and holds at most three old secrets. */
data class VaultRecord(
    val id: String,
    val title: String,
    val category: String,
    val secret: String,
    val history: List<String> = emptyList(),
    val expiresAt: String? = null,
    val createdAtMs: Long,
    val updatedAtMs: Long,
) {
    /** The same entry with a new secret, keeping the previous one in history. */
    fun withSecret(newSecret: String, nowMs: Long): VaultRecord {
        if (newSecret == secret) return this
        return copy(
            secret = newSecret,
            history = (listOf(secret) + history).distinct().filter { it != newSecret }.take(MAX_HISTORY),
            updatedAtMs = nowMs,
        )
    }

    companion object {
        const val MAX_HISTORY = 3
    }
}

/**
 * Every field of a record, including its title, is encrypted. The AAD binds the ciphertext
 * to the stable record ID, so rows cannot be swapped, and the ID is portable between devices.
 */
object VaultRecordCodec {
    private const val VERSION = 1

    fun seal(record: VaultRecord, vaultKey: ByteArray): ByteArray {
        val payload = buildJsonObject {
            put("version", VERSION)
            put("title", record.title)
            put("category", record.category)
            put("secret", record.secret)
            putJsonArray("history") { record.history.forEach { add(JsonPrimitive(it)) } }
            put("expires_at", record.expiresAt)
            put("created_at_ms", record.createdAtMs)
            put("updated_at_ms", record.updatedAtMs)
        }.toString().toByteArray(Charsets.UTF_8)
        val nonce = randomBytes(GCM_NONCE_SIZE)
        try {
            return nonce + AesGcm.seal(vaultKey, payload, aad(record.id), nonce)
        } finally {
            payload.fill(0)
        }
    }

    /** @throws AuthenticationFailedException if the key, ID, or ciphertext is wrong. */
    fun open(id: String, sealed: ByteArray, vaultKey: ByteArray): VaultRecord {
        if (sealed.size < GCM_NONCE_SIZE + GCM_TAG_SIZE) {
            throw AuthenticationFailedException(IllegalArgumentException("Record is too short."))
        }
        val plaintext = AesGcm.open(
            vaultKey,
            sealed.copyOfRange(0, GCM_NONCE_SIZE),
            sealed.copyOfRange(GCM_NONCE_SIZE, sealed.size),
            aad(id),
        )
        try {
            val root = Json.parseToJsonElement(plaintext.toString(Charsets.UTF_8)).jsonObject
            return VaultRecord(
                id = id,
                title = root.getValue("title").jsonPrimitive.content,
                category = root.getValue("category").jsonPrimitive.content,
                secret = root.getValue("secret").jsonPrimitive.content,
                history = root.getValue("history").jsonArray.map { it.jsonPrimitive.content },
                expiresAt = root["expires_at"].takeUnless { it == null || it is JsonNull }?.jsonPrimitive?.content,
                createdAtMs = root.getValue("created_at_ms").jsonPrimitive.long,
                updatedAtMs = root.getValue("updated_at_ms").jsonPrimitive.long,
            )
        } finally {
            plaintext.fill(0)
        }
    }

    private fun aad(id: String) = "dotghostboard:android:vault:item:v1:$id".toByteArray(Charsets.UTF_8)
}
