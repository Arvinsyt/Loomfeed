package com.arvinsyt.loomfeed.feature.reader

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.memory.MemoryCache
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.feed.ArticleBodyBlock
import com.arvinsyt.loomfeed.core.feed.ArticleBodyParser
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.GalleryImage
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
                        article = current,
                        parsedBody = currentParsed,
                        isParsingBody = false,
                        previousArticle = if (current.id == 2L) ReaderQueueItem(1L, articleOne.title) else null,
                        nextArticle = if (current.id == 1L) ReaderQueueItem(2L, articleTwo.title) else null,
                        activeFootnote = activeFootnote,
                    ),
                    nowEpochMillis = nowMs,
                    onNavigateBack = {},
                    onToggleStarred = {},
                    onShareArticle = {},
                    onOpenLink = { openedUrls += it },
                    onOpenFootnote = { id -> activeFootnote = currentParsed.footnotes[id] },
                    onDismissFootnote = { activeFootnote = null },
                    onNavigatePrevious = { current = articleOne },
                    onNavigateNext = { current = articleTwo },
                    onCodeCopied = { codeCopiedCalled = true },
                    onOpenComplexTable = {},
                    onDismissComplexTable = {},
                    onOpenImage = {},
                    onDismissImageViewer = {},
                    onLongPressImage = {},
                    onDismissImageContextMenu = {},
                    onViewContextMenuImage = {},
                    onSaveImage = {},
                    onShareImage = {},
                    onConfirmUnstarDetached = {},
                    onDismissUnstarDetached = {},
                    onMessageShown = {},
                    onViewerMessageShown = {},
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
                            onToggleStarred = {},
                            onShareArticle = {},
                            onOpenLink = {},
                            onOpenFootnote = {},
                            onDismissFootnote = {},
                            onNavigatePrevious = {},
                            onNavigateNext = {},
                            onCodeCopied = {},
                            onOpenComplexTable = {},
                            onDismissComplexTable = {},
                            onOpenImage = {},
                            onDismissImageViewer = {},
                            onLongPressImage = {},
                            onDismissImageContextMenu = {},
                            onViewContextMenuImage = {},
                            onSaveImage = {},
                            onShareImage = {},
                            onConfirmUnstarDetached = {},
                            onDismissUnstarDetached = {},
                            onMessageShown = {},
                            onViewerMessageShown = {},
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

    @Test
    fun readerScreen_complexTablePreviewOpensSandboxedDialogAndClosesWithNativeTopBar() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val tableHtml = """
            <figure>
              <table>
                <thead><tr><th colspan="2">季度汇总</th><th>同比</th><th>环比</th><th>备注</th></tr></thead>
                <tbody><tr><td>Q1</td><td>120</td><td>+12%</td><td>+4%</td><td>稳健</td></tr></tbody>
              </table>
              <figcaption>年度核心指标表</figcaption>
            </figure>
        """.trimIndent()
        val parsed = ArticleBodyParser.parseSync(tableHtml)
        val article = ReaderArticle(
            article = Article(
                id = 77L,
                feedId = 10L,
                canonicalLink = null,
                contentFingerprint = "fp-table",
                title = "含复杂表格的纯离线文章",
                summary = "摘要",
                bodyHtml = tableHtml,
                bodyPlainText = "年度核心指标表",
                fetchedAtEpochMillis = nowMs,
                effectiveDateEpochMillis = nowMs,
                isRead = true,
            ),
            feedDisplayTitle = "数据刊物",
            feedFaviconUrl = null,
            feedSiteUrl = null,
        )

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                var activeTable by remember { mutableStateOf<ArticleBodyBlock.ComplexTable?>(null) }
                ReaderScreen(
                    uiState = ReaderUiState(
                        article = article,
                        parsedBody = parsed,
                        galleryImages = parsed.galleryImages.map { it.toGalleryImage() },
                        activeComplexTable = activeTable,
                    ),
                    nowEpochMillis = nowMs,
                    onNavigateBack = {},
                    onToggleStarred = {},
                    onShareArticle = {},
                    onOpenLink = {},
                    onOpenFootnote = {},
                    onDismissFootnote = {},
                    onNavigatePrevious = {},
                    onNavigateNext = {},
                    onCodeCopied = {},
                    onOpenComplexTable = { activeTable = it },
                    onDismissComplexTable = { activeTable = null },
                    onOpenImage = {},
                    onDismissImageViewer = {},
                    onLongPressImage = {},
                    onDismissImageContextMenu = {},
                    onViewContextMenuImage = {},
                    onSaveImage = {},
                    onShareImage = {},
                    onConfirmUnstarDetached = {},
                    onDismissUnstarDetached = {},
                    onMessageShown = {},
                    onViewerMessageShown = {},
                )
            }
        }

        composeRule.onNodeWithText("年度核心指标表").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.reader_action_view_table)).performClick()
        composeRule.waitForIdle()

        // Native top close bar renders inside fullscreen sandbox dialog
        composeRule.onNodeWithContentDescription(context.getString(R.string.reader_action_close_table))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        // Back in article reader after closing table dialog
        composeRule.onNodeWithText("含复杂表格的纯离线文章").assertIsDisplayed()
    }

    @Test
    fun readerScreen_linkedImageTapOpensGalleryAtIndexAndLongPressOpensThreeItemMenu() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val pic1Url = "https://example.invalid/pic-1.png"
        val pic2Url = "https://example.invalid/pic-2.png"
        seedCoilMemoryCacheImage(context, pic1Url, 0xFF3A5A78.toInt())
        seedCoilMemoryCacheImage(context, pic2Url, 0xFF9A6B3E.toInt())

        val bodyHtml = """
            <figure>
              <img src="$pic1Url" alt="第一张图" width="800" height="600" />
              <figcaption>第一张说明</figcaption>
            </figure>
            <figure>
              <a href="https://example.com/linked-story">
                <img src="$pic2Url" alt="第二张带链图" width="900" height="600" />
              </a>
              <figcaption>第二张带链说明</figcaption>
            </figure>
        """.trimIndent()
        val parsed = ArticleBodyParser.parseSync(bodyHtml, baseUrl = "https://example.com/post")
        val gallery = parsed.galleryImages.map { it.toGalleryImage() }
        val article = ReaderArticle(
            article = Article(
                id = 88L,
                feedId = 10L,
                canonicalLink = "https://example.com/post",
                contentFingerprint = "fp-img",
                title = "图文画廊测试文章",
                summary = "摘要",
                bodyHtml = bodyHtml,
                bodyPlainText = "图文画廊测试文章",
                fetchedAtEpochMillis = nowMs,
                effectiveDateEpochMillis = nowMs,
                isRead = true,
            ),
            feedDisplayTitle = "影像志",
            feedFaviconUrl = null,
            feedSiteUrl = "https://example.com",
        )

        val openedLinks = mutableListOf<String>()
        val savedUrls = mutableListOf<String>()
        val sharedUrls = mutableListOf<String>()

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                var viewerIndex by remember { mutableStateOf<Int?>(null) }
                var menuImage by remember { mutableStateOf<GalleryImage?>(null) }
                ReaderScreen(
                    uiState = ReaderUiState(
                        article = article,
                        parsedBody = parsed,
                        galleryImages = gallery,
                        activeImageViewerIndex = viewerIndex,
                        contextMenuImage = menuImage,
                    ),
                    nowEpochMillis = nowMs,
                    onNavigateBack = {},
                    onToggleStarred = {},
                    onShareArticle = {},
                    onOpenLink = { openedLinks += it },
                    onOpenFootnote = {},
                    onDismissFootnote = {},
                    onNavigatePrevious = {},
                    onNavigateNext = {},
                    onCodeCopied = {},
                    onOpenComplexTable = {},
                    onDismissComplexTable = {},
                    onOpenImage = { viewerIndex = it },
                    onDismissImageViewer = { viewerIndex = null },
                    onLongPressImage = { menuImage = it },
                    onDismissImageContextMenu = { menuImage = null },
                    onViewContextMenuImage = {
                        viewerIndex = menuImage?.galleryIndex
                        menuImage = null
                    },
                    onSaveImage = {
                        savedUrls += it
                        menuImage = null
                    },
                    onShareImage = {
                        sharedUrls += it
                        menuImage = null
                    },
                    onConfirmUnstarDetached = {},
                    onDismissUnstarDetached = {},
                    onMessageShown = {},
                    onViewerMessageShown = {},
                )
            }
        }

        // Scroll to the second (linked) image and tap it -> opens viewer at index 1 ("2 / 2") instead of bypassing to link
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("block_88_1")
        composeRule.onNodeWithContentDescription("第二张带链图").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("2 / 2").assertIsDisplayed()
        composeRule.onNode(hasText("第二张带链说明") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.reader_image_open_associated_link))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("https://example.com/linked-story"), openedLinks)

        // Save and Share buttons inside viewer pass the exact image URL
        composeRule.onNodeWithText(context.getString(R.string.action_save_short)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.action_share_short)).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("https://example.invalid/pic-2.png"), savedUrls)
        assertEquals(listOf("https://example.invalid/pic-2.png"), sharedUrls)

        // Close viewer -> long press body image opens 3-item light menu
        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_close_image_viewer)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("第二张带链图").performTouchInput { longClick() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(context.getString(R.string.reader_image_menu_view)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.reader_image_menu_open_link)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.reader_image_menu_save_or_share))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.action_save_image)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_share_image)).assertIsDisplayed()
    }

    private fun seedCoilMemoryCacheImage(
        context: android.content.Context,
        url: String,
        colorArgb: Int,
    ) {
        val memoryCache = SingletonImageLoader.get(context).memoryCache ?: return
        val bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply {
            eraseColor(colorArgb)
        }
        memoryCache[MemoryCache.Key(url)] = MemoryCache.Value(bitmap.asImage())
    }
}
