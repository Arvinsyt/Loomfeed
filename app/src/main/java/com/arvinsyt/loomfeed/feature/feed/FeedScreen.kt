package com.arvinsyt.loomfeed.feature.feed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedEmptyState
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.ui.SwipeableArticleCard
import com.arvinsyt.loomfeed.core.ui.ZeroSubscriptionsEmptyState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FeedScreen(
    uiState: FeedUiState,
    articles: LazyPagingItems<ArticleListItem>,
    nowEpochMillis: Long,
    onSelectFilter: (FeedFilter) -> Unit,
    onManualSync: () -> Unit,
    onAddFeedClick: () -> Unit,
    onImportOpmlClick: () -> Unit,
    onArticleClick: (ArticleListItem) -> Unit,
    onArticleLongPress: (ArticleListItem) -> Unit,
    onSwipeToggleRead: (ArticleListItem) -> Unit,
    onSwipeToggleStarred: (ArticleListItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!uiState.isInitialLoadComplete) {
        Box(modifier = modifier.fillMaxSize())
        return
    }

    if (uiState.scope == ArticleListScope.All && !uiState.hasActiveFeeds) {
        ZeroSubscriptionsEmptyState(
            onAddFeedClick = onAddFeedClick,
            onImportOpmlClick = onImportOpmlClick,
            modifier = modifier,
        )
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        StickyFilterBar(
            selectedFilter = uiState.selectedFilter,
            unreadCount = uiState.unreadCount,
            totalCount = uiState.totalCount,
            onSelectFilter = onSelectFilter,
        )

        PullToRefreshBox(
            isRefreshing = uiState.isSyncing,
            onRefresh = onManualSync,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val isSettledEmpty = articles.loadState.refresh is LoadState.NotLoading && articles.itemCount == 0
            if (isSettledEmpty) {
                if (uiState.selectedFilter == FeedFilter.UNREAD && uiState.totalCount > 0) {
                    LoomfeedEmptyState(
                        title = stringResource(R.string.feed_empty_all_read_title),
                        subtitle = stringResource(R.string.feed_empty_all_read_subtitle),
                        iconRes = R.drawable.ic_done_all,
                        polygon = MaterialShapes.Cookie6Sided,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                        actions = {
                            if (uiState.totalCount > 0) {
                                FilledTonalButton(onClick = { onSelectFilter(FeedFilter.ALL) }) {
                                    Text(text = stringResource(R.string.action_view_all_articles))
                                }
                            }
                        },
                    )
                } else {
                    LoomfeedEmptyState(
                        title = stringResource(R.string.feed_empty_no_articles_title),
                        subtitle = stringResource(R.string.feed_empty_no_articles_subtitle),
                        iconRes = R.drawable.ic_empty_rss,
                        polygon = MaterialShapes.SoftBurst,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            } else {
                val listState = rememberLazyListState()
                val motionScheme = MaterialTheme.motionScheme
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        count = articles.itemCount,
                        key = articles.itemKey { it.id },
                    ) { index ->
                        val article = articles[index] ?: return@items
                        SwipeableArticleCard(
                            article = article,
                            nowEpochMillis = nowEpochMillis,
                            isListScrolling = { listState.isScrollInProgress },
                            onClick = { onArticleClick(article) },
                            onLongClick = { onArticleLongPress(article) },
                            onSwipeToggleRead = { onSwipeToggleRead(article) },
                            onSwipeToggleStarred = { onSwipeToggleStarred(article) },
                            modifier = Modifier.animateItem(
                                fadeInSpec = null,
                                placementSpec = motionScheme.defaultSpatialSpec(),
                                fadeOutSpec = motionScheme.fastEffectsSpec(),
                            ),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StickyFilterBar(
    selectedFilter: FeedFilter,
    unreadCount: Int,
    totalCount: Int,
    onSelectFilter: (FeedFilter) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            ToggleButton(
                checked = selectedFilter == FeedFilter.UNREAD,
                onCheckedChange = { checked ->
                    if (checked) onSelectFilter(FeedFilter.UNREAD)
                },
                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                modifier = Modifier
                    .weight(1f)
                    .semantics { role = Role.RadioButton },
            ) {
                Text(
                    text = stringResource(R.string.feed_filter_unread, unreadCount),
                    maxLines = 1,
                )
            }

            ToggleButton(
                checked = selectedFilter == FeedFilter.ALL,
                onCheckedChange = { checked ->
                    if (checked) onSelectFilter(FeedFilter.ALL)
                },
                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                modifier = Modifier
                    .weight(1f)
                    .semantics { role = Role.RadioButton },
            ) {
                Text(
                    text = stringResource(R.string.feed_filter_all, totalCount),
                    maxLines = 1,
                )
            }
        }
    }
}
