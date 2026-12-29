package com.arvinsyt.loomfeed.core.ui

import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedEmptyState

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ZeroSubscriptionsEmptyState(
    onAddFeedClick: () -> Unit,
    onImportOpmlClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LoomfeedEmptyState(
        title = stringResource(R.string.empty_zero_subscriptions_title),
        subtitle = stringResource(R.string.empty_zero_subscriptions_subtitle),
        iconRes = R.drawable.ic_empty_rss,
        modifier = modifier,
        polygon = MaterialShapes.SoftBurst,
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
        actions = {
            Button(onClick = onAddFeedClick) {
                Text(text = stringResource(R.string.action_add_feed))
            }
            FilledTonalButton(onClick = onImportOpmlClick) {
                Text(text = stringResource(R.string.action_import_opml))
            }
        },
    )
}
