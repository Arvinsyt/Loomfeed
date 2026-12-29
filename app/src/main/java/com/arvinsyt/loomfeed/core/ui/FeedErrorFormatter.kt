package com.arvinsyt.loomfeed.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedErrorCode

private const val MINUTE_MILLIS = 60_000L
private const val HOUR_MILLIS = 60L * MINUTE_MILLIS

@Composable
fun formatFeedDiagnosticSummary(
    feed: Feed,
    collisionTargetFeed: Feed? = null,
): String = feed.lastErrorCode?.let { code ->
    formatFeedErrorMessage(
        code = code,
        detailOrSummary = collisionTargetFeed?.displayTitle ?: feed.lastErrorSummary,
    )
} ?: feed.lastErrorSummary.orEmpty()

@Composable
fun formatFeedErrorMessage(
    code: FeedErrorCode,
    detailOrSummary: String?,
): String = when (code) {
    FeedErrorCode.INVALID_URL -> stringResource(R.string.error_invalid_url)
    FeedErrorCode.OFFLINE -> stringResource(R.string.error_offline)
    FeedErrorCode.HTTP_ERROR -> stringResource(R.string.error_http_failed, detailOrSummary.orEmpty())
    FeedErrorCode.NETWORK_ERROR -> stringResource(R.string.error_network_failed)
    FeedErrorCode.RESPONSE_TOO_LARGE -> stringResource(R.string.error_response_too_large)
    FeedErrorCode.PARSE_ERROR -> stringResource(R.string.error_parse_failed)
    FeedErrorCode.REDIRECT_COLLISION -> {
        val target = detailOrSummary?.takeIf { it.isNotBlank() }
        if (target != null) {
            stringResource(R.string.error_redirect_collision_with_target, target)
        } else {
            stringResource(R.string.error_redirect_collision)
        }
    }

    FeedErrorCode.NO_FEEDS_FOUND -> stringResource(R.string.error_no_feeds_found)
}

@Composable
fun formatFeedBackoffRemaining(
    backoffUntilEpochMillis: Long?,
    nowEpochMillis: Long,
): String? {
    val until = backoffUntilEpochMillis ?: return null
    val remainingMillis = until - nowEpochMillis
    if (remainingMillis <= 0L) return null
    return when {
        remainingMillis >= HOUR_MILLIS -> {
            val hours = ((remainingMillis + HOUR_MILLIS - 1L) / HOUR_MILLIS).toInt()
            stringResource(R.string.feed_diagnostics_backoff_hours, hours)
        }

        remainingMillis >= MINUTE_MILLIS -> {
            val minutes = ((remainingMillis + MINUTE_MILLIS - 1L) / MINUTE_MILLIS).toInt()
            stringResource(R.string.feed_diagnostics_backoff_minutes, minutes)
        }

        else -> stringResource(R.string.feed_diagnostics_backoff_soon)
    }
}
