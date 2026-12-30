package com.arvinsyt.loomfeed.feature.reader

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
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
import com.arvinsyt.loomfeed.core.model.ReaderFontFamily
import com.arvinsyt.loomfeed.core.model.ReaderQueueItem
import com.arvinsyt.loomfeed.core.model.ReaderThemeOption
import com.arvinsyt.loomfeed.core.model.ThemeMode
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
                    callbacks = ReaderScreenCallbacks(
                        onOpenLink = { openedUrls += it },
                        onOpenFootnote = { id -> activeFootnote = currentParsed.footnotes[id] },
                        onDismissFootnote = { activeFootnote = null },
                        onNavigatePrevious = { current = articleOne },
                        onNavigateNext = { current = articleTwo },
                        onCodeCopied = { codeCopiedCalled = true },
                    ),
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
                            callbacks = ReaderScreenCallbacks(
                                onNavigateBack = onNavigateBack,
                            ),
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
                    callbacks = ReaderScreenCallbacks(
                        onOpenComplexTable = { activeTable = it },
                        onDismissComplexTable = { activeTable = null },
                    ),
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
                    callbacks = ReaderScreenCallbacks(
                        onOpenLink = { openedLinks += it },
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
                    ),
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

    @Test
    fun readerScreen_floatingToolbarOpensTypographySheetAppliesLivePrefsWithoutJumpingAndRestoresProgress() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val bodyHtml = buildString {
            for (index in 1..8) {
                append("<h2>第 ")
                append(index)
                append(" 节标题</h2>")
                append("<p>第 ")
                append(index)
                append(" 段正文内容：这是一段足够长的离线排版测试段落，用于验证静默恢复阅读进度以及在调节字号、行距、字体与主题时保持当前段落锚点不跳回顶部。</p>")
            }
        }
        val parsed = ArticleBodyParser.parseSync(bodyHtml, baseUrl = "https://example.com/long")
        // Block index 8 corresponds to "第 5 节标题" (each section has heading + paragraphGroup = 2 blocks)
        val initialArticle = ReaderArticle(
            article = Article(
                id = 99L,
                feedId = 10L,
                canonicalLink = "https://example.com/long",
                contentFingerprint = "fp-long",
                title = "长文排版与阅读进度验证",
                summary = "摘要",
                bodyHtml = bodyHtml,
                bodyPlainText = "长文排版",
                fetchedAtEpochMillis = nowMs,
                effectiveDateEpochMillis = nowMs,
                isRead = true,
                isStarred = false,
                readingProgressBlockIndex = 8,
                readingProgressBlockOffset = 0.35f,
            ),
            feedDisplayTitle = "书刊志",
            feedFaviconUrl = null,
            feedSiteUrl = "https://example.com",
        )

        val openedOriginalUrls = mutableListOf<String>()

        composeRule.setContent {
            var article by remember { mutableStateOf(initialArticle) }
            var sheetOpen by remember { mutableStateOf(false) }
            var fontSizeSp by remember { mutableStateOf(16) }
            var lineHeight by remember { mutableStateOf(1.7f) }
            var fontFamily by remember { mutableStateOf(ReaderFontFamily.SANS) }
            var themeOption by remember { mutableStateOf(ReaderThemeOption.SYSTEM) }

            val themeMode = when (themeOption) {
                ReaderThemeOption.SYSTEM -> ThemeMode.SYSTEM
                ReaderThemeOption.LIGHT -> ThemeMode.LIGHT
                ReaderThemeOption.DARK,
                ReaderThemeOption.AMOLED_BLACK,
                -> ThemeMode.DARK
            }
            val useAmoled = themeOption == ReaderThemeOption.AMOLED_BLACK

            LoomfeedTheme(
                themeMode = themeMode,
                useAmoledBlack = useAmoled,
                useDynamicColor = false,
            ) {
                ReaderScreen(
                    uiState = ReaderUiState(
                        article = article,
                        parsedBody = parsed,
                        isTypographySheetOpen = sheetOpen,
                        readerFontSizeSp = fontSizeSp,
                        readerLineHeight = lineHeight,
                        readerFontFamily = fontFamily,
                        activeThemeOption = themeOption,
                    ),
                    nowEpochMillis = nowMs,
                    callbacks = ReaderScreenCallbacks(
                        onToggleReadStatus = {
                            article = article.copy(article = article.article.copy(isRead = !article.isRead))
                        },
                        onToggleStarred = {
                            article = article.copy(article = article.article.copy(isStarred = !article.isStarred))
                        },
                        onOpenTypographySheet = { sheetOpen = true },
                        onDismissTypographySheet = { sheetOpen = false },
                        onSelectFontSizeSp = { fontSizeSp = it },
                        onSelectLineHeight = { lineHeight = it },
                        onSelectFontFamily = { fontFamily = it },
                        onSelectThemeOption = { themeOption = it },
                        onOpenLink = { openedOriginalUrls += it },
                    ),
                )
            }
        }

        // Silent Reading Progress restore lands directly on section 5 without jumping to top
        composeRule.waitForIdle()
        composeRule.onNodeWithText("第 5 节标题").assertIsDisplayed()

        // 4-button HorizontalFloatingToolbar: Read toggle, Star toggle, Aa typography, Open original
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_mark_unread))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_mark_read))
            .assertIsDisplayed()

        composeRule.onNodeWithContentDescription(context.getString(R.string.action_star))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_unstar))
            .assertIsDisplayed()

        composeRule.onNodeWithContentDescription(context.getString(R.string.action_open_original))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("https://example.com/long"), openedOriginalUrls)

        // Open Aa compact typography & 4-way theme sheet
        composeRule.onNodeWithContentDescription(context.getString(R.string.reader_action_typography))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(context.getString(R.string.reader_typography_sheet_title)).assertIsDisplayed()
        composeRule.onNode(hasText("20") and isToggleable()).performClick()
        composeRule.onNode(hasText(context.getString(R.string.reader_typography_line_height_relaxed)) and isToggleable())
            .performClick()
        composeRule.onNode(hasText(context.getString(R.string.reader_typography_font_serif)) and isToggleable())
            .performClick()
        composeRule.onNode(hasText(context.getString(R.string.theme_option_amoled)) and isToggleable())
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasText("20") and isToggleable()).assertIsOn()
        composeRule.onNode(hasText(context.getString(R.string.theme_option_amoled)) and isToggleable()).assertIsOn()

        // Close sheet and verify anchor stayed on section 5 (did not jump back to top)
        composeRule.onNodeWithText(context.getString(R.string.reader_action_close)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("第 5 节标题").assertIsDisplayed()

        // Re-open Aa sheet and shrink from 20sp/1.9x down to 14sp/1.5x -> anchor still stays on section 5
        composeRule.onNodeWithContentDescription(context.getString(R.string.reader_action_typography))
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasText("14") and isToggleable()).performClick()
        composeRule.onNode(hasText(context.getString(R.string.reader_typography_line_height_compact)) and isToggleable())
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.reader_action_close)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("第 5 节标题").assertIsDisplayed()
    }

    @Test
    fun readerScreen_floatingToolbarUnstarOnDetachedArticleTriggersConfirmDialog() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val detachedArticle = ReaderArticle(
            article = Article(
                id = 101L,
                feedId = null,
                originFeedTitle = "已退订月刊",
                originCanonicalUrl = "https://retired.example.com/feed.xml",
                canonicalLink = "https://retired.example.com/101",
                contentFingerprint = "fp-detached",
                title = "脱钩收藏测试文章",
                summary = "摘要",
                bodyHtml = "<p>脱钩正文</p>",
                bodyPlainText = "脱钩正文",
                fetchedAtEpochMillis = nowMs,
                effectiveDateEpochMillis = nowMs,
                isRead = true,
                isStarred = true,
                starredAtEpochMillis = nowMs,
            ),
            feedDisplayTitle = "已退订月刊",
            feedFaviconUrl = null,
            feedSiteUrl = "https://retired.example.com",
        )
        var confirmedRemoval = false

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                var showDialog by remember { mutableStateOf(false) }
                ReaderScreen(
                    uiState = ReaderUiState(
                        article = detachedArticle,
                        parsedBody = ArticleBodyParser.parseSync("<p>脱钩正文</p>"),
                        showDetachedUnstarDialog = showDialog,
                    ),
                    nowEpochMillis = nowMs,
                    callbacks = ReaderScreenCallbacks(
                        onToggleStarred = { showDialog = true },
                        onConfirmUnstarDetached = {
                            confirmedRemoval = true
                            showDialog = false
                        },
                        onDismissUnstarDetached = { showDialog = false },
                    ),
                )
            }
        }

        composeRule.onNodeWithContentDescription(context.getString(R.string.action_unstar))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(context.getString(R.string.dialog_unstar_detached_title)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_confirm_remove_detached)).performClick()
        composeRule.waitForIdle()
        assertTrue(confirmedRemoval)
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
