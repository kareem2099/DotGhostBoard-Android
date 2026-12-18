package dev.dotsuite.ghostboard.core.crypto

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** Expiry values stay strings so ones written by the desktop survive a round trip unchanged. */
object VaultExpiry {
    private val FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx")

    /** The last second of [date], in the format the desktop parses. */
    fun endOfDay(date: LocalDate, zone: ZoneId): String =
        date.atTime(23, 59, 59).atZone(zone).toOffsetDateTime().format(FORMAT)

    /** Accepts the desktop's forms, with or without a time or offset. Null if unreadable. */
    fun parse(value: String, zone: ZoneId): Instant? = try {
        OffsetDateTime.parse(value).toInstant()
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(value).atZone(zone).toInstant()
        } catch (_: DateTimeParseException) {
            try {
                LocalDate.parse(value).atTime(23, 59, 59).atZone(zone).toInstant()
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    fun isExpired(value: String, now: Instant, zone: ZoneId): Boolean = parse(value, zone)?.isBefore(now) == true

    /** Whole days left, or null if the value is unreadable. Negative once expired. */
    fun daysRemaining(value: String, now: Instant, zone: ZoneId): Long? =
        parse(value, zone)?.let { Duration.between(now, it).toDays() }
}
