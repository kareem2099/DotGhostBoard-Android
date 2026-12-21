package dev.dotsuite.ghostboard.core.crypto

import java.util.Base64
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.generators.SCrypt
import org.bouncycastle.crypto.params.KeyParameter

/**
 * Reading other authenticator apps' export files and writing an encrypted Aegis export,
 * matching DotGhostBoard for Linux (`otp_import.py`, `otp_export.py`).
 */
class OtpPasswordRequired(val app: String) : Exception("$app export is encrypted.")

class OtpWrongPassword(val app: String) : Exception("Wrong password for the $app export.")

data class OtpImportResult(
    val app: String,
    val accounts: MutableList<OtpAccount> = mutableListOf(),
    val skipped: MutableList<String> = mutableListOf(),
)

object OtpImport {
    const val MAX_EXPORT_BYTES = 20 * 1024 * 1024
    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonElement?.str(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonElement?.int(default: Int): Int =
        (this as? JsonPrimitive)?.contentOrNull?.trim()?.toDoubleOrNull()?.toInt() ?: default

    private fun JsonObject.obj(key: String): JsonObject = (this[key] as? JsonObject) ?: JsonObject(emptyMap())

    private fun JsonObject.arr(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()

    private fun algo(value: String) = value.ifEmpty { "SHA1" }.uppercase().replace("-", "")

    private fun add(result: OtpImportResult, label: String, build: () -> OtpAccount) {
        try {
            result.accounts += build()
        } catch (error: OtpException) {
            result.skipped += "${label.ifEmpty { "An entry" }}: ${error.message}"
        }
    }

    private fun hex(text: String): ByteArray {
        require(text.length % 2 == 0)
        return ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    // ── Aegis ──

    private fun aegisDecrypt(doc: JsonObject, password: String?): JsonObject {
        if (password == null) throw OtpPasswordRequired("Aegis")
        val header = doc.obj("header")
        var master: ByteArray? = null
        for (slotElement in header.arr("slots")) {
            val slot = slotElement as? JsonObject ?: continue
            if (slot["type"].int(-1) != 1) continue
            try {
                val n = slot["n"].int(0)
                val r = slot["r"].int(0)
                val p = slot["p"].int(0)
                if (n > (1 shl 20) || r > 32 || p > 16 || n < 2) continue
                val key = SCrypt.generate(password.toByteArray(Charsets.UTF_8), hex(slot["salt"].str()), n, r, p, 32)
                val params = slot.obj("key_params")
                master = AesGcm.open(key, hex(params["nonce"].str()), hex(slot["key"].str()) + hex(params["tag"].str()))
                break
            } catch (_: AuthenticationFailedException) {
                continue
            } catch (_: IllegalArgumentException) {
                continue
            }
        }
        if (master == null) throw OtpWrongPassword("Aegis")
        val params = header.obj("params")
        val plain = try {
            AesGcm.open(
                master,
                hex(params["nonce"].str()),
                Base64.getDecoder().decode(doc["db"].str()) + hex(params["tag"].str()),
            )
        } catch (_: Exception) {
            throw OtpException("The Aegis export is damaged.")
        }
        return json.parseToJsonElement(plain.toString(Charsets.UTF_8)) as? JsonObject
            ?: throw OtpException("The Aegis export is damaged.")
    }

    fun parseAegis(doc: JsonObject, password: String? = null): OtpImportResult {
        val db = when (val raw = doc["db"]) {
            is JsonPrimitive -> aegisDecrypt(doc, password)
            is JsonObject -> raw
            else -> throw OtpException("This isn't an Aegis export.")
        }
        val result = OtpImportResult("Aegis")
        for (element in db.arr("entries")) {
            val entry = element as? JsonObject ?: continue
            var kind = entry["type"].str().lowercase()
            val info = entry.obj("info")
            val label = entry["issuer"].str().ifEmpty { entry["name"].str() }
            var encoder = ""
            if (kind == Otp.STEAM) {
                kind = "totp"
                encoder = Otp.STEAM
            }
            if (kind != "totp" && kind != "hotp") {
                result.skipped += "${label.ifEmpty { "An entry" }}: ${kind.ifEmpty { "unknown" }} codes aren't supported."
                continue
            }
            add(result, label) {
                OtpAccount(
                    secret = Otp.decodeSecret(info["secret"].str()),
                    issuer = entry["issuer"].str().trim(),
                    account = entry["name"].str().trim(),
                    kind = kind,
                    algorithm = algo(info["algo"].str()),
                    digits = if (encoder.isNotEmpty()) Otp.STEAM_DIGITS else info["digits"].int(6),
                    period = info["period"].int(30),
                    counter = info["counter"].int(0).toLong(),
                    encoder = encoder,
                )
            }
        }
        return result
    }

    // ── 2FAS ──

    private fun twofasDecrypt(blob: String, password: String?): List<JsonElement> {
        if (password == null) throw OtpPasswordRequired("2FAS")
        val parts = blob.split(":")
        if (parts.size != 3) throw OtpException("The 2FAS backup is damaged.")
        val (data, salt, iv) = try {
            parts.map { Base64.getDecoder().decode(it) }
        } catch (_: IllegalArgumentException) {
            throw OtpException("The 2FAS backup is damaged.")
        }
        val gen = PKCS5S2ParametersGenerator(SHA256Digest())
        gen.init(password.toByteArray(Charsets.UTF_8), salt, 10_000)
        val key = (gen.generateDerivedParameters(256) as KeyParameter).key
        val plain = try {
            AesGcm.open(key, iv, data)
        } catch (_: AuthenticationFailedException) {
            throw OtpWrongPassword("2FAS")
        } catch (_: IllegalArgumentException) {
            throw OtpException("The 2FAS backup is damaged.")
        }
        return (json.parseToJsonElement(plain.toString(Charsets.UTF_8)) as? JsonArray).orEmpty()
    }

    fun parseTwofas(doc: JsonObject, password: String? = null): OtpImportResult {
        var services = doc.arr("services")
        if (services.isEmpty() && doc["servicesEncrypted"].str().isNotEmpty()) {
            services = twofasDecrypt(doc["servicesEncrypted"].str(), password)
        }
        val result = OtpImportResult("2FAS")
        for (element in services) {
            val service = element as? JsonObject ?: continue
            val otp = service.obj("otp")
            val name = service["name"].str().trim()
            var kind = otp["tokenType"].str().ifEmpty { "TOTP" }.lowercase()
            var encoder = ""
            if (kind == Otp.STEAM) {
                kind = "totp"
                encoder = Otp.STEAM
            }
            if (kind != "totp" && kind != "hotp") {
                result.skipped += "${name.ifEmpty { "An entry" }}: ${kind.uppercase()} codes aren't supported."
                continue
            }
            add(result, name) {
                OtpAccount(
                    secret = Otp.decodeSecret(service["secret"].str()),
                    issuer = name.ifEmpty { otp["issuer"].str() }.trim(),
                    account = otp["account"].str().ifEmpty { otp["label"].str() }.trim(),
                    kind = kind,
                    algorithm = algo(otp["algorithm"].str()),
                    digits = if (encoder.isNotEmpty()) Otp.STEAM_DIGITS else otp["digits"].int(0).takeIf { it != 0 } ?: 6,
                    period = otp["period"].int(0).takeIf { it != 0 } ?: 30,
                    counter = otp["counter"].int(0).toLong(),
                    encoder = encoder,
                )
            }
        }
        return result
    }

    // ── Bitwarden ──

    fun parseBitwarden(doc: JsonObject): OtpImportResult {
        if ((doc["encrypted"] as? JsonPrimitive)?.contentOrNull == "true") {
            throw OtpException(
                "Encrypted Bitwarden exports aren't supported. Export as unencrypted .json, import it, then delete the file.",
            )
        }
        val result = OtpImportResult("Bitwarden")
        for (element in doc.arr("items")) {
            val item = element as? JsonObject ?: continue
            val login = item.obj("login")
            val totp = login["totp"].str().trim()
            if (totp.isEmpty()) continue
            val name = item["name"].str().trim()
            val username = login["username"].str().trim()
            when {
                totp.lowercase().startsWith("otpauth://") -> add(result, name) { Otp.parseOtpauth(totp) }
                totp.lowercase().startsWith("steam://") -> add(result, name) {
                    OtpAccount(
                        Otp.decodeSecret(totp.substring("steam://".length)),
                        issuer = name.ifEmpty { "Steam" },
                        account = username,
                        digits = Otp.STEAM_DIGITS,
                        encoder = Otp.STEAM,
                    )
                }
                else -> add(result, name) { OtpAccount(Otp.decodeSecret(totp), issuer = name, account = username) }
            }
        }
        return result
    }

    // ── Steam Desktop Authenticator ──

    fun parseSteamMaFile(doc: JsonObject): OtpImportResult {
        val result = OtpImportResult("Steam Desktop Authenticator")
        val name = doc["account_name"].str().trim()
        val raw = doc["shared_secret"].str()
        if (raw.isEmpty()) {
            throw OtpException(
                "This .maFile is encrypted. In Steam Desktop Authenticator, remove the encryption, import the file, then delete it.",
            )
        }
        val secret = try {
            Base64.getDecoder().decode(raw)
        } catch (_: IllegalArgumentException) {
            throw OtpException("The .maFile's shared secret is damaged.")
        }
        add(result, name) {
            OtpAccount(secret, issuer = "Steam", account = name, digits = Otp.STEAM_DIGITS, encoder = Otp.STEAM)
        }
        return result
    }

    // ── Text ──

    fun parseText(text: String): OtpImportResult {
        val result = OtpImportResult("text")
        for (rawLine in text.lines()) {
            val line = rawLine.trim().trimEnd(',').trim().trim('"', '\'')
            if (!Otp.looksLikeOtpauth(line)) continue
            try {
                result.accounts += Otp.parseAny(line)
            } catch (error: OtpException) {
                result.skipped += error.message.orEmpty()
            }
        }
        return result
    }

    /** Detects the export format and reads its accounts. */
    fun parseExport(data: ByteArray, password: String? = null): OtpImportResult {
        if (data.size > MAX_EXPORT_BYTES) throw OtpException("The file is too large to be an authenticator export.")
        val text = try {
            Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString().removePrefix("﻿")
        } catch (_: java.nio.charset.CharacterCodingException) {
            throw OtpException("This file isn't a text or JSON export.")
        }
        val doc = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        }
        val result = when {
            doc == null -> parseText(text)
            "header" in doc && "db" in doc -> parseAegis(doc, password)
            "services" in doc || "servicesEncrypted" in doc -> parseTwofas(doc, password)
            "items" in doc || "encrypted" in doc -> parseBitwarden(doc)
            "shared_secret" in doc || ("account_name" in doc && "identity_secret" in doc) -> parseSteamMaFile(doc)
            else -> parseText(text)
        }
        if (result.accounts.isEmpty() && result.skipped.isEmpty()) throw OtpException("No 2FA accounts were found in this file.")
        return result
    }
}

/** Encrypted Aegis vault export (scrypt N=2^15, r=8, p=1; AES-256-GCM), like the desktop. */
object OtpExport {
    const val MIN_PASSWORD = 8
    private const val N = 1 shl 15
    private const val R = 8
    private const val P = 1

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    fun buildAegisExport(accounts: List<Pair<OtpAccount, Boolean>>, password: String): ByteArray {
        if (password.length < MIN_PASSWORD) throw OtpException("Use an export password of at least $MIN_PASSWORD characters.")
        if (accounts.isEmpty()) throw OtpException("There are no 2FA accounts to export.")
        val db = buildJsonObject {
            put("version", 2)
            putJsonArray("entries") {
                accounts.forEach { (account, favorite) ->
                    add(buildJsonObject {
                        put("type", if (account.isSteam) Otp.STEAM else account.kind)
                        put("uuid", UUID.randomUUID().toString())
                        put("name", account.account)
                        put("issuer", account.issuer)
                        put("note", "")
                        put("favorite", favorite)
                        put("icon", JsonNull)
                        putJsonObject("info") {
                            put("secret", account.secretBase32)
                            put("algo", account.algorithm)
                            put("digits", account.digits)
                            if (account.kind == "hotp") put("counter", account.counter) else put("period", account.period)
                        }
                        put("group", JsonNull)
                    })
                }
            }
        }.toString().toByteArray(Charsets.UTF_8)
        val master = randomBytes(32)
        val salt = randomBytes(32)
        val slotKey = SCrypt.generate(password.toByteArray(Charsets.UTF_8), salt, N, R, P, 32)
        val keyNonce = randomBytes(12)
        val wrapped = AesGcm.seal(slotKey, master, nonce = keyNonce)
        val dbNonce = randomBytes(12)
        val sealedDb = AesGcm.seal(master, db, nonce = dbNonce)
        master.fill(0)
        slotKey.fill(0)
        val doc = buildJsonObject {
            put("version", 1)
            putJsonObject("header") {
                putJsonArray("slots") {
                    add(buildJsonObject {
                        put("type", 1)
                        put("uuid", UUID.randomUUID().toString())
                        put("key", wrapped.copyOfRange(0, wrapped.size - 16).hex())
                        putJsonObject("key_params") {
                            put("nonce", keyNonce.hex())
                            put("tag", wrapped.copyOfRange(wrapped.size - 16, wrapped.size).hex())
                        }
                        put("n", N)
                        put("r", R)
                        put("p", P)
                        put("salt", salt.hex())
                        put("repaired", true)
                        put("is_backup", false)
                    })
                }
                putJsonObject("params") {
                    put("nonce", dbNonce.hex())
                    put("tag", sealedDb.copyOfRange(sealedDb.size - 16, sealedDb.size).hex())
                }
            }
            put("db", Base64.getEncoder().encodeToString(sealedDb.copyOfRange(0, sealedDb.size - 16)))
        }
        return doc.toString().toByteArray(Charsets.UTF_8)
    }
}
