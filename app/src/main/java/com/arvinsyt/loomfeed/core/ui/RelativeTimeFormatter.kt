package com.arvinsyt.loomfeed.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.arvinsyt.loomfeed.R
import java.time.Instant
import java.time.ZoneId

@Composable
fun formatRelativeTime(
    timestampEpochMillis: Long,
    nowEpochMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val diffMillis = (nowEpochMillis - timestampEpochMillis).coerceAtLeast(0L)
    val diffMinutes = diffMillis / 60_000L
    val diffHours = diffMinutes / 60L
    val diffDays = diffHours / 24L

    return when {
        diffMinutes < 1L -> stringResource(R.string.time_just_now)
        diffMinutes < 60L -> stringResource(R.string.time_minutes_ago, diffMinutes.toInt())
        diffHours < 24L -> stringResource(R.string.time_hours_ago, diffHours.toInt())
        diffDays < 7L -> stringResource(R.string.time_days_ago, diffDays.toInt())
        else -> {
            val targetDate = Instant.ofEpochMilli(timestampEpochMillis).atZone(zoneId).toLocalDate()
            val currentDate = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId).toLocalDate()
            if (targetDate.year == currentDate.year) {
                stringResource(R.string.time_month_day, targetDate.monthValue, targetDate.dayOfMonth)
            } else {
                stringResource(
                    R.string.time_year_month_day,
                    targetDate.year,
                    targetDate.monthValue,
                    targetDate.dayOfMonth,
                )
            }
        }
    }
}
