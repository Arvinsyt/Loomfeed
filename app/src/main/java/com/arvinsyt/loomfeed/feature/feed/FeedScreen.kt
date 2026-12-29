package com.arvinsyt.loomfeed.feature.feed

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.arvinsyt.loomfeed.core.ui.ZeroSubscriptionsEmptyState

@Composable
fun FeedScreen(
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
