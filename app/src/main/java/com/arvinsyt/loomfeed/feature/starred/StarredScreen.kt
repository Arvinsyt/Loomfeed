package com.arvinsyt.loomfeed.feature.starred

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedEmptyState

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StarredScreen(
    modifier: Modifier = Modifier,
) {
    LoomfeedEmptyState(
        title = stringResource(R.string.empty_starred_title),
        subtitle = stringResource(R.string.empty_starred_subtitle),
        iconRes = R.drawable.ic_nav_starred_filled,
        modifier = modifier,
        polygon = MaterialShapes.Cookie9Sided,
        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
    )
}
