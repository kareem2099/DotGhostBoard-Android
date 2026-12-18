package dev.dotsuite.ghostboard

import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.dotsuite.ghostboard.core.clipboard.AutoTagger
import dev.dotsuite.ghostboard.core.clipboard.SecretDetector
import dev.dotsuite.ghostboard.core.crypto.AesGcm
import dev.dotsuite.ghostboard.core.crypto.Hkdf
import dev.dotsuite.ghostboard.core.crypto.PasswordKdf
import dev.dotsuite.ghostboard.core.crypto.VaultBackup
import dev.dotsuite.ghostboard.core.crypto.VaultBackupException
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the desktop vectors on ART and times Argon2id on real hardware. */
@RunWith(AndroidJUnit4::class)
class CryptoDeviceTest {
    private val crypto = load("crypto.json")
    private val backup = load("vault_backup.json")

    @Test
    fun argon2idTiming() {
        val vector = crypto.getValue("argon2id").jsonArray.first().jsonObject
        val password = vector.text("password").toByteArray(Charsets.UTF_8)
        val salt = Base64.getDecoder().decode(vector.text("salt"))

        val runs = List(RUNS) {
            val start = SystemClock.elapsedRealtime()
            val key = PasswordKdf.argon2id(password, salt)
            val elapsed = SystemClock.elapsedRealtime() - start
            assertEquals(vector.text("key"), key.toHex())
            elapsed
        }
        val warm = runs.drop(1).sorted()
        Log.i(TAG, "device=${Build.MANUFACTURER} ${Build.MODEL} sdk=${Build.VERSION.SDK_INT} abi=${Build.SUPPORTED_ABIS[0]}")
        Log.i(TAG, "maxHeapMiB=${Runtime.getRuntime().maxMemory() / MIB}")
        Log.i(TAG, "argon2idColdMs=${runs.first()} warmMedianMs=${warm[warm.size / 2]} warmMaxMs=${warm.last()} allMs=$runs")
    }

    @Test
    fun primitivesMatchDesktop() {
        crypto.getValue("argon2id").jsonArray.map { it.jsonObject }.forEach { vector ->
            val key = PasswordKdf.argon2id(
                vector.text("password").toByteArray(Charsets.UTF_8),
                Base64.getDecoder().decode(vector.text("salt")),
            )
            assertEquals(vector.text("name"), vector.text("key"), key.toHex())
        }
        crypto.getValue("vault_key_hkdf").jsonArray.map { it.jsonObject }.forEach { vector ->
            val key = Hkdf.sha256(vector.text("base_key").fromHex(), vector.text("info").toByteArray())
            assertEquals(vector.text("key"), key.toHex())
        }
        crypto.getValue("aes_gcm").jsonArray.map { it.jsonObject }.forEach { vector ->
            val aad = vector.getValue("aad").takeUnless { it is JsonNull }?.jsonPrimitive?.content?.toByteArray()
            val plaintext = AesGcm.openToken(vector.text("key").fromHex(), vector.text("token"), aad)
            assertEquals(vector.text("name"), vector.text("plaintext"), plaintext)
        }
    }

    @Test
    fun backupsMatchDesktop() {
        backup.getValue("valid").jsonArray.map { it.jsonObject }.forEach { vector ->
            val items = VaultBackup.open(vector.packageBytes(), vector.text("passphrase"))
            assertEquals(vector.text("name"), vector.getValue("items").jsonArray.size, items.size)
        }
        backup.getValue("invalid").jsonArray.map { it.jsonObject }.forEach { vector ->
            try {
                VaultBackup.open(vector.packageBytes(), vector.text("passphrase"))
                fail("${vector.text("name")} was accepted")
            } catch (error: VaultBackupException) {
                assertEquals(vector.text("name"), vector.text("error").uppercase(), error.error.name)
            }
        }
    }

    /** Android's regex engine isn't Java's, so the detector's rules are checked on it too. */
    @Test
    fun clipboardRulesMatchDesktop() {
        val differences = load("clipboard.json").getValue("samples").jsonArray.map { it.jsonObject }.mapNotNull { sample ->
            val text = sample.text("text")
            val type = sample.getValue("secret_type").takeUnless { it is JsonNull }?.jsonPrimitive?.content
            val tags = sample.getValue("tags").jsonArray.map { it.jsonPrimitive.content }
            val actualType = SecretDetector.analyze(text)
            val actualTags = AutoTagger.detect(text)
            if (type == actualType && tags == actualTags) null else "${text.take(40)}: $type/$actualType $tags/$actualTags"
        }
        assertEquals(emptyList<String>(), differences)
    }

    private fun load(name: String): JsonObject {
        val stream = checkNotNull(javaClass.getResourceAsStream("/vectors/$name")) { "Missing vector file $name" }
        return Json.parseToJsonElement(stream.bufferedReader().use { it.readText() }).jsonObject
    }

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content
    private fun JsonObject.packageBytes(): ByteArray = Base64.getDecoder().decode(text("package"))
    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    private fun String.fromHex() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private companion object {
        const val TAG = "DGB_CRYPTO"
        const val RUNS = 6
        const val MIB = 1024 * 1024
    }
}
