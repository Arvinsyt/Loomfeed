package com.arvinsyt.loomfeed.feature.feed

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.arvinsyt.loomfeed.R

@Composable
fun formatFeedSnackbarMessage(message: FeedSnackbarMessage): String = when (message) {
    is FeedSnackbarMessage.OfflineSyncBlocked ->
        stringResource(R.string.snackbar_offline_sync)

    is FeedSnackbarMessage.SyncPartialFailure ->
        stringResource(R.string.snackbar_sync_partial_failure, message.failedCount)

    is FeedSnackbarMessage.FeedSubscribed ->
        stringResource(R.string.snackbar_feed_subscribed, message.feedTitle, message.insertedCount)

    is FeedSnackbarMessage.FeedsSubscribedBatch ->
        if (message.failedCount > 0) {
            stringResource(
                R.string.snackbar_feeds_subscribed_batch_partial,
                message.subscribedCount,
                message.insertedCount,
                message.failedCount,
            )
        } else {
            stringResource(
                R.string.snackbar_feeds_subscribed_batch,
                message.subscribedCount,
                message.insertedCount,
            )
        }

    is FeedSnackbarMessage.FeedAlreadySubscribed ->
        stringResource(R.string.snackbar_feed_already_subscribed, message.feedTitle)

    is FeedSnackbarMessage.ImportOpmlComingSoon ->
        stringResource(R.string.placeholder_import_opml_hint)

    is FeedSnackbarMessage.MarkedReadWithUndo ->
        stringResource(R.string.snackbar_marked_read)
}

@Composable
fun formatFeedSnackbarActionLabel(message: FeedSnackbarMessage): String? = when (message) {
    is FeedSnackbarMessage.MarkedReadWithUndo -> stringResource(R.string.action_undo)
    is FeedSnackbarMessage.SyncPartialFailure -> stringResource(R.string.action_view)
    else -> null
}
