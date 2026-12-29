package com.arvinsyt.loomfeed.feature.reader

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.feed.ArticleBodyParser
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ReaderArticle
import com.arvinsyt.loomfeed.core.model.ReaderQueueItem
import com.arvinsyt.loomfeed.feature.feed.FeedUiState
import com.arvinsyt.loomfeed.navigation.FeedAppCallbacks
import com.arvinsyt.loomfeed.navigation.LoomfeedAppContent
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderScreenUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun readerScreen_rendersPaperJournalHeaderBlocksCodeCopyOriginalButtonAndPrevNextNavigation() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val bodyHtml = """
            <h2>排版细节</h2>
            <p>第一段纸感正文内容<sup id="fnref:1"><a href="#fn:1">1</a></sup>，含 <a href="https://example.com/inside">正文外链</a>。</p>
            <p>第二段与第一段合并在同一选字容器内。</p>
            <pre><code class="language-kotlin">val reader = "Loomfeed"</code></pre>
            <table>
              <thead><tr><th>属性</th><th>数值</th></tr></thead>
              <tbody><tr><td>边距</td><td>20dp</td></tr></tbody>
            </table>
            <ol><li id="fn:1">这是一条测试脚注内容。<a href="#fnref:1">↩</a></li></ol>
        """.trimIndent()
        val parsed = ArticleBodyParser.parseSync(bodyHtml, baseUrl = "https://www.example.com/posts/1")

        val articleOne = ReaderArticle(
            article = Article(
                id = 1L,
                feedId = 10L,
                canonicalLink = "https://www.example.com/posts/1",
                contentFingerprint = "fp-1",
                title = "纸感书刊阅读体验设计",
                author = "林墨",
                summary = "摘要",
                bodyHtml = bodyHtml,
                bodyPlainText = "排版细节",
                coverImageUrl = "https://www.example.com/cover.jpg",
                fetchedAtEpochMillis = nowMs - 10 * 60_000L,
                effectiveDateEpochMillis = nowMs - 10 * 60_000L,
                isRead = true,
            ),
            feedDisplayTitle = "织物周刊",
            feedFaviconUrl = null,
            feedSiteUrl = "https://www.example.com",
        )
        val articleTwo = articleOne.copy(
            article = articleOne.article.copy(
                id = 2L,
                title = "下一篇：离线优先架构",
                bodyHtml = "<p>第二篇文章正文。</p>",
            ),
        )
        val parsedTwo = ArticleBodyParser.parseSync(articleTwo.bodyHtml)

        val openedUrls = mutableListOf<String>()
        var codeCopiedCalled = false

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                var current by remember { mutableStateOf(articleOne) }
                var activeFootnote by remember { mutableStateOf(parsed.footnotes["fn:1"]) }
                val currentParsed = if (current.id == 1L) parsed else parsedTwo
                ReaderScreen(
                    uiState = ReaderUiState(
                        isInitialLoadComplete = true,
                        article = current,
                        parsedBody = currentParsed,
                        isParsingBody = false,
                        previousArticle = if (current.id == 2L) ReaderQueueItem(1L, articleOne.title) else null,
                        nextArticle = if (current.id == 1L) ReaderQueueItem(2L, articleTwo.title) else null,
                        activeFootnote = activeFootnote,
                    ),
                    nowEpochMillis = nowMs,
                    onNavigateBack = {},
                    onShareArticle = {},
                    onOpenLink = { openedUrls += it },
                    onOpenFootnote = { id -> activeFootnote = currentParsed.footnotes[id] },
                    onDismissFootnote = { activeFootnote = null },
                    onNavigatePrevious = { current = articleOne },
                    onNavigateNext = { current = articleTwo },
                    onCodeCopied = { codeCopiedCalled = true },
                    onComplexTableWithoutOriginalLink = {},
                    onConfirmUnstarDetached = {},
                    onDismissUnstarDetached = {},
                    onMessageShown = {},
                )
            }
        }

        // Footnote ModalBottomSheet renders note content and closes cleanly
        composeRule.onNodeWithText(context.getString(R.string.reader_footnote_title, "1")).assertIsDisplayed()
        composeRule.onNodeWithText("这是一条测试脚注内容。").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.reader_action_close)).performClick()
        composeRule.waitForIdle()

        // Paper-journal header & blocks
        composeRule.onNodeWithText("纸感书刊阅读体验设计").assertIsDisplayed()
        composeRule.onNodeWithText("排版细节").assertIsDisplayed()
        composeRule.onNodeWithText("KOTLIN").assertIsDisplayed()

        // Code block copy button
        composeRule.onNodeWithText(context.getString(R.string.reader_action_copy_code)).performClick()
        composeRule.waitForIdle()
        assertTrue(codeCopiedCalled)

        // Scroll to end zone -> verify original button with extracted host + Prev/Next cards
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("end_zone_1")
        val openOriginalLabel = context.getString(R.string.reader_open_original_with_host, "example.com")
        composeRule.onNodeWithText(openOriginalLabel).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("https://www.example.com/posts/1"), openedUrls)

        // Tap Next article card -> switches to articleTwo
        composeRule.onNodeWithText("下一篇：离线优先架构").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("第二篇文章正文。").assertIsDisplayed()
    }

    @Test
    fun feedTab_clickingArticleOpensReaderRouteAndBackReturnsToFeed() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val item = ArticleListItem(
            id = 42L,
            feedId = 10L,
            feedDisplayTitle = "织物周刊",
            feedFaviconUrl = null,
            canonicalLink = "https://example.com/42",
            title = "从信息流进入阅读页",
            summary = "点击卡片进入纸感书刊阅读器。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 5 * 60_000L,
            isRead = false,
            isStarred = false,
        )
        var openedArticleId: Long? = null

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                val pagingItems = remember { flowOf(PagingData.from(listOf(item))) }.collectAsLazyPagingItems()
                LoomfeedAppContent(
                    feedUiState = FeedUiState(
                        unreadCount = 1,
                        totalCount = 1,
                        activeFeedCount = 1,
                    ),
                    feedArticles = pagingItems,
                    nowEpochMillis = nowMs,
                    callbacks = FeedAppCallbacks(),
                    readerRoute = { articleId, _, onNavigateBack ->
                        openedArticleId = articleId
                        ReaderScreen(
                            uiState = ReaderUiState(
                                isInitialLoadComplete = true,
                                article = ReaderArticle(
                                    article = Article(
                                        id = articleId,
                                        feedId = 10L,
                                        canonicalLink = "https://example.com/42",
                                        contentFingerprint = "fp-42",
                                        title = "从信息流进入阅读页",
                                        summary = "摘要",
                                        bodyHtml = "<p>这是阅读页正文段落。</p>",
                                        bodyPlainText = "这是阅读页正文段落。",
                                        fetchedAtEpochMillis = nowMs,
                                        effectiveDateEpochMillis = nowMs,
                                        isRead = true,
                                    ),
                                    feedDisplayTitle = "织物周刊",
                                    feedFaviconUrl = null,
                                    feedSiteUrl = "https://example.com",
                                ),
                                parsedBody = ArticleBodyParser.parseSync("<p>这是阅读页正文段落。</p>"),
                            ),
                            nowEpochMillis = nowMs,
                            onNavigateBack = onNavigateBack,
                            onShareArticle = {},
                            onOpenLink = {},
                            onOpenFootnote = {},
                            onDismissFootnote = {},
                            onNavigatePrevious = {},
                            onNavigateNext = {},
                            onCodeCopied = {},
                            onComplexTableWithoutOriginalLink = {},
                            onConfirmUnstarDetached = {},
                            onDismissUnstarDetached = {},
                            onMessageShown = {},
                        )
                    },
                )
            }
        }

        composeRule.onNodeWithText("从信息流进入阅读页").performClick()
        composeRule.waitForIdle()
        assertEquals(42L, openedArticleId)
        composeRule.onNodeWithText("这是阅读页正文段落。").assertIsDisplayed()

        // Navigate back to Feed list
        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_navigate_back)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("点击卡片进入纸感书刊阅读器。").assertIsDisplayed()
    }
}
