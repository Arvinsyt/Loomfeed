package com.arvinsyt.loomfeed.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.OpmlErrorCode
import com.arvinsyt.loomfeed.core.model.OpmlImportResult
import com.arvinsyt.loomfeed.core.model.OpmlInitialSyncState
import com.arvinsyt.loomfeed.core.model.OpmlTransferUiState
import com.arvinsyt.loomfeed.feature.feed.FeedUiState
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OpmlTransferUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun opmlTransferStates_renderProgressDialogSummaryDialogErrorDialogAndTopBarInitialSyncBanner() {
        var transferState by mutableStateOf(
            OpmlTransferUiState(
                isImporting = true,
                importProcessedOutlines = 7,
            ),
        )
        var summaryDismissed = false
        var errorDismissed = false

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                val emptyItems = flowOf(PagingData.empty<ArticleListItem>()).collectAsLazyPagingItems()
                LoomfeedAppContent(
                    feedUiState = FeedUiState(activeFeedCount = 3),
                    feedArticles = emptyItems,
                    nowEpochMillis = 1_767_000_000_000L,
                    callbacks = FeedAppCallbacks(),
                    opmlTransferState = transferState,
                    onDismissOpmlImportSummary = {
                        summaryDismissed = true
                        transferState = transferState.copy(importSummary = null)
                    },
                    onDismissOpmlImportError = {
                        errorDismissed = true
                        transferState = transferState.copy(importError = null)
                    },
                )
            }
        }

        // 1. Progress dialog while streaming import runs
        composeRule.onNodeWithText("正在导入 OPML").assertIsDisplayed()
        composeRule.onNodeWithText("正在流式解析并写入订阅目录（已处理 7 项）…").assertIsDisplayed()

        // 2. Summary dialog (online initial sync started) + lightweight progress bar below top bar
        transferState = OpmlTransferUiState(
            isImporting = false,
            importSummary = OpmlImportResult.Completed(
                importedCount = 4,
                skippedDuplicateCount = 2,
                invalidCount = 1,
                reattachedDetachedCount = 1,
                initialSyncStarted = true,
                importedFeedIds = listOf(1L, 2L, 3L, 4L),
            ),
            initialSyncState = OpmlInitialSyncState(
                totalCount = 4,
                completedCount = 1,
            ),
        )
        composeRule.onNodeWithText("OPML 导入完成").assertIsDisplayed()
        composeRule.onNodeWithText("新增订阅源：4 个").assertIsDisplayed()
        composeRule.onNodeWithText("跳过重复源：2 个").assertIsDisplayed()
        composeRule.onNodeWithText("无效项：1 个").assertIsDisplayed()
        composeRule.onNodeWithText("已自动重连脱钩收藏文章：1 篇").assertIsDisplayed()
        composeRule.onNodeWithText("已在后台为新增的 4 个订阅源启动首轮同步").assertIsDisplayed()
        composeRule.onNodeWithText("知道了").performClick()
        composeRule.waitForIdle()
        assertTrue(summaryDismissed)

        // Lightweight progress bar remains visible below top bar while initial sync runs
        composeRule.onNodeWithText("正在同步新导入的订阅源（1/4）…").assertIsDisplayed()

        // 3. Offline summary & 5 MB error dialog
        transferState = OpmlTransferUiState(
            importError = OpmlImportResult.Failure(OpmlErrorCode.FILE_TOO_LARGE),
        )
        composeRule.onNodeWithText("无法导入 OPML").assertIsDisplayed()
        composeRule.onNodeWithText("所选 OPML 文件超过 5 MB 上限，无法导入。").assertIsDisplayed()
        composeRule.onNodeWithText("知道了").performClick()
        composeRule.waitForIdle()
        assertTrue(errorDismissed)
    }
}
