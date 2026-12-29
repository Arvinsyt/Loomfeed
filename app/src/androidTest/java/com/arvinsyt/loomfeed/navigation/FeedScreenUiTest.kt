package com.arvinsyt.loomfeed.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.DiscoveredFeedCandidate
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import com.arvinsyt.loomfeed.core.ui.AddFeedCandidateItem
import com.arvinsyt.loomfeed.core.ui.AddFeedSheetState
import com.arvinsyt.loomfeed.feature.feed.FeedSnackbarMessage
import com.arvinsyt.loomfeed.feature.feed.FeedUiState
import com.arvinsyt.loomfeed.feature.feed.MarkAllAsReadDialogState
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        assertTrue(subscribeClicked)
    }

    @Test
    fun articleCard_swipeRightRemovesFromUnreadAndUndoSnackbarRestoresAndSwipeLeftStars() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val articleOne = ArticleListItem(
            id = 101L,
            feedId = 10L,
            feedDisplayTitle = "织物周刊",
            feedFaviconUrl = null,
            canonicalLink = "https://example.com/posts/101",
            title = "右滑已读测试文章",
            summary = "测试右滑标为已读与撤销恢复。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 5 * 60_000L,
            isRead = false,
            isStarred = false,
        )
        val articleTwo = ArticleListItem(
            id = 102L,
            feedId = 10L,
            feedDisplayTitle = "织物周刊",
            feedFaviconUrl = null,
            canonicalLink = "https://example.com/posts/102",
            title = "左滑收藏测试文章",
            summary = "测试左滑切换收藏状态。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 10 * 60_000L,
            isRead = false,
            isStarred = false,
        )

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                var allArticles by remember { mutableStateOf(listOf(articleOne, articleTwo)) }
                var pendingMessage by remember { mutableStateOf<FeedSnackbarMessage?>(null) }
                var nextMsgId by remember { mutableStateOf(1L) }

                val unreadArticles = remember(allArticles) { allArticles.filter { !it.isRead } }
                val pagingItems = remember(unreadArticles) {
                    flowOf(PagingData.from(unreadArticles))
                }.collectAsLazyPagingItems()

                LoomfeedAppContent(
                    feedUiState = FeedUiState(
                        selectedFilter = FeedFilter.UNREAD,
                        unreadCount = unreadArticles.size,
                        totalCount = allArticles.size,
                        activeFeedCount = 1,
                        pendingMessage = pendingMessage,
                    ),
                    feedArticles = pagingItems,
                    nowEpochMillis = nowMs,
                    onSelectFilter = {},
                    onManualSync = {},
                    onOpenAddFeedSheet = {},
                    onDismissAddFeedSheet = {},
                    onAddFeedUrlChanged = {},
                    onDiscoverFeeds = {},
                    onToggleDiscoveredCandidate = {},
                    onSubscribeSelectedFeeds = {},
                    onImportOpmlClick = {},
                    onArticleClick = {},
                    onSwipeToggleRead = { target ->
                        allArticles = allArticles.map { item ->
                            if (item.id == target.id) item.copy(isRead = !item.isRead) else item
                        }
                        if (!target.isRead) {
                            val id = nextMsgId++
                            pendingMessage = FeedSnackbarMessage.MarkedReadWithUndo(id = id, articleId = target.id)
                        }
                    },
                    onSwipeToggleStarred = { target ->
                        allArticles = allArticles.map { item ->
                            if (item.id == target.id) item.copy(isStarred = !item.isStarred) else item
                        }
                    },
                    onUndoMarkAsRead = { articleId, messageId ->
                        if (pendingMessage?.id == messageId) pendingMessage = null
                        allArticles = allArticles.map { item ->
                            if (item.id == articleId) item.copy(isRead = false) else item
                        }
                    },
                    onMessageShown = { messageId ->
                        if (pendingMessage?.id == messageId) pendingMessage = null
                    },
                )
            }
        }

        // Swipe right on articleOne -> removed from Unread, Undo snackbar shown
        composeRule.onNodeWithText("右滑已读测试文章").performTouchInput {
            swipeRight(startX = width * 0.25f, endX = width * 0.85f)
        }
        composeRule.onNodeWithText("右滑已读测试文章").assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.snackbar_marked_read)).assertIsDisplayed()

        // Tap Undo -> restores articleOne in Unread list
        composeRule.onNodeWithText(context.getString(R.string.action_undo)).performClick()
        composeRule.onNodeWithText("右滑已读测试文章").assertIsDisplayed()

        // Swipe left on articleTwo -> toggles Starred icon while remaining Unread
        composeRule.onNodeWithText("左滑收藏测试文章").performTouchInput {
            swipeLeft(startX = width * 0.75f, endX = width * 0.15f)
        }
        composeRule.onNodeWithContentDescription(
            context.getString(R.string.cd_article_starred),
            useUnmergedTree = true,
        ).assertIsDisplayed()
    }

    @Test
    fun longPressContextMenuAndMarkAllAsReadDialog_exposeActionsAndConfirm() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val article = ArticleListItem(
            id = 201L,
            feedId = 10L,
            feedDisplayTitle = "织物周刊",
            feedFaviconUrl = null,
            canonicalLink = "https://example.com/posts/201",
            title = "长按菜单测试文章",
            summary = "测试长按菜单与全部标为已读确认弹窗。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 5 * 60_000L,
            isRead = false,
            isStarred = false,
        )
        var sharedArticleId: Long? = null
        var confirmedMarkAll = false

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                var contextMenuArticle by remember { mutableStateOf<ArticleListItem?>(null) }
                var markAllDialog by remember { mutableStateOf<MarkAllAsReadDialogState?>(null) }
                val pagingItems = remember {
                    flowOf(PagingData.from(listOf(article)))
                }.collectAsLazyPagingItems()

                LoomfeedAppContent(
                    feedUiState = FeedUiState(
                        selectedFilter = FeedFilter.UNREAD,
                        unreadCount = 1,
                        totalCount = 1,
                        activeFeedCount = 1,
                        contextMenuArticle = contextMenuArticle,
                        markAllAsReadDialog = markAllDialog,
                    ),
                    feedArticles = pagingItems,
                    nowEpochMillis = nowMs,
                    onSelectFilter = {},
                    onManualSync = {},
                    onOpenAddFeedSheet = {},
                    onDismissAddFeedSheet = {},
                    onAddFeedUrlChanged = {},
                    onDiscoverFeeds = {},
                    onToggleDiscoveredCandidate = {},
                    onSubscribeSelectedFeeds = {},
                    onImportOpmlClick = {},
                    onArticleClick = {},
                    onArticleLongPress = { contextMenuArticle = it },
                    onDismissArticleContextMenu = { contextMenuArticle = null },
                    onShareArticle = {
                        sharedArticleId = it.id
                        contextMenuArticle = null
                    },
                    onOpenMarkAllAsRead = {
                        markAllDialog = MarkAllAsReadDialogState(
                            scope = MarkAllAsReadScope.All,
                            cutoffEpochMillis = nowMs,
                            unreadCountSnapshot = 1,
                        )
                    },
                    onConfirmMarkAllAsRead = {
                        confirmedMarkAll = true
                        markAllDialog = null
                    },
                    onDismissMarkAllAsRead = { markAllDialog = null },
                    onMessageShown = {},
                )
            }
        }

        // Long-press opens context sheet with 4 actions
        composeRule.onNodeWithText("长按菜单测试文章").performTouchInput { longClick() }
        composeRule.onNodeWithText(context.getString(R.string.action_mark_read)).assertIsDisplayed()
        composeRule.onNode(
            hasText(context.getString(R.string.action_star)) and hasClickAction() and !isSelectable(),
        ).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_open_original)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_share_article)).performClick()
        assertEquals(201L, sharedArticleId)

        // Top bar Mark All as Read opens confirmation dialog and confirms
        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_mark_all_as_read)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.dialog_mark_all_read_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_confirm_mark_all_read)).performClick()
        assertTrue(confirmedMarkAll)
    }
}
