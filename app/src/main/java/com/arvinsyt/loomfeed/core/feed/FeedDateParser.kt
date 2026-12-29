package com.arvinsyt.loomfeed.core.feed

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.util.Locale

internal object FeedDateParser {

    private val RFC822_FORMATTERS: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.RFC_1123_DATE_TIME,
        DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .optionalStart()
            .appendPattern("EEE, ")
            .optionalEnd()
            .appendPattern("d MMM yyyy HH:mm")
            .optionalStart()
            .appendPattern(":ss")
            .optionalEnd()
            .appendLiteral(' ')
            .appendPattern("Z")
            .toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .optionalStart()
            .appendPattern("EEE, ")
            .optionalEnd()
            .appendPattern("d MMM yyyy HH:mm")
            .optionalStart()
            .appendPattern(":ss")
            .optionalEnd()
            .appendLiteral(' ')
            .appendPattern("z")
            .toFormatter(Locale.ENGLISH),
        DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .optionalStart()
            .appendPattern("EEE, ")
            .optionalEnd()
            .appendPattern("d MMM yy HH:mm:ss Z")
            .toFormatter(Locale.ENGLISH),
    )

    private val ISO_FORMATTERS: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.ISO_OFFSET_DATE_TIME,
        DateTimeFormatter.ISO_ZONED_DATE_TIME,
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss Z", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH),
        DateTimeFormatter.ISO_LOCAL_DATE_TIME,
    )

    private val LEGACY_TZ_OFFSETS: Map<String, String> = mapOf(
        "UT" to "+0000",
        "UTC" to "+0000",
        "GMT" to "+0000",
        "EST" to "-0500",
        "EDT" to "-0400",
        "CST" to "-0600",
        "CDT" to "-0500",
        "MST" to "-0700",
        "MDT" to "-0600",
        "PST" to "-0800",
        "PDT" to "-0700",
    )

    fun parseToEpochMillis(raw: String?): Long? {
        val cleaned = raw?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }
            ?: return null

        runCatching { return Instant.parse(cleaned).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(cleaned).toInstant().toEpochMilli() }
        runCatching { return ZonedDateTime.parse(cleaned).toInstant().toEpochMilli() }

        val normalizedTz = normalizeLegacyTimezone(cleaned)
        for (formatter in RFC822_FORMATTERS) {
            try {
                return ZonedDateTime.parse(normalizedTz, formatter).toInstant().toEpochMilli()
            } catch (_: DateTimeParseException) {
                // Try next formatter
            }
        }

        for (formatter in ISO_FORMATTERS) {
            try {
                return OffsetDateTime.parse(cleaned, formatter).toInstant().toEpochMilli()
            } catch (_: DateTimeParseException) {
                // Try next
            }
            try {
                return LocalDateTime.parse(cleaned, formatter).toInstant(ZoneOffset.UTC).toEpochMilli()
            } catch (_: DateTimeParseException) {
                // Try next
            }
        }

        runCatching {
            return LocalDate.parse(cleaned, DateTimeFormatter.ISO_LOCAL_DATE)
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        }

        return null
    }

    private fun normalizeLegacyTimezone(input: String): String {
        val lastSpace = input.lastIndexOf(' ')
        if (lastSpace <= 0) return input
        val suffix = input.substring(lastSpace + 1).uppercase(Locale.ROOT)
        val offset = LEGACY_TZ_OFFSETS[suffix] ?: return input
        return input.substring(0, lastSpace + 1) + offset
    }
}
