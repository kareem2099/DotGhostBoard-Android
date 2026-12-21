package dev.dotsuite.ghostboard.core.crypto

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same behavior as DotGhostBoard for Linux; the vectors are copied from its tests/vectors. */
class OtpTest {
    private val totp = load("totp_v1.json")
    private val bridge = load("bridge_v1.json")
    private val steam = OtpAccount("superdupersecret".toByteArray(), "Steam", "gamer", digits = 5, encoder = "steam")
    private val gh = OtpAccount("0123456789".toByteArray(), "GitHub", "kareem2099")

    // ── Shared TOTP vectors ──

    @Test
    fun `rfc 6238 and link vectors match the desktop`() {
        assertEquals(1, totp["version"]!!.jsonPrimitive.int)
        totp.array("totp").forEach { case ->
            val account = OtpAccount(
                hex(case.text("secret_hex")),
                algorithm = case.text("algorithm"),
                digits = case.int("digits"),
                period = case.int("period"),
            )
            assertEquals(case.toString(), case.text("code"), Otp.codeFor(account, case.long("time").toDouble()))
        }
        totp.array("links").forEach { case ->
            val account = Otp.parseOtpauth(case.text("uri"))
            assertEquals(case.text("issuer"), account.issuer)
            assertEquals(case.text("account"), account.account)
            assertArrayEquals(hex(case.text("secret_hex")), account.secret)
            assertEquals(case.text("canonical"), Otp.toOtpauth(account))
            if ("time" in case) assertEquals(case.text("code"), Otp.codeFor(account, case.long("time").toDouble()))
            else assertEquals(case.text("counter_code"), Otp.codeFor(account))
        }
        totp["invalid_links"]!!.jsonArray.forEach { link ->
            assertThrows(link.toString(), OtpException::class.java) { Otp.parseOtpauth(link.jsonPrimitive.content) }
        }
        totp.array("steam").forEach { case ->
            val account = OtpAccount(hex(case.text("secret_hex")), digits = 5, encoder = "steam")
            assertEquals(case.text("code"), Otp.codeFor(account, case.long("time").toDouble()))
        }
        totp.array("steam_links").forEach { case ->
            val account = Otp.parseOtpauth(case.text("uri"))
            assertEquals(case.text("canonical"), Otp.toOtpauth(account))
            assertEquals(case.text("code"), Otp.codeFor(account, case.long("time").toDouble()))
        }
    }

    @Test
    fun `steam codes, formatting and verify`() {
        assertEquals("YRGQJ", Otp.codeFor(steam, 3000030.0))
        assertEquals("94R9D", Otp.codeFor(steam, 3000029.0))
        assertEquals("YRGQJ", Otp.formatCode("YRGQJ"))
        assertEquals("482 913", Otp.formatCode("482913"))
        assertEquals("1234 5678", Otp.formatCode("12345678"))
        assertTrue(Otp.verify(steam, "yrgqj", 3000030.0))
        assertFalse(Otp.verify(steam, "AAAAA", 3000030.0))
        assertThrows(OtpException::class.java) { OtpAccount("superdupersecret".toByteArray(), digits = 5) }
        assertThrows(OtpException::class.java) { OtpAccount("superdupersecret".toByteArray(), encoder = "steam") }
    }

    @Test
    fun `seconds left, hotp counters and secret hiding`() {
        assertEquals(15.0, Otp.secondsLeft(gh, 1_700_000_025.0), 0.001)
        val hot = OtpAccount("12345678901234567890".toByteArray(), "Bank", kind = "hotp", counter = 0)
        assertEquals("755224", Otp.codeFor(hot))
        assertEquals("287082", Otp.codeFor(hot.withCounter(1)))
        assertFalse(gh.toString().contains("0123"))
        assertEquals("GitHub (kareem2099)", gh.title)
    }

    @Test
    fun `base32 round trip and lenient input`() {
        val bytes = "hello world!".toByteArray()
        assertArrayEquals(bytes, Otp.decodeSecret(Otp.encodeSecret(bytes)))
        assertArrayEquals(Otp.decodeSecret("JBSWY3DPEHPK3PXP"), Otp.decodeSecret("jbsw y3dp-ehpk 3pxp"))
        assertThrows(OtpException::class.java) { Otp.decodeSecret("JBSW1DPE") }
        assertThrows(OtpException::class.java) { Otp.decodeSecret("A") }
    }

    @Test
    fun `google transfer qr`() {
        val secret = "0123456789".toByteArray()
        fun field(n: Int, wire: Int) = byteArrayOf(((n shl 3) or wire).toByte())
        fun bytesField(n: Int, value: ByteArray) = field(n, 2) + byteArrayOf(value.size.toByte()) + value
        val entry = bytesField(1, secret) + bytesField(2, "GitHub:kareem".toByteArray()) +
            bytesField(3, "GitHub".toByteArray()) + field(4, 0) + byteArrayOf(1) + field(6, 0) + byteArrayOf(2)
        val payload = bytesField(1, entry) + field(3, 0) + byteArrayOf(2) + field(4, 0) + byteArrayOf(1)
        val uri = "otpauth-migration://offline?data=" + Otp.quote(Base64.getEncoder().encodeToString(payload))
        val batch = Otp.parseMigration(uri)
        assertEquals(listOf(OtpAccount(secret, "GitHub", "kareem")), batch.accounts)
        assertEquals(1, batch.batchIndex)
        assertEquals(2, batch.batchSize)
        assertThrows(OtpException::class.java) { Otp.parseMigration("otpauth-migration://offline?data=%FF") }
    }

    // ── Imports and export ──

    @Test
    fun `imports from aegis, 2fas, bitwarden, mafile and text`() {
        val s = steam.secretBase32
        val aegis = """{"header":{"slots":null,"params":null},"db":{"entries":[
            {"type":"totp","name":"kareem2099","issuer":"GitHub","info":{"secret":"${gh.secretBase32}","algo":"SHA1","digits":6,"period":30}},
            {"type":"steam","name":"gamer","issuer":"Steam","info":{"secret":"$s","algo":"SHA1","digits":5,"period":30}},
            {"type":"yandex","name":"y","issuer":"Y","info":{"secret":"$s"}}]}}"""
        val a = OtpImport.parseExport(aegis.toByteArray())
        assertEquals(listOf(gh, steam), a.accounts)
        assertEquals(1, a.skipped.size)

        val twofas = """{"services":[{"name":"Steam","secret":"$s","otp":{"tokenType":"STEAM","account":"gamer"}}]}"""
        assertEquals(listOf(steam), OtpImport.parseExport(twofas.toByteArray()).accounts)

        val bitwarden = """{"items":[{"name":"Steam","login":{"username":"gamer","totp":"steam://$s"}},
            {"name":"GitHub","login":{"username":"kareem2099","totp":"${Otp.toOtpauth(gh)}"}}]}"""
        assertEquals(listOf(steam, gh), OtpImport.parseExport(bitwarden.toByteArray()).accounts)

        val mafile = """{"account_name":"gamer","identity_secret":"x","shared_secret":"${Base64.getEncoder().encodeToString("superdupersecret".toByteArray())}"}"""
        assertEquals(listOf(steam), OtpImport.parseExport(mafile.toByteArray()).accounts)
        assertThrows(OtpException::class.java) {
            OtpImport.parseExport("""{"account_name":"gamer","identity_secret":"x"}""".toByteArray())
        }

        val text = "junk\n\"${Otp.toOtpauth(gh)}\",\n"
        assertEquals(listOf(gh), OtpImport.parseExport(text.toByteArray()).accounts)
        assertThrows(OtpException::class.java) { OtpImport.parseExport("nothing".toByteArray()) }
    }

    @Test
    fun `encrypted aegis export round trips and needs its password`() {
        val hot = OtpAccount("12345678901234567890".toByteArray(), "Bank", "card", kind = "hotp", counter = 7, digits = 8, algorithm = "SHA256")
        val data = OtpExport.buildAegisExport(listOf(gh to false, steam to true, hot to false), "correct horse")
        assertFalse(String(data).contains(gh.secretBase32))
        assertThrows(OtpPasswordRequired::class.java) { OtpImport.parseExport(data) }
        assertThrows(OtpWrongPassword::class.java) { OtpImport.parseExport(data, "wrong horse") }
        assertEquals(listOf(gh, steam, hot), OtpImport.parseExport(data, "correct horse").accounts)
        assertThrows(OtpException::class.java) { OtpExport.buildAegisExport(listOf(gh to false), "short") }
        assertThrows(OtpException::class.java) { OtpExport.buildAegisExport(emptyList(), "long enough") }
    }

    // ── Coverage ──

    @Test
    fun `site keys match the desktop`() {
        mapOf(
            "GitHub (me@x.com)" to "github", "github.com" to "github", "GitHub backup codes" to "github",
            "accounts.google.com" to "google", "Gmail" to "google", "bbc.co.uk" to "bbc",
            "npmjs.com" to "npm", "Vercel 2FA" to "vercel",
        ).forEach { (name, key) -> assertEquals(name, key, OtpCoverage.siteKey(name)) }
        assertEquals("github", OtpCoverage.siteKey("Anything", "https://www.github.com/login"))
        assertTrue(OtpCoverage.sameSite("google", "googlecloud"))
        assertFalse(OtpCoverage.sameSite("x", "xbox"))
        assertTrue(OtpCoverage.isBackupCodes("GitHub recovery codes", "note"))
        assertFalse(OtpCoverage.isBackupCodes("Steam backup codes", "2fa"))
    }

    @Test
    fun `coverage finds gaps and links`() {
        fun record(id: String, title: String, category: String, secret: String = "x") =
            VaultRecord(id, title, category, secret, createdAtMs = 0, updatedAtMs = 0)
        val records = listOf(
            record("g", gh.title, "2fa", Otp.toOtpauth(gh)),
            record("s", steam.title, "2fa", Otp.toOtpauth(steam)),
            record("p1", "github.com", "password"),
            record("n1", "GitHub backup codes", "note"),
            record("p2", "Netflix", "password", "pw\nusername: me\nurl: https://www.netflix.com/login"),
            record("t1", "npm token", "token"),
        )
        val coverage = OtpCoverage.build(records, mapOf("g" to gh, "s" to steam))
        assertEquals(listOf("Netflix"), coverage.missing2fa.map { it.name })
        assertEquals(listOf("Steam"), coverage.missingBackupCodes.map { it.name })
        assertEquals(listOf("p1"), coverage.forOtp("g")!!.passwords)
        assertEquals(listOf("n1"), coverage.forOtp("g")!!.backupCodes)
        val hidden = OtpCoverage.build(records, mapOf("g" to gh, "s" to steam), setOf("netflix"))
        assertTrue(hidden.missing2fa.isEmpty())
        assertNull(coverage.forOtp("p1"))
    }

    // ── QR bridge ──

    @Test
    fun `bridge opens transfers made by the desktop`() {
        for (name in listOf("transfer", "multipart")) {
            val case = bridge[name]!!.jsonObject
            val receiver = QrBridge.Receiver()
            case.array("parts").reversed().forEach { assertTrue(receiver.add(it.jsonPrimitive.content)) }
            assertFalse(receiver.add(case.array("parts").first().jsonPrimitive.content))
            val items = receiver.open(case.text("code").lowercase(), case.long("now"))
            assertEquals(case.array("items").map(::item), items)
        }
    }

    @Test
    fun `bridge seals exactly like the desktop`() {
        val case = bridge["transfer"]!!.jsonObject
        val blob = QrBridge.seal(hex(case.text("plain_hex")), case.text("code"), case.text("id"), hex(case.text("salt_hex")), hex(case.text("nonce_hex")))
        assertArrayEquals(hex(case.text("blob_hex")), blob)
        assertEquals(case.array("parts").map { it.jsonPrimitive.content }, QrBridge.split(blob, case.text("id")))
    }

    @Test
    fun `bridge round trip, wrong codes, expiry and bad parts`() {
        val items = listOf(VaultBackupItem(gh.title, "2fa", Otp.toOtpauth(gh), emptyList(), null))
        val out = QrBridge.buildTransfer(items, nowSeconds = 1_000_000)
        val receiver = QrBridge.Receiver()
        out.parts.forEach { receiver.add(it) }
        assertEquals(items, receiver.open(QrBridge.formatCode(out.code), 1_000_100))
        assertThrows(BridgeException::class.java) { receiver.open(out.code, 1_000_000 + 11 * 60) }
        assertThrows(BridgeException::class.java) { receiver.open(out.code, 1_000_000 - 3 * 60) }

        val case = bridge["transfer"]!!.jsonObject
        val other = QrBridge.Receiver()
        case.array("parts").forEach { other.add(it.jsonPrimitive.content) }
        bridge.array("wrong_codes").forEach { code ->
            assertThrows(BridgeWrongCode::class.java) { other.open(code.jsonPrimitive.content, case.long("now")) }
        }
        bridge.array("invalid_codes").forEach { code ->
            assertThrows(BridgeWrongCode::class.java) { QrBridge.normalizeCode(code.jsonPrimitive.content) }
        }
        bridge.array("invalid_parts").forEach { part ->
            assertThrows(part.toString(), BridgeException::class.java) { QrBridge.Receiver().add(part.jsonPrimitive.content) }
        }
        assertThrows(BridgeException::class.java) { other.add("DGBQ1:ffffffff:1/1:AAAA") }
    }

    @Test
    fun `phone sends small parts a webcam can read`() {
        val items = (1..24).map { VaultBackupItem("Site $it", "2fa", Otp.toOtpauth(gh.withNames("Site $it", "me")), emptyList(), null) }
        val out = QrBridge.buildTransfer(items, nowSeconds = 1_000_000)
        assertTrue(out.parts.size > 1)
        out.parts.forEach { part ->
            assertTrue(Base64.getUrlDecoder().decode(part.substringAfterLast(':')).size <= QrBridge.PHONE_CHUNK_BYTES)
        }
        val receiver = QrBridge.Receiver()
        out.parts.shuffled().forEach { receiver.add(it) }
        assertEquals(items, receiver.open(out.code, 1_000_000))
    }

    // ── Helpers ──

    private fun item(element: JsonElement): VaultBackupItem {
        val o = element.jsonObject
        return VaultBackupItem(
            o.text("title"), o.text("category"), o.text("secret"),
            o["history"]!!.jsonArray.map { it.jsonPrimitive.content },
            o["expires_at"].takeIf { it !is JsonNull }?.jsonPrimitive?.content,
        )
    }

    private fun load(name: String): JsonObject {
        val stream = checkNotNull(javaClass.getResourceAsStream("/vectors/$name")) { "Missing vector file $name" }
        return Json.parseToJsonElement(stream.bufferedReader().use { it.readText() }).jsonObject
    }

    private fun JsonObject.array(key: String) = getValue(key).jsonArray
    private fun JsonElement.text(key: String) = jsonObject.getValue(key).jsonPrimitive.content
    private fun JsonElement.int(key: String) = jsonObject.getValue(key).jsonPrimitive.int
    private fun JsonElement.long(key: String) = jsonObject.getValue(key).jsonPrimitive.long
    private operator fun JsonElement.contains(key: String): Boolean = jsonObject.containsKey(key)

    private fun hex(text: String) = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
