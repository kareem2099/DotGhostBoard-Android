package dev.dotsuite.ghostboard.core.crypto

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultExpiryTest {
    private val zone = ZoneOffset.ofHours(3)
    private val now = Instant.parse("2030-01-10T12:00:00Z")

    @Test
    fun `end of day uses the format the desktop parses`() {
        assertEquals("2030-01-12T23:59:59+03:00", VaultExpiry.endOfDay(LocalDate.of(2030, 1, 12), zone))
    }

    @Test
    fun `reads every form the desktop can write`() {
        assertEquals(Instant.parse("2030-01-02T03:04:05Z"), VaultExpiry.parse("2030-01-02T03:04:05+00:00", zone))
        assertEquals(Instant.parse("2030-01-02T00:04:05Z"), VaultExpiry.parse("2030-01-02T03:04:05", zone))
        assertEquals(Instant.parse("2030-01-02T20:59:59Z"), VaultExpiry.parse("2030-01-02", zone))
        assertNull(VaultExpiry.parse("someday", zone))
    }

    @Test
    fun `reports expiry and days left`() {
        assertTrue(VaultExpiry.isExpired("2030-01-09", now, zone))
        assertFalse(VaultExpiry.isExpired("2030-01-11", now, zone))
        assertFalse(VaultExpiry.isExpired("someday", now, zone))
        assertEquals(1L, VaultExpiry.daysRemaining("2030-01-11", now, zone))
        assertNull(VaultExpiry.daysRemaining("someday", now, zone))
    }
}
