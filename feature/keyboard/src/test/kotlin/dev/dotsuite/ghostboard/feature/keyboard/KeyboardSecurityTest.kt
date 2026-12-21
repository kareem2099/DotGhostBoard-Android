package dev.dotsuite.ghostboard.feature.keyboard

import dev.dotsuite.ghostboard.core.clipboard.FieldInfo
import dev.dotsuite.ghostboard.core.crypto.VaultRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardSecurityTest {
    private val plainField = FieldInfo(isPassword = false, isNumericPassword = false, noPersonalizedLearning = false, isOwnApp = false)
    private val passwordField = FieldInfo(isPassword = true, isNumericPassword = false, noPersonalizedLearning = false, isOwnApp = false)
    private val privateField = FieldInfo(isPassword = false, isNumericPassword = false, noPersonalizedLearning = true, isOwnApp = false)
    private val ownAppField = FieldInfo(isPassword = true, isNumericPassword = false, noPersonalizedLearning = true, isOwnApp = true)

    @Test
    fun flagSecureStaysEnabledInPasswordPrivateAndOwnAppFields() {
        assertTrue(KeyboardSecurity.shouldSecureWindow(locked = true, field = passwordField, vaultOpen = false, hasOffer = false, hasTypedPassword = false))
        assertTrue(KeyboardSecurity.shouldSecureWindow(locked = true, field = privateField, vaultOpen = false, hasOffer = false, hasTypedPassword = false))
        assertTrue(KeyboardSecurity.shouldSecureWindow(locked = true, field = ownAppField, vaultOpen = false, hasOffer = false, hasTypedPassword = false))
        assertTrue(KeyboardSecurity.shouldSecureWindow(locked = false, field = privateField, vaultOpen = false, hasOffer = false, hasTypedPassword = false))
        assertTrue(KeyboardSecurity.shouldSecureWindow(locked = true, field = plainField, vaultOpen = true, hasOffer = false, hasTypedPassword = false))
        assertTrue(KeyboardSecurity.shouldSecureWindow(locked = true, field = plainField, vaultOpen = false, hasOffer = true, hasTypedPassword = false))
        assertTrue(KeyboardSecurity.shouldSecureWindow(locked = true, field = plainField, vaultOpen = false, hasOffer = false, hasTypedPassword = true))
        assertTrue(KeyboardSecurity.shouldSecureWindow(locked = false, field = plainField, vaultOpen = false, hasOffer = false, hasTypedPassword = false))
    }

    @Test
    fun flagSecureOnlyClearsWhenLockedInPlainFieldWithNoSensitiveState() {
        assertFalse(KeyboardSecurity.shouldSecureWindow(locked = true, field = plainField, vaultOpen = false, hasOffer = false, hasTypedPassword = false))
    }

    @Test
    fun stealthModeSuppressesKeyFeedbackInPasswordAndPrivateFields() {
        assertTrue(KeyboardSecurity.shouldSuppressKeyFeedback(passwordField))
        assertTrue(KeyboardSecurity.shouldSuppressKeyFeedback(privateField))
        assertTrue(KeyboardSecurity.shouldSuppressKeyFeedback(ownAppField))
        assertFalse(KeyboardSecurity.shouldSuppressKeyFeedback(plainField))
    }

    @Test
    fun vaultAccessAndGeneratorRespectLockAndPrivateGuards() {
        assertTrue(KeyboardSecurity.canAccessVault(locked = false, field = plainField))
        assertTrue(KeyboardSecurity.canAccessVault(locked = false, field = passwordField))
        assertFalse(KeyboardSecurity.canAccessVault(locked = true, field = passwordField))
        assertFalse(KeyboardSecurity.canAccessVault(locked = false, field = ownAppField))

        assertTrue(KeyboardSecurity.canGeneratePassword(locked = false, field = passwordField))
        assertFalse(KeyboardSecurity.canGeneratePassword(locked = true, field = passwordField))
        assertFalse(KeyboardSecurity.canGeneratePassword(locked = false, field = plainField))
        assertFalse(KeyboardSecurity.canGeneratePassword(locked = false, field = ownAppField))
        assertFalse(
            KeyboardSecurity.canGeneratePassword(
                locked = false,
                field = passwordField.copy(noPersonalizedLearning = true),
            ),
        )
    }

    @Test
    fun nonPasswordFieldsRequireConfirmationBeforeInsertingVaultSecrets() {
        assertTrue(KeyboardSecurity.requiresNonPasswordConfirmation(plainField))
        assertTrue(KeyboardSecurity.requiresNonPasswordConfirmation(privateField))
        assertFalse(KeyboardSecurity.requiresNonPasswordConfirmation(passwordField))
    }

    @Test
    fun appAwareVaultRankingPromotesMatchingRecordsFirst() {
        val records = listOf(
            record("1", "AWS Prod", "api_key"),
            record("2", "GitHub Personal", "password"),
            record("3", "Slack Work", "password"),
            record("4", "github-deploy-token", "token"),
        )
        val ranked = KeyboardSecurity.rankVaultRecords(
            records = records,
            query = "",
            appTitle = "GitHub",
            packageName = "com.github.android",
            maxResults = 10,
        )
        assertEquals(listOf("2", "4", "1", "3"), ranked.map { it.first.id })
        assertEquals(listOf(true, true, false, false), ranked.map { it.second })
    }

    @Test
    fun appAwareRankingIgnoresGenericPackageSegmentsLikeComOrAndroid() {
        val tokens = KeyboardSecurity.focusedAppTokens(appTitle = null, packageName = "com.android.app.org")
        assertTrue(tokens.isEmpty())
        val realTokens = KeyboardSecurity.focusedAppTokens(appTitle = "Bitwarden", packageName = "com.x8bit.bitwarden")
        assertTrue("bitwarden" in realTokens)
        assertFalse("com" in realTokens)
    }

    @Test
    fun vaultQueryMatchesTitleOrCategory() {
        val records = listOf(
            record("1", "Main Server", "ssh"),
            record("2", "Email", "password"),
        )
        val byCategory = KeyboardSecurity.rankVaultRecords(records, "ssh", null, null, 10)
        assertEquals(listOf("1"), byCategory.map { it.first.id })
    }

    @Test
    fun wordDeleteLengthHandlesWordsSpacesSymbolsAndArabic() {
        assertEquals(0, KeyboardSecurity.wordDeleteLength(""))
        assertEquals(0, KeyboardSecurity.wordDeleteLength(null))
        assertEquals(5, KeyboardSecurity.wordDeleteLength("hello world"))
        assertEquals(7, KeyboardSecurity.wordDeleteLength("hello world  "))
        assertEquals(3, KeyboardSecurity.wordDeleteLength("   "))
        assertEquals(4, KeyboardSecurity.wordDeleteLength("ssh user@host"))
        assertEquals(5, KeyboardSecurity.wordDeleteLength("مرحبا بالعالم".substring(0, 5)))
        assertEquals(7, KeyboardSecurity.wordDeleteLength("مرحبا بالعالم"))
    }

    @Test
    fun cursorStepsAccumulatesFractionalPixelsAccurately() {
        assertEquals(0 to 10f, KeyboardSecurity.cursorSteps(10f, 14f))
        assertEquals(2 to 4f, KeyboardSecurity.cursorSteps(32f, 14f))
        assertEquals(-2 to -3f, KeyboardSecurity.cursorSteps(-31f, 14f))
        assertEquals(0 to 5f, KeyboardSecurity.cursorSteps(5f, 0f))
    }

    private val githubLink = "otpauth://totp/GitHub:kareem2099?secret=GEZDGNBVGE&issuer=GitHub"

    @Test
    fun twoFactorRecordsTypeTheCurrentCodeNeverTheLink() {
        val otp = record("g", "GitHub (kareem2099)", "2fa").copy(secret = githubLink)
        val code = KeyboardSecurity.textToType(otp, 1_700_000_000.0)!!
        assertTrue(code.matches(Regex("[0-9]{6}")))
        assertFalse(code.contains("otpauth"))
        assertEquals("secret-p", KeyboardSecurity.textToType(record("p", "GitHub", "password"), 1_700_000_000.0))
        assertNull(KeyboardSecurity.textToType(otp.copy(secret = "not a link"), 0.0))
        val counter = otp.copy(secret = "otpauth://hotp/Bank?secret=GEZDGNBVGE&counter=3")
        assertNull(KeyboardSecurity.textToType(counter, 0.0))
    }

    @Test
    fun twoFactorCodesSkipTheExtraTapAndLeadInCodeFields() {
        val otp = record("g", "GitHub (kareem2099)", "2fa").copy(secret = githubLink)
        val pw = record("p", "GitHub", "password")
        val broken = record("b", "Broken", "2fa")
        assertFalse(KeyboardSecurity.needsConfirmBeforeTyping(otp, plainField))
        assertTrue(KeyboardSecurity.needsConfirmBeforeTyping(pw, plainField))

        val normal = KeyboardSecurity.rankVaultRecords(listOf(pw, otp, broken), "", null, null, 10)
        assertEquals(listOf("p", "g"), normal.map { it.first.id })
        val code = KeyboardSecurity.rankVaultRecords(listOf(pw, otp, broken), "", null, null, 10, codeField = true)
        assertEquals(listOf("g", "p"), code.map { it.first.id })

        assertTrue(KeyboardSecurity.looksLikeCodeField("Enter the 6-digit code", null, numeric = false))
        assertTrue(KeyboardSecurity.looksLikeCodeField(null, "otp_input", numeric = false))
        assertTrue(KeyboardSecurity.looksLikeCodeField("أدخل الرمز", null, numeric = false))
        assertTrue(KeyboardSecurity.looksLikeCodeField(null, null, numeric = true))
        assertFalse(KeyboardSecurity.looksLikeCodeField("Search messages", "search", numeric = false))
        assertFalse(KeyboardSecurity.looksLikeCodeField("Postcode", null, numeric = false))
    }

    private fun record(id: String, title: String, category: String) = VaultRecord(
        id = id,
        title = title,
        category = category,
        secret = "secret-$id",
        createdAtMs = 1L,
        updatedAtMs = 1L,
    )
}
