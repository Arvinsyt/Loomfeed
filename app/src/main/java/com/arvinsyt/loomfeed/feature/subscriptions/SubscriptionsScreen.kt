package com.arvinsyt.loomfeed.feature.subscriptions

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.arvinsyt.loomfeed.core.ui.ZeroSubscriptionsEmptyState

@Composable
fun SubscriptionsScreen(
    onAddFeedClick: () -> Unit,
    onImportOpmlClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ZeroSubscriptionsEmptyState(
        onAddFeedClick = onAddFeedClick,
        onImportOpmlClick = onImportOpmlClick,
        modifier = modifier,
    )
}
