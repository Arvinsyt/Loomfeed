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
}
