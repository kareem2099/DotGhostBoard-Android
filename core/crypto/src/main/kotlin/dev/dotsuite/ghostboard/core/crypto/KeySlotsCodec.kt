package dev.dotsuite.ghostboard.core.crypto

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

object KeySlotsCodec {
    private const val VERSION = 1

    fun encode(slots: KeySlots): String = buildJsonObject {
        put("version", VERSION)
        put("salt", slots.salt.base64())
        put("password", slots.password.encoded())
        slots.recovery?.let { put("recovery", it.encoded()) }
        slots.biometric?.let {
            put("biometric_iv", it.iv.base64())
            put("biometric", it.wrapped.base64())
        }
        slots.capturePublicKey?.let { put("capture_public", it.base64()) }
        put("recovery_confirmed", slots.recoveryConfirmed)
        put("last_full_unlock_ms", slots.lastFullUnlockAtMs)
        put("last_full_unlock_boot", slots.lastFullUnlockBootCount)
        put("failed_attempts", slots.failedAttempts)
        put("retry_not_before_ms", slots.retryNotBeforeMs)
    }.toString()

    /** @throws IllegalArgumentException if the content is corrupted or from a newer version. */
    fun decode(text: String): KeySlots {
        try {
            val root = Json.parseToJsonElement(text).jsonObject
            require(root.int("version") == VERSION) { "Unsupported key slot version." }
            val biometric = root.text("biometric")?.let {
                BiometricSlot(checkNotNull(root.text("biometric_iv")).unbase64(), it.unbase64())
            }
            return KeySlots(
                salt = checkNotNull(root.text("salt")).unbase64(),
                password = WrappedKey.decode(checkNotNull(root.text("password"))),
                recovery = root.text("recovery")?.let(WrappedKey::decode),
                biometric = biometric,
                recoveryConfirmed = root.getValue("recovery_confirmed").jsonPrimitive.boolean,
                lastFullUnlockAtMs = root.getValue("last_full_unlock_ms").jsonPrimitive.long,
                lastFullUnlockBootCount = root.int("last_full_unlock_boot"),
                failedAttempts = root.int("failed_attempts"),
                retryNotBeforeMs = root.getValue("retry_not_before_ms").jsonPrimitive.long,
                capturePublicKey = root.text("capture_public")?.unbase64(),
            )
        } catch (error: IllegalStateException) {
            throw IllegalArgumentException("Corrupted key slots.", error)
        } catch (error: NoSuchElementException) {
            throw IllegalArgumentException("Corrupted key slots.", error)
        }
    }

    private fun JsonObject.int(name: String) = getValue(name).jsonPrimitive.int
    private fun JsonObject.text(name: String) = this[name]?.jsonPrimitive?.content
    private fun ByteArray.base64() = Base64.getEncoder().encodeToString(this)
    private fun String.unbase64() = Base64.getDecoder().decode(this)
}
