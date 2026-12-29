package com.arvinsyt.loomfeed.core.data

import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.util.Locale

internal object SyncBackoffPolicy {

    private const val HOUR_MILLIS = 3_600_000L
    private const val DAY_MILLIS = 24L * HOUR_MILLIS
    private const val MAX_RETRY_AFTER_MILLIS = 30L * DAY_MILLIS

    private val RFC850_FORMATTER: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("EEEE, dd-MMM-yy HH:mm:ss zzz")
        .toFormatter(Locale.ENGLISH)

    private val ASCTIME_FORMATTER: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("EEE MMM ")
        .padNext(2)
        .appendPattern("d")
        .appendPattern(" HH:mm:ss yyyy")
        .toFormatter(Locale.ENGLISH)

    fun isInBackoffCooldown(
        backoffUntilEpochMillis: Long?,
        nowEpochMillis: Long,
    ): Boolean = backoffUntilEpochMillis != null && backoffUntilEpochMillis > nowEpochMillis

    fun computeBackoffUntilEpochMillis(
        nowEpochMillis: Long,
        consecutiveFailures: Int,
        httpStatusCode: Int? = null,
        retryAfterHeader: String? = null,
    ): Long? {
        if (httpStatusCode == 410) {
            return nowEpochMillis + DAY_MILLIS
        }

        if (httpStatusCode == 429 || httpStatusCode == 503) {
            parseFutureRetryAfterEpochMillis(retryAfterHeader, nowEpochMillis)?.let { return it }
        }

        val durationMillis = when {
            consecutiveFailures < 3 -> null
            consecutiveFailures == 3 -> 1L * HOUR_MILLIS
            consecutiveFailures == 4 -> 4L * HOUR_MILLIS
            consecutiveFailures == 5 -> 12L * HOUR_MILLIS
            else -> DAY_MILLIS
        }
        return durationMillis?.let { nowEpochMillis + it }
    }

    private fun parseFutureRetryAfterEpochMillis(
        rawHeader: String?,
        nowEpochMillis: Long,
    ): Long? {
        val trimmed = rawHeader?.trim()?.takeIf { it.isNotEmpty() } ?: return null

        if (trimmed.all { it in '0'..'9' }) {
            val seconds = trimmed.toLongOrNull()
                ?: return nowEpochMillis + MAX_RETRY_AFTER_MILLIS
            if (seconds <= 0L) return null
            val delayMillis = if (seconds > MAX_RETRY_AFTER_MILLIS / 1_000L) {
                MAX_RETRY_AFTER_MILLIS
            } else {
                seconds * 1_000L
            }
            return nowEpochMillis + delayMillis
        }

        val parsedDateMillis = parseHttpDateEpochMillis(trimmed) ?: return null
        if (parsedDateMillis <= nowEpochMillis) return null
        return parsedDateMillis.coerceAtMost(nowEpochMillis + MAX_RETRY_AFTER_MILLIS)
    }

    private fun parseHttpDateEpochMillis(raw: String): Long? {
        try {
            return ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli()
        } catch (_: DateTimeParseException) {
            // Fall through to legacy HTTP-date formats
        }
        try {
            return ZonedDateTime.parse(raw, RFC850_FORMATTER)
                .toInstant()
                .toEpochMilli()
        } catch (_: DateTimeParseException) {
            // Fall through to asctime
        }
        try {
            return LocalDateTime.parse(raw, ASCTIME_FORMATTER)
                .toInstant(ZoneOffset.UTC)
                .toEpochMilli()
        } catch (_: DateTimeParseException) {
            return null
        }
    }
}
