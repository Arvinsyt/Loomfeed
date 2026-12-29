package com.arvinsyt.loomfeed.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.DiscoveredFeedCandidate
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.ui.AddFeedCandidateItem
import com.arvinsyt.loomfeed.core.ui.AddFeedSheetState
import com.arvinsyt.loomfeed.feature.feed.FeedUiState
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeedScreenUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun feedTab_rendersConnectedToggleButtonsUnreadBadgeAndSchemeAArticleCards() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val unreadArticle = ArticleListItem(
            id = 1L,
            feedId = 10L,
            feedDisplayTitle = "织物周刊",
            feedFaviconUrl = null,
            title = "未读织物浮岛卡片标题",
            summary = "这是一段用于测试方案 A 织物浮岛卡片展示的中文摘要内容。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 10 * 60_000L,
            isRead = false,
            isStarred = true,
        )
        val readArticle = ArticleListItem(
            id = 2L,
            feedId = 10L,
            feedDisplayTitle = "织物周刊",
            feedFaviconUrl = null,
            title = "已读历史文章标题",
            summary = "已读文章仅在全部视图中可见。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 120 * 60_000L,
            isRead = true,
            isStarred = false,
        )

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                var selectedFilter by remember { mutableStateOf(FeedFilter.UNREAD) }
                val visibleItems = remember(selectedFilter) {
                    if (selectedFilter == FeedFilter.UNREAD) {
                        listOf(unreadArticle)
                    } else {
                        listOf(unreadArticle, readArticle)
                    }
                }
                val pagingItems = remember(visibleItems) {
                    flowOf(PagingData.from(visibleItems))
                }.collectAsLazyPagingItems()

                LoomfeedAppContent(
                    feedUiState = FeedUiState(
                        selectedFilter = selectedFilter,
                        unreadCount = 1,
                        totalCount = 2,
                        activeFeedCount = 1,
                    ),
                    feedArticles = pagingItems,
                    nowEpochMillis = nowMs,
                    onSelectFilter = { selectedFilter = it },
                    onManualSync = {},
                    onOpenAddFeedSheet = {},
                    onDismissAddFeedSheet = {},
                    onAddFeedUrlChanged = {},
                    onDiscoverFeeds = {},
                    onToggleDiscoveredCandidate = {},
                    onSubscribeSelectedFeeds = {},
                    onImportOpmlClick = {},
                    onArticleClick = {},
                    onMessageShown = {},
                )
            }
        }

        val unreadLabel = context.getString(R.string.feed_filter_unread, 1)
        val allLabel = context.getString(R.string.feed_filter_all, 2)

        composeRule.onNodeWithText(unreadLabel).assertIsDisplayed()
        composeRule.onNodeWithText(allLabel).assertIsDisplayed()
        composeRule.onNodeWithText("未读织物浮岛卡片标题").assertIsDisplayed()
        composeRule.onNodeWithText("1", useUnmergedTree = true).assertIsDisplayed() // Global unread badge on Feed tab

        // Switch to All filter and verify read article appears
        composeRule.onNodeWithText(allLabel).performClick()
        composeRule.onNodeWithText("已读历史文章标题").assertIsDisplayed()
    }

    @Test
    fun addFeedSheet_displaysDiscoveredCandidatesBadgesAndMultiSelectSubscribeCount() {
        val context = composeRule.activity
        var subscribeClicked = false

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                var sheetState by remember {
                    mutableStateOf(
                        AddFeedSheetState(
                            isOpen = true,
                            urlInput = "example.com",
                            discoveredCandidates = listOf(
                                AddFeedCandidateItem(
                                    candidate = DiscoveredFeedCandidate(
                                        canonicalUrl = "https://example.com/rss.xml",
                                        title = "主站 RSS",
                                        isAlreadySubscribed = false,
                                        isPreselected = true,
                                    ),
                                    isSelected = true,
                                ),
                                AddFeedCandidateItem(
                                    candidate = DiscoveredFeedCandidate(
                                        canonicalUrl = "https://example.com/feed.json",
                                        title = "快讯 JSON",
                                        isAlreadySubscribed = false,
                                        isPreselected = false,
                                    ),
                                    isSelected = false,
                                ),
                                AddFeedCandidateItem(
                                    candidate = DiscoveredFeedCandidate(
                                        canonicalUrl = "https://example.com/existing.xml",
                                        title = "已有源",
                                        isAlreadySubscribed = true,
                                    ),
                                    isSelected = false,
                                ),
                                AddFeedCandidateItem(
                                    candidate = DiscoveredFeedCandidate(
                                        canonicalUrl = "https://example.com/comments/feed/",
                                        title = "站点评论",
                                        isCommentFeed = true,
                                    ),
                                    isSelected = false,
                                ),
                            ),
                        ),
                    )
                }
                val emptyPaging = remember {
                    flowOf(PagingData.empty<ArticleListItem>())
                }.collectAsLazyPagingItems()

                LoomfeedAppContent(
                    feedUiState = FeedUiState(addFeedSheet = sheetState),
                    feedArticles = emptyPaging,
                    nowEpochMillis = 1_767_000_000_000L,
                    onSelectFilter = {},
                    onManualSync = {},
                    onOpenAddFeedSheet = {},
                    onDismissAddFeedSheet = {},
                    onAddFeedUrlChanged = {},
                    onDiscoverFeeds = {},
                    onToggleDiscoveredCandidate = { targetUrl ->
                        sheetState = sheetState.copy(
                            discoveredCandidates = sheetState.discoveredCandidates.map { item ->
                                if (item.candidate.canonicalUrl == targetUrl && !item.candidate.isAlreadySubscribed) {
                                    item.copy(isSelected = !item.isSelected)
                                } else {
                                    item
                                }
                            },
                        )
                    },
                    onSubscribeSelectedFeeds = { subscribeClicked = true },
                    onImportOpmlClick = {},
                    onArticleClick = {},
                    onMessageShown = {},
                )
            }
        }

        composeRule.onNodeWithText("主站 RSS").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.label_already_subscribed)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.label_comment_feed)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_subscribe_selected, 1)).assertIsDisplayed()

        composeRule.onNodeWithText("快讯 JSON").performClick()
        composeRule.onNodeWithText(context.getString(R.string.action_subscribe_selected, 2)).performClick()
        org.junit.Assert.assertTrue(subscribeClicked)
    }
}
