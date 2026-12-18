package dev.dotsuite.ghostboard.core.clipboard

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardVectorsTest {
    @org.junit.Test fun passwordOfferChecksPermissionBeforeReadingField() {
        val password = FieldInfo(true, false, false, false)
        for ((field, enabled) in listOf(password to false, password.copy(isOwnApp = true) to true,
            password.copy(noPersonalizedLearning = true) to true, password.copy(isPassword = false) to true)) {
            org.junit.Assert.assertNull(CapturePolicy.readPasswordForOffer(field, enabled) { error("Private field read") })
        }
        org.junit.Assert.assertEquals("demo1234", CapturePolicy.readPasswordForOffer(password, true) { "demo1234" })
    }

    private val samples = checkNotNull(javaClass.getResourceAsStream("/vectors/clipboard.json"))
        .bufferedReader().use { Json.parseToJsonElement(it.readText()) }
        .jsonObject.getValue("samples").jsonArray.map { it.jsonObject }

    @Test
    fun `detector matches desktop`() {
        assertTrue(samples.size > 40)
        val differences = samples.mapNotNull { sample ->
            val text = sample.getValue("text").jsonPrimitive.content
            val expected = sample.getValue("secret_type").takeUnless { it is JsonNull }?.jsonPrimitive?.content
            val actual = SecretDetector.analyze(text)
            if (expected == actual) null else "${text.take(40)}: expected $expected, got $actual"
        }
        assertEquals(emptyList<String>(), differences)
    }

    @Test
    fun `tagger matches desktop`() {
        val differences = samples.mapNotNull { sample ->
            val text = sample.getValue("text").jsonPrimitive.content
            val expected = sample.getValue("tags").jsonArray.map { it.jsonPrimitive.content }
            val actual = AutoTagger.detect(text)
            if (expected == actual) null else "${text.take(40)}: expected $expected, got $actual"
        }
        assertEquals(emptyList<String>(), differences)
    }
}

class CapturePolicyTest {
    private val login = FieldInfo(isPassword = true, isNumericPassword = false, noPersonalizedLearning = false, isOwnApp = false)

    @Test
    fun `secrets never go straight to history`() {
        assertEquals(CaptureDecision.ASK_THEN_DISCARD, CapturePolicy.classifyClip("P@ssw0rd#Example9", false))
        assertEquals(CaptureDecision.ASK_THEN_DISCARD, CapturePolicy.classifyClip("password=Hunter2Example", false))
    }

    @Test
    fun `clips marked sensitive by another app are never saved without asking`() {
        assertEquals(CaptureDecision.ASK_THEN_DISCARD, CapturePolicy.classifyClip("plain words here", true))
    }

    @Test
    fun `passwords without symbols still get asked about`() {
        assertEquals(CaptureDecision.ASK_THEN_HISTORY, CapturePolicy.classifyClip("Summer2030Blue", false))
        assertEquals(CaptureDecision.ASK_THEN_HISTORY, CapturePolicy.classifyClip("kareem12345", false))
    }

    @Test
    fun `ordinary text goes to history`() {
        listOf(
            "hello there",
            "مرحبا بالعالم",
            "https://example.com/page",
            "person@example.com",
            "01012345678",
            "kebab-case-name",
            "550e8400-e29b-41d4-a716-446655440000",
            "justlowercase",
        ).forEach { assertEquals(it, CaptureDecision.HISTORY, CapturePolicy.classifyClip(it, false)) }
    }

    @Test
    fun `blank and oversized text are ignored`() {
        assertEquals(CaptureDecision.IGNORE, CapturePolicy.classifyClip("   ", false))
        assertEquals(CaptureDecision.IGNORE, CapturePolicy.classifyClip("a".repeat(CapturePolicy.MAX_CLIP_LENGTH + 1), false))
    }

    @Test
    fun `typed passwords can only be offered from password fields`() {
        assertTrue(CapturePolicy.mayOfferTypedPassword(login, "abcd"))
        assertFalse(CapturePolicy.mayOfferTypedPassword(login.copy(isPassword = false), "secret-value"))
        assertFalse(CapturePolicy.mayOfferTypedPassword(login, "abc"))
        assertFalse(CapturePolicy.mayOfferTypedPassword(login, "    "))
    }

    @Test
    fun `private fields and this app are never offered`() {
        assertFalse(CapturePolicy.mayOfferTypedPassword(login.copy(noPersonalizedLearning = true), "secret-value"))
        assertFalse(CapturePolicy.mayOfferTypedPassword(login.copy(isOwnApp = true), "secret-value"))
    }

    @Test
    fun `short numeric pins are not offered`() {
        val numeric = login.copy(isNumericPassword = true)
        assertFalse(CapturePolicy.mayOfferTypedPassword(numeric, "123456"))
        assertTrue(CapturePolicy.mayOfferTypedPassword(numeric, "12345678"))
    }
}
