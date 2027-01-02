package com.arvinsyt.loomfeed.feature.feed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LocalReduceMotion
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedEmptyState
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedScreenPreviews
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.ui.SwipeableArticleCard
import com.arvinsyt.loomfeed.core.ui.ZeroSubscriptionsEmptyState
import kotlinx.coroutines.flow.flowOf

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

        val reduceMotion = LocalReduceMotion.current
        val pullToRefreshState = rememberPullToRefreshState()

        PullToRefreshBox(
            isRefreshing = uiState.isSyncing,
            onRefresh = onManualSync,
            state = pullToRefreshState,
            indicator = {
                if (reduceMotion) {
                    if (uiState.isSyncing || pullToRefreshState.distanceFraction > 0.05f) {
                        StaticSyncIndicatorPill(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp),
                        )
                    }
                } else {
                    PullToRefreshDefaults.Indicator(
                        state = pullToRefreshState,
                        isRefreshing = uiState.isSyncing,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            },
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
                                placementSpec = if (reduceMotion) null else motionScheme.defaultSpatialSpec(),
                                fadeOutSpec = if (reduceMotion) null else motionScheme.fastEffectsSpec(),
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
                    .defaultMinSize(minHeight = 48.dp)
                    .semantics { role = Role.RadioButton },
            ) {
                Text(
                    text = stringResource(R.string.feed_filter_unread, unreadCount),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
                    .defaultMinSize(minHeight = 48.dp)
                    .semantics { role = Role.RadioButton },
            ) {
                Text(
                    text = stringResource(R.string.feed_filter_all, totalCount),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun StaticSyncIndicatorPill(
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.testTag(FEED_STATIC_SYNC_INDICATOR_TEST_TAG),
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_refresh),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.syncing_in_progress),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

internal const val FEED_STATIC_SYNC_INDICATOR_TEST_TAG = "feed_static_sync_indicator"

@LoomfeedScreenPreviews
@Composable
private fun FeedScreenPreview() {
    val nowMs = 1_767_000_000_000L
    val sampleArticles = flowOf(
        PagingData.from(
            listOf(
                ArticleListItem(
                    id = 1L,
                    feedId = 10L,
                    feedDisplayTitle = "织物周刊",
                    feedFaviconUrl = null,
                    title = "Material 3 Expressive 弹性排版的克制与秩序",
                    summary = "探讨纸感卡片在大字号下的行高、软断行与信息层级平衡，附参考地址 https://example.com/2026/expressive/typography-guide。",
                    coverImageUrl = null,
                    effectiveDateEpochMillis = nowMs - 15 * 60_000L,
                    isRead = false,
                    isStarred = true,
                ),
                ArticleListItem(
                    id = 2L,
                    feedId = 11L,
                    feedDisplayTitle = "离线工程笔记",
                    feedFaviconUrl = null,
                    title = "Room 3 与 Bundled SQLite FTS5 的本地全文检索实践",
                    summary = "如何在纯本地单设备 RSS 阅读器中实现毫秒级中英混排搜索与零重复同步。",
                    coverImageUrl = null,
                    effectiveDateEpochMillis = nowMs - 3 * 3_600_000L,
                    isRead = true,
                    isStarred = false,
                ),
            ),
        ),
    ).collectAsLazyPagingItems()
    LoomfeedTheme(useDynamicColor = false) {
        FeedScreen(
            uiState = FeedUiState(
                selectedFilter = FeedFilter.ALL,
                unreadCount = 1,
                totalCount = 2,
                activeFeedCount = 2,
                isInitialLoadComplete = true,
            ),
            articles = sampleArticles,
            nowEpochMillis = nowMs,
            onSelectFilter = {},
            onManualSync = {},
            onAddFeedClick = {},
            onImportOpmlClick = {},
            onArticleClick = {},
            onArticleLongPress = {},
            onSwipeToggleRead = {},
            onSwipeToggleStarred = {},
        )
    }
}
