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
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDirectoryItem
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.feature.feed.FeedSnackbarMessage
import com.arvinsyt.loomfeed.feature.feed.FeedUiState
import com.arvinsyt.loomfeed.feature.starred.StarredUiState
import com.arvinsyt.loomfeed.feature.subscriptions.EditFeedSheetState
import com.arvinsyt.loomfeed.feature.subscriptions.FailingFeedItem
import com.arvinsyt.loomfeed.feature.subscriptions.FeedDiagnosticsSheetState
import com.arvinsyt.loomfeed.feature.subscriptions.FolderDirectorySection
import com.arvinsyt.loomfeed.feature.subscriptions.SubscriptionsUiState
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SubscriptionsAndStarredUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun subscriptionsTab_rendersSegmentedFoldersUnfiledAndDrillsIntoScopedFolderAndFeedLists() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val folderTech = Folder(id = 1L, name = "技术深读", createdAtEpochMillis = 1_000L)
        val feedInFolder = Feed(
            id = 10L,
            canonicalUrl = "https://tech.example.com/rss.xml",
            remoteTitle = "远端技术源",
            customTitle = "我的技术周刊",
            folderId = folderTech.id,
            createdAtEpochMillis = 1_000L,
        )
        val unfiledFeed = Feed(
            id = 20L,
            canonicalUrl = "https://notes.example.com/rss.xml",
            remoteTitle = "未分组独立博客",
            folderId = null,
            createdAtEpochMillis = 1_000L,
        )
        val folderArticle = ArticleListItem(
            id = 100L,
            feedId = feedInFolder.id,
            feedDisplayTitle = feedInFolder.displayTitle,
            feedFaviconUrl = null,
            title = "分组钻取测试文章",
            summary = "来自技术深读分组的未读文章。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 5 * 60_000L,
            isRead = false,
            isStarred = false,
        )
        var editSaved = false

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                var editFeedSheet by remember { mutableStateOf<EditFeedSheetState?>(null) }
                val emptyPaging = remember { flowOf(PagingData.empty<ArticleListItem>()) }.collectAsLazyPagingItems()
                val scopedPaging = remember { flowOf(PagingData.from(listOf(folderArticle))) }.collectAsLazyPagingItems()

                LoomfeedAppContent(
                    feedUiState = FeedUiState(activeFeedCount = 2),
                    feedArticles = emptyPaging,
                    nowEpochMillis = nowMs,
                    callbacks = FeedAppCallbacks(),
                    subscriptionsUiState = SubscriptionsUiState(
                        folders = listOf(folderTech),
                        folderSections = listOf(
                            FolderDirectorySection(
                                folder = folderTech,
                                feeds = listOf(FeedDirectoryItem(feedInFolder, unreadCount = 3)),
                                unreadCount = 3,
                            ),
                        ),
                        unfiledFeeds = listOf(FeedDirectoryItem(unfiledFeed, unreadCount = 1)),
                        editFeedSheet = editFeedSheet,
                    ),
                    subscriptionsCallbacks = SubscriptionsAppCallbacks(
                        onOpenEditFeed = { target ->
                            editFeedSheet = EditFeedSheetState(
                                feed = target,
                                customTitleInput = target.customTitle.orEmpty(),
                                selectedFolderId = target.folderId,
                            )
                        },
                        onEditFeedCustomTitleChanged = { text ->
                            editFeedSheet = editFeedSheet?.copy(customTitleInput = text)
                        },
                        onEditFeedFolderSelected = { folderId ->
                            editFeedSheet = editFeedSheet?.copy(selectedFolderId = folderId)
                        },
                        onSaveFeedEdits = {
                            editSaved = true
                            editFeedSheet = null
                        },
                        onDismissEditFeedSheet = { editFeedSheet = null },
                    ),
                    scopedArticlesRoute = { scope, onNavigateBack, _ ->
                        val title = when (scope) {
                            is ArticleListScope.Folder -> folderTech.name
                            is ArticleListScope.Feed -> feedInFolder.displayTitle
                            ArticleListScope.All -> ""
                        }
                        ScopedArticleListContent(
                            uiState = FeedUiState(
                                scope = scope,
                                scopeTitle = title,
                                scopeFeed = if (scope is ArticleListScope.Feed) feedInFolder else null,
                                selectedFilter = FeedFilter.UNREAD,
                                unreadCount = 1,
                                totalCount = 1,
                                activeFeedCount = 2,
                            ),
                            articles = scopedPaging,
                            nowEpochMillis = nowMs,
                            callbacks = FeedAppCallbacks(),
                            onNavigateBack = onNavigateBack,
                            onEditFeed = { target ->
                                editFeedSheet = EditFeedSheetState(
                                    feed = target,
                                    customTitleInput = target.customTitle.orEmpty(),
                                    selectedFolderId = target.folderId,
                                )
                            },
                        )
                    },
                )
            }
        }

        // Navigate to Subscriptions tab
        val subscriptionsTab = context.getString(R.string.nav_subscriptions)
        composeRule.onNode(hasText(subscriptionsTab) and isSelectable()).performClick()

        // Verify Folder header, Display Title feed row, Unfiled section, and bottom-right FAB
        composeRule.onNodeWithText("技术深读").assertIsDisplayed()
        composeRule.onNodeWithText("我的技术周刊").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.subscriptions_unfiled_heading)).assertIsDisplayed()
        composeRule.onNodeWithText("未分组独立博客").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_add_feed)).assertIsDisplayed()

        // Drill into Folder article list and navigate back
        composeRule.onNodeWithText("技术深读").performClick()
        composeRule.onNodeWithText("分组钻取测试文章").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_navigate_back)).performClick()
        composeRule.onNodeWithText("未分组独立博客").assertIsDisplayed()

        // Drill into Feed article list, open Edit Feed sheet, and save
        composeRule.onNodeWithText("我的技术周刊").performClick()
        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_edit_feed)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.edit_feed_sheet_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_save)).performClick()
        composeRule.waitForIdle()
        assertTrue(editSaved)
    }

    @Test
    fun starredTab_unstarActiveIsImmediateWhileDetachedArticleRequiresConfirmDialog() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val activeStarred = ArticleListItem(
            id = 1L,
            feedId = 10L,
            feedDisplayTitle = "活跃周刊",
            feedFaviconUrl = null,
            canonicalLink = "https://active.example.com/1",
            title = "活跃源收藏文章",
            summary = "取消收藏不应弹窗。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 10 * 60_000L,
            isRead = false,
            isStarred = true,
        )
        val detachedStarred = ArticleListItem(
            id = 2L,
            feedId = null,
            feedDisplayTitle = "已退订周刊",
            feedFaviconUrl = null,
            canonicalLink = "https://gone.example.com/2",
            title = "脱钩收藏文章",
            summary = "取消收藏必须弹出确认窗口。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 20 * 60_000L,
            isRead = true,
            isStarred = true,
        )
        var removedDetachedId: Long? = null

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                var starredList by remember { mutableStateOf(listOf(detachedStarred, activeStarred)) }
                var contextMenuArticle by remember { mutableStateOf<ArticleListItem?>(null) }
                var pendingDetached by remember { mutableStateOf<ArticleListItem?>(null) }

                val emptyPaging = remember { flowOf(PagingData.empty<ArticleListItem>()) }.collectAsLazyPagingItems()
                val starredPaging = remember(starredList) {
                    flowOf(PagingData.from(starredList))
                }.collectAsLazyPagingItems()

                fun handleToggleStarred(target: ArticleListItem) {
                    if (target.isDetached && target.isStarred) {
                        pendingDetached = target
                    } else {
                        starredList = starredList.filterNot { it.id == target.id }
                    }
                }

                LoomfeedAppContent(
                    feedUiState = FeedUiState(activeFeedCount = 1),
                    feedArticles = emptyPaging,
                    nowEpochMillis = nowMs,
                    callbacks = FeedAppCallbacks(),
                    starredUiState = StarredUiState(
                        contextMenuArticle = contextMenuArticle,
                        pendingDetachedUnstarArticle = pendingDetached,
                    ),
                    starredArticles = starredPaging,
                    starredCallbacks = StarredAppCallbacks(
                        onArticleLongPress = { contextMenuArticle = it },
                        onSwipeToggleStarred = ::handleToggleStarred,
                        onContextToggleStarred = {
                            val target = contextMenuArticle
                            contextMenuArticle = null
                            if (target != null) handleToggleStarred(target)
                        },
                        onDismissArticleContextMenu = { contextMenuArticle = null },
                        onConfirmUnstarDetached = {
                            val target = pendingDetached
                            pendingDetached = null
                            if (target != null) {
                                removedDetachedId = target.id
                                starredList = starredList.filterNot { it.id == target.id }
                            }
                        },
                        onDismissUnstarDetached = { pendingDetached = null },
                    ),
                )
            }
        }

        // Navigate to Starred tab
        composeRule.onNode(hasText(context.getString(R.string.nav_starred)) and isSelectable()).performClick()
        composeRule.onNodeWithText("脱钩收藏文章").assertIsDisplayed()
        composeRule.onNodeWithText("活跃源收藏文章").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.label_detached_feed), useUnmergedTree = true).assertIsDisplayed()

        // Swipe left on active starred article -> immediately unstarred without dialog
        composeRule.onNodeWithText("活跃源收藏文章").performTouchInput {
            swipeLeft(startX = width * 0.75f, endX = width * 0.15f)
        }
        composeRule.onNodeWithText("活跃源收藏文章").assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.dialog_unstar_detached_title)).assertDoesNotExist()

        // Swipe left on Detached Article -> shows confirmation AlertDialog, cancelling preserves it
        composeRule.onNodeWithText("脱钩收藏文章").performTouchInput {
            swipeLeft(startX = width * 0.75f, endX = width * 0.15f)
        }
        composeRule.onNodeWithText(context.getString(R.string.dialog_unstar_detached_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_cancel)).performClick()
        composeRule.onNodeWithText("脱钩收藏文章").assertIsDisplayed()

        // Long-press context menu unstar on Detached Article -> shows confirmation dialog, confirming deletes it
        composeRule.onNodeWithText("脱钩收藏文章").performTouchInput { longClick() }
        composeRule.onNode(
            hasText(context.getString(R.string.action_unstar)) and hasClickAction() and !isSelectable(),
        ).performClick()
        composeRule.onNodeWithText(context.getString(R.string.dialog_unstar_detached_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_confirm_remove_detached)).performClick()
        composeRule.waitForIdle()

        assertEquals(2L, removedDetachedId)
        composeRule.onNodeWithText("脱钩收藏文章").assertDoesNotExist()
    }

    @Test
    fun partialFailureSnackbarViewAction_navigatesToFailingSectionAndSupportsRetryAndCollisionQuickActions() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val targetFeed = Feed(
            id = 1L,
            canonicalUrl = "https://target.example.com/rss.xml",
            remoteTitle = "主目标源",
            createdAtEpochMillis = 1_000L,
        )
        val duplicateFeed = Feed(
            id = 2L,
            canonicalUrl = "https://old.example.com/rss.xml",
            remoteTitle = "旧重复源",
            status = FeedStatus.FAILING,
            consecutiveFailures = 3,
            lastErrorCode = FeedErrorCode.REDIRECT_COLLISION,
            lastErrorSummary = targetFeed.displayTitle,
            lastErrorDetail = targetFeed.canonicalUrl,
            backoffUntilEpochMillis = nowMs + 3_600_000L,
            lastSyncedAtEpochMillis = nowMs - 60_000L,
            createdAtEpochMillis = 1_000L,
        )
        val targetArticle = ArticleListItem(
            id = 500L,
            feedId = targetFeed.id,
            feedDisplayTitle = targetFeed.displayTitle,
            feedFaviconUrl = null,
            title = "目标源正文列表文章",
            summary = "从碰撞诊断页跳转到达目标订阅源。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 10 * 60_000L,
            isRead = false,
            isStarred = false,
        )

        var retriedFeedId: Long? = null
        var unsubscribedDuplicateId: Long? = null

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                var pendingFeedMsg by remember {
                    mutableStateOf<FeedSnackbarMessage?>(
                        FeedSnackbarMessage.SyncPartialFailure(id = 1L, failedCount = 1),
                    )
                }
                var failingItems by remember {
                    mutableStateOf(
                        listOf(
                            FailingFeedItem(
                                feed = duplicateFeed,
                                unreadCount = 0,
                                collisionTargetFeed = targetFeed,
                            ),
                        ),
                    )
                }
                var diagnosticsSheet by remember { mutableStateOf<FeedDiagnosticsSheetState?>(null) }
                val emptyPaging = remember { flowOf(PagingData.empty<ArticleListItem>()) }.collectAsLazyPagingItems()
                val targetPaging = remember { flowOf(PagingData.from(listOf(targetArticle))) }.collectAsLazyPagingItems()

                LoomfeedAppContent(
                    feedUiState = FeedUiState(
                        activeFeedCount = 2,
                        pendingMessage = pendingFeedMsg,
                    ),
                    feedArticles = emptyPaging,
                    nowEpochMillis = nowMs,
                    callbacks = FeedAppCallbacks(
                        onMessageShown = { msgId ->
                            if (pendingFeedMsg?.id == msgId) pendingFeedMsg = null
                        },
                    ),
                    subscriptionsUiState = SubscriptionsUiState(
                        failingFeeds = failingItems,
                        unfiledFeeds = listOf(FeedDirectoryItem(targetFeed, unreadCount = 1)) +
                            failingItems.map { FeedDirectoryItem(it.feed, unreadCount = it.unreadCount) },
                        diagnosticsSheet = diagnosticsSheet,
                    ),
                    subscriptionsCallbacks = SubscriptionsAppCallbacks(
                        onOpenFeedDiagnostics = { feedId ->
                            val item = failingItems.firstOrNull { it.feed.id == feedId }
                            if (item != null) {
                                diagnosticsSheet = FeedDiagnosticsSheetState(
                                    feed = item.feed,
                                    collisionTargetFeed = item.collisionTargetFeed,
                                )
                            }
                        },
                        onDismissFeedDiagnostics = { diagnosticsSheet = null },
                        onRetryFeed = { feedId -> retriedFeedId = feedId },
                        onRequestUnsubscribeDiagnosticFeed = {
                            diagnosticsSheet = diagnosticsSheet?.copy(showUnsubscribeConfirm = true)
                        },
                        onDismissDiagnosticUnsubscribeConfirm = {
                            diagnosticsSheet = diagnosticsSheet?.copy(showUnsubscribeConfirm = false)
                        },
                        onConfirmUnsubscribeDiagnosticFeed = {
                            val targetId = diagnosticsSheet?.feed?.id
                            unsubscribedDuplicateId = targetId
                            failingItems = failingItems.filterNot { it.feed.id == targetId }
                            diagnosticsSheet = null
                        },
                    ),
                    scopedArticlesRoute = { scope, onNavigateBack, _ ->
                        ScopedArticleListContent(
                            uiState = FeedUiState(
                                scope = scope,
                                scopeTitle = targetFeed.displayTitle,
                                scopeFeed = targetFeed,
                                selectedFilter = FeedFilter.UNREAD,
                                unreadCount = 1,
                                totalCount = 1,
                                activeFeedCount = 2,
                            ),
                            articles = targetPaging,
                            nowEpochMillis = nowMs,
                            callbacks = FeedAppCallbacks(),
                            onNavigateBack = onNavigateBack,
                            onEditFeed = {},
                        )
                    },
                )
            }
        }

        // Partial-failure Snackbar shows "查看" and jumps directly to Subscriptions failing section
        composeRule.onNodeWithText(context.getString(R.string.snackbar_sync_partial_failure, 1)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_view)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.subscriptions_failing_heading, 1)).assertIsDisplayed()

        // Direct manual retry button on failing row triggers retry
        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_retry_feed_sync)).performClick()
        composeRule.waitForIdle()
        assertEquals(duplicateFeed.id, retriedFeedId)

        // Tap failing row to open diagnostics sheet -> jump to collision target feed articles
        composeRule.onNodeWithText(context.getString(R.string.subscriptions_failing_consecutive, 3)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.feed_diagnostics_sheet_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.feed_diagnostics_collision_heading)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_jump_to_collision_target)).performClick()
        composeRule.onNodeWithText("目标源正文列表文章").assertIsDisplayed()

        // Return to Subscriptions, reopen diagnostics, and unsubscribe the duplicate feed
        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_navigate_back)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.subscriptions_failing_consecutive, 3)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.action_unsubscribe_duplicate_feed)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.action_confirm_unsubscribe)).performClick()
        composeRule.waitForIdle()

        assertEquals(duplicateFeed.id, unsubscribedDuplicateId)
        composeRule.onNodeWithText(context.getString(R.string.subscriptions_failing_heading, 1)).assertDoesNotExist()
    }
}
