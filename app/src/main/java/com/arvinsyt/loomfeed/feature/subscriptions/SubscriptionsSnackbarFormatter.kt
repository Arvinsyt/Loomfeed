package com.arvinsyt.loomfeed.feature.subscriptions

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.arvinsyt.loomfeed.R

@Composable
fun formatSubscriptionsSnackbarMessage(message: SubscriptionsSnackbarMessage): String = when (message) {
    is SubscriptionsSnackbarMessage.FolderCreated ->
        stringResource(R.string.snackbar_folder_created, message.folderName)

    is SubscriptionsSnackbarMessage.FolderRenamed ->
        stringResource(R.string.snackbar_folder_renamed, message.folderName)

    is SubscriptionsSnackbarMessage.FolderDeleted ->
        stringResource(R.string.snackbar_folder_deleted, message.folderName)

    is SubscriptionsSnackbarMessage.FeedUpdated ->
        stringResource(R.string.snackbar_feed_updated, message.displayTitle)

    is SubscriptionsSnackbarMessage.FeedUnsubscribed ->
        stringResource(R.string.snackbar_feed_unsubscribed, message.displayTitle)

    is SubscriptionsSnackbarMessage.FeedSyncRetriedSuccess ->
        stringResource(R.string.snackbar_feed_retry_success, message.displayTitle)

    is SubscriptionsSnackbarMessage.FeedSyncRetriedFailed ->
        stringResource(R.string.snackbar_feed_retry_failed, message.displayTitle)

    is SubscriptionsSnackbarMessage.OfflineRetryBlocked ->
        stringResource(R.string.snackbar_offline_sync)
}
