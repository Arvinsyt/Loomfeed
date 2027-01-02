package com.arvinsyt.loomfeed.feature.starred

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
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
import com.arvinsyt.loomfeed.core.ui.SwipeableArticleCard
import kotlinx.coroutines.flow.flowOf

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StarredScreen(
    uiState: StarredUiState,
    articles: LazyPagingItems<ArticleListItem>,
    nowEpochMillis: Long,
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

    val isSettledEmpty = articles.loadState.refresh is LoadState.NotLoading && articles.itemCount == 0
    if (isSettledEmpty) {
        LoomfeedEmptyState(
            title = stringResource(R.string.empty_starred_title),
            subtitle = stringResource(R.string.empty_starred_subtitle),
            iconRes = R.drawable.ic_nav_starred_filled,
            modifier = modifier,
            polygon = MaterialShapes.Cookie9Sided,
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        return
    }

    val listState = rememberLazyListState()
    val motionScheme = MaterialTheme.motionScheme
    val reduceMotion = LocalReduceMotion.current
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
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

@Composable
fun formatStarredSnackbarMessage(message: StarredSnackbarMessage): String = when (message) {
    is StarredSnackbarMessage.DetachedArticleRemoved ->
        stringResource(R.string.snackbar_detached_article_removed)
}

@LoomfeedScreenPreviews
@Composable
private fun StarredScreenPreview() {
    val nowMs = 1_767_000_000_000L
    val sampleStarred = flowOf(
        PagingData.from(
            listOf(
                ArticleListItem(
                    id = 10L,
                    feedId = null,
                    feedDisplayTitle = "旧日手札",
                    feedFaviconUrl = null,
                    title = "已退订源中保留的脱钩收藏长文",
                    summary = "即使退订了原订阅源，这篇收藏文章依然安全保留在本地收藏列表中。",
                    coverImageUrl = null,
                    effectiveDateEpochMillis = nowMs - 2 * 86_400_000L,
                    isRead = true,
                    isStarred = true,
                ),
            ),
        ),
    ).collectAsLazyPagingItems()
    LoomfeedTheme(useDynamicColor = false) {
        StarredScreen(
            uiState = StarredUiState(
                starredCount = 1,
                isInitialLoadComplete = true,
            ),
            articles = sampleStarred,
            nowEpochMillis = nowMs,
            onArticleClick = {},
            onArticleLongPress = {},
            onSwipeToggleRead = {},
            onSwipeToggleStarred = {},
        )
    }
}
