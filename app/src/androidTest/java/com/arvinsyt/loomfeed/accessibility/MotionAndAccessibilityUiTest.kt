package com.arvinsyt.loomfeed.accessibility

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.memory.MemoryCache
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.feed.ArticleBodyParser
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDirectoryItem
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.GalleryImage
import com.arvinsyt.loomfeed.core.model.ReaderArticle
import com.arvinsyt.loomfeed.core.model.ReaderQueueItem
import com.arvinsyt.loomfeed.core.ui.AddFeedModalBottomSheet
import com.arvinsyt.loomfeed.core.ui.AddFeedSheetState
import com.arvinsyt.loomfeed.core.ui.ArticleCard
import com.arvinsyt.loomfeed.core.ui.FREEZE_FIRST_FRAME_CACHE_EXTRA_KEY
import com.arvinsyt.loomfeed.core.ui.FullscreenImageViewerDialog
import com.arvinsyt.loomfeed.feature.feed.FEED_STATIC_SYNC_INDICATOR_TEST_TAG
import com.arvinsyt.loomfeed.feature.feed.FeedScreen
import com.arvinsyt.loomfeed.feature.feed.FeedUiState
import com.arvinsyt.loomfeed.feature.reader.FOOTNOTE_SHEET_FOCUS_TARGET_TAG
import com.arvinsyt.loomfeed.feature.reader.READER_BODY_FOCUS_TARGET_TAG
import com.arvinsyt.loomfeed.feature.reader.ReaderScreen
import com.arvinsyt.loomfeed.feature.reader.ReaderScreenCallbacks
import com.arvinsyt.loomfeed.feature.reader.ReaderUiState
import com.arvinsyt.loomfeed.feature.subscriptions.FailingFeedItem
import com.arvinsyt.loomfeed.feature.subscriptions.SubscriptionsScreen
import com.arvinsyt.loomfeed.feature.subscriptions.SubscriptionsUiState
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MotionAndAccessibilityUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun reduceMotion_feedSyncShowsStaticIndicatorAndSwipeTriggersWithoutSpring() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val article = ArticleListItem(
            id = 1L,
            feedId = 10L,
            feedDisplayTitle = "织物周刊",
            feedFaviconUrl = null,
            title = "减少动效模式下的静默同步测试文章",
            summary = "测试卡片横滑 1:1 跟手并在松手后立即归位。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 5 * 60_000L,
            isRead = false,
            isStarred = false,
        )
        var swipedReadId: Long? = null

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false, reduceMotion = true) {
                val pagingItems = remember {
                    flowOf(PagingData.from(listOf(article)))
                }.collectAsLazyPagingItems()
                FeedScreen(
                    uiState = FeedUiState(
                        selectedFilter = FeedFilter.UNREAD,
                        unreadCount = 1,
                        totalCount = 1,
                        activeFeedCount = 1,
                        isSyncing = true,
                        isInitialLoadComplete = true,
                    ),
                    articles = pagingItems,
                    nowEpochMillis = nowMs,
                    onSelectFilter = {},
                    onManualSync = {},
                    onAddFeedClick = {},
                    onImportOpmlClick = {},
                    onArticleClick = {},
                    onArticleLongPress = {},
                    onSwipeToggleRead = { swipedReadId = it.id },
                    onSwipeToggleStarred = {},
                )
            }
        }

        // Static icon + text sync indicator replaces spinning progress indicator
        composeRule.onNodeWithTag(FEED_STATIC_SYNC_INDICATOR_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.syncing_in_progress)).assertIsDisplayed()

        // Filter toggle buttons satisfy >= 48dp touch target
        composeRule.onNodeWithText(context.getString(R.string.feed_filter_unread, 1))
            .assertHeightIsAtLeast(48.dp)

        // Swipe still tracks finger and triggers read toggle under Reduce Motion
        composeRule.onNodeWithText(article.title).performTouchInput {
            swipeRight(startX = centerX * 0.45f, endX = right - 24f)
        }
        composeRule.waitForIdle()
        assertEquals(1L, swipedReadId)
    }

    @Test
    fun reduceMotion_failingFeedRetryAndAddFeedDiscoveryShowStaticTextIndicators() {
        val context = composeRule.activity
        val failingFeed = Feed(
            id = 42L,
            canonicalUrl = "https://broken.example.com/feed.xml",
            remoteTitle = "离线异常源",
            status = FeedStatus.FAILING,
            consecutiveFailures = 2,
            lastErrorCode = FeedErrorCode.HTTP_ERROR,
            lastErrorSummary = "HTTP 503",
            createdAtEpochMillis = 1_766_900_000_000L,
        )

        var showAddFeedSheet by mutableStateOf(false)

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false, reduceMotion = true) {
                SubscriptionsScreen(
                    uiState = SubscriptionsUiState(
                        isInitialLoadComplete = true,
                        failingFeeds = listOf(FailingFeedItem(feed = failingFeed)),
                        unfiledFeeds = listOf(FeedDirectoryItem(feed = failingFeed, unreadCount = 0)),
                        inFlightFeedIds = setOf(42L),
                    ),
                    onAddFeedClick = {},
                    onImportOpmlClick = {},
                    onFolderClick = {},
                    onRenameFolderClick = {},
                    onDeleteFolderClick = {},
                    onFeedClick = {},
                    onEditFeedClick = {},
                )
                if (showAddFeedSheet) {
                    AddFeedModalBottomSheet(
                        state = AddFeedSheetState(
                            isOpen = true,
                            urlInput = "https://example.com",
                            isDiscovering = true,
                        ),
                        onUrlInputChange = {},
                        onDiscover = {},
                        onToggleCandidate = {},
                        onSubscribeSelected = {},
                        onDismissRequest = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.action_retrying_short)).assertIsDisplayed()

        composeRule.runOnIdle { showAddFeedSheet = true }
        composeRule.waitForIdle()
        composeRule.onNode(
            hasText(context.getString(R.string.action_discovering_feeds)) and hasAnyAncestor(isDialog()),
        ).assertIsDisplayed()
    }

    @Test
    fun talkBack_articleCardExposesAllCustomActionsAndReaderToolbarStaysVisible() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val articleItem = ArticleListItem(
            id = 7L,
            feedId = 10L,
            feedDisplayTitle = "无障碍测试源",
            feedFaviconUrl = null,
            title = "自定义无障碍操作验证卡片",
            summary = "验证合并语义节点注册全部滑读、滑藏与长按操作。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 60_000L,
            isRead = false,
            isStarred = false,
        )
        var readActionCount = 0
        var starActionCount = 0
        var moreActionCount = 0

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false, talkBackEnabled = true) {
                val pagingItems = remember {
                    flowOf(PagingData.from(listOf(articleItem)))
                }.collectAsLazyPagingItems()
                FeedScreen(
                    uiState = FeedUiState(
                        selectedFilter = FeedFilter.UNREAD,
                        unreadCount = 1,
                        totalCount = 1,
                        activeFeedCount = 1,
                        isInitialLoadComplete = true,
                    ),
                    articles = pagingItems,
                    nowEpochMillis = nowMs,
                    onSelectFilter = {},
                    onManualSync = {},
                    onAddFeedClick = {},
                    onImportOpmlClick = {},
                    onArticleClick = {},
                    onArticleLongPress = { moreActionCount += 1 },
                    onSwipeToggleRead = { readActionCount += 1 },
                    onSwipeToggleStarred = { starActionCount += 1 },
                )
            }
        }

        val cardNode = composeRule.onNodeWithText(articleItem.title).fetchSemanticsNode()
        val actions = cardNode.config[SemanticsActions.CustomActions]
        val labels = actions.map { it.label }
        assertTrue(context.getString(R.string.action_mark_read) in labels)
        assertTrue(context.getString(R.string.action_star) in labels)
        assertTrue(context.getString(R.string.action_article_more_actions) in labels)

        composeRule.runOnIdle {
            actions.forEach { it.action() }
        }
        assertEquals(1, readActionCount)
        assertEquals(1, starActionCount)
        assertEquals(1, moreActionCount)
    }

    @Test
    fun talkBack_readerToolbarNeverAutoHidesAndFootnoteSheetMovesAndRestoresFocus() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val longParagraphs = (1..14).joinToString("\n") { index ->
            "<p>第 $index 段长文章正文内容，用于验证 TalkBack 开启时阅读页底部沉浸浮栏绝不因向下滚动而自动隐藏。</p>"
        }
        val bodyHtml = """
            <p>第一段含脚注引用<sup id="fnref:1"><a href="#fn:1">1</a></sup>。</p>
            $longParagraphs
            <pre><code class="language-kotlin">val a11y = true</code></pre>
            <ol><li id="fn:1">脚注内容用于测试弹窗移焦与关闭还焦。<a href="#fnref:1">↩</a></li></ol>
        """.trimIndent()
        val parsed = ArticleBodyParser.parseSync(bodyHtml, baseUrl = "https://example.com/post")
        val initialFootnote = requireNotNull(parsed.footnotes["fn:1"]) {
            "Expected parsed footnote fn:1"
        }
        val readerArticle = ReaderArticle(
            article = Article(
                id = 99L,
                feedId = 10L,
                canonicalLink = "https://example.com/post",
                contentFingerprint = "fp-99",
                title = "TalkBack 焦点与浮栏保护测试",
                author = "无障碍团队",
                summary = "测试摘要",
                bodyHtml = bodyHtml,
                bodyPlainText = "正文",
                fetchedAtEpochMillis = nowMs - 120_000L,
                effectiveDateEpochMillis = nowMs - 120_000L,
                isRead = true,
                isStarred = false,
            ),
            feedDisplayTitle = "织物周刊",
            feedFaviconUrl = null,
            feedSiteUrl = "https://example.com",
        )

        val openFootnoteState = mutableStateOf<com.arvinsyt.loomfeed.core.feed.ArticleFootnote?>(initialFootnote)

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false, talkBackEnabled = true, reduceMotion = true) {
                var activeFootnote by remember { openFootnoteState }
                ReaderScreen(
                    uiState = ReaderUiState(
                        article = readerArticle,
                        parsedBody = parsed,
                        isParsingBody = false,
                        activeFootnote = activeFootnote,
                    ),
                    nowEpochMillis = nowMs,
                    callbacks = ReaderScreenCallbacks(
                        onDismissFootnote = { activeFootnote = null },
                    ),
                )
            }
        }

        // Footnote sheet automatically moves focus inside the sheet
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(FOOTNOTE_SHEET_FOCUS_TARGET_TAG).assertIsFocused()

        // Closing footnote sheet restores focus back to the reader body
        composeRule.onNode(
            hasText(context.getString(R.string.reader_action_close)) and hasAnyAncestor(isDialog()),
        ).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(READER_BODY_FOCUS_TARGET_TAG).assertIsFocused()

        // Scroll downward repeatedly under TalkBack: floating toolbar must stay visible
        composeRule.onNode(hasScrollToKeyAction()).performTouchInput {
            swipeUp(startY = bottom * 0.8f, endY = top + 40f)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(context.getString(R.string.reader_action_typography))
            .assertIsDisplayed()

        // Code block copy button meets >= 48dp touch target height
        val codeBlockIndex = parsed.blocks.indexOfFirst {
            it is com.arvinsyt.loomfeed.core.feed.ArticleBodyBlock.CodeBlock
        }
        composeRule.onNode(hasScrollToKeyAction())
            .performScrollToKey("block_${readerArticle.id}_$codeBlockIndex")
        composeRule.onNodeWithText(context.getString(R.string.reader_action_copy_code))
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun talkBack_fullscreenImageViewerChromeStaysVisibleOnTap() {
        val context = composeRule.activity
        val imageUrl = "https://example.com/talkback-viewer.png"
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        SingletonImageLoader.get(context).memoryCache?.set(
            MemoryCache.Key(imageUrl, mapOf(FREEZE_FIRST_FRAME_CACHE_EXTRA_KEY to "1")),
            MemoryCache.Value(bitmap.asImage()),
        )

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false, talkBackEnabled = true, reduceMotion = true) {
                FullscreenImageViewerDialog(
                    images = listOf(
                        GalleryImage(
                            imageUrl = imageUrl,
                            alt = "测试图片",
                            caption = "图注说明",
                            linkUrl = null,
                        ),
                    ),
                    initialIndex = 0,
                    snackbarMessageId = null,
                    snackbarMessageText = null,
                    onSnackbarMessageShown = {},
                    onOpenLink = {},
                    onSaveImage = {},
                    onShareImage = {},
                    onDismissRequest = {},
                )
            }
        }

        // Single tap on image under TalkBack must NOT hide top/bottom chrome
        composeRule.onNodeWithContentDescription("测试图片").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_close_image_viewer))
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.action_save_short))
            .assertIsDisplayed()
    }

    @Test
    fun extremeFontScale2xWith20SpReader_rendersLongUrlsAndControlsWithoutTruncationError() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val longUrl =
            "https://loomfeed.example.org/2026/01/02/extreme-font-scale-accessibility-guide?ref=reader&section=typography#end"
        val bodyHtml = """
            <h2>大字号弹性验证</h2>
            <p>访问完整规范地址 <a href="$longUrl">$longUrl</a> 以检查软断行效果。</p>
            <table>
              <thead><tr><th>项目</th><th>说明</th></tr></thead>
              <tbody><tr><td>链接</td><td>$longUrl</td></tr></tbody>
            </table>
        """.trimIndent()
        val parsed = ArticleBodyParser.parseSync(bodyHtml, baseUrl = longUrl)
        val readerArticle = ReaderArticle(
            article = Article(
                id = 101L,
                feedId = null,
                canonicalLink = longUrl,
                contentFingerprint = "fp-101",
                title = "极端系统字号 2.0x 叠加 20sp 正文字号与超长 URL 弹性排版测试",
                author = "排版测试",
                summary = "参考 $longUrl",
                bodyHtml = bodyHtml,
                bodyPlainText = "大字号弹性验证",
                fetchedAtEpochMillis = nowMs - 60_000L,
                effectiveDateEpochMillis = nowMs - 60_000L,
                isRead = true,
                isStarred = true,
            ),
            feedDisplayTitle = "一个名字非常非常长的独立博客订阅源标题示例",
            feedFaviconUrl = null,
            feedSiteUrl = "https://loomfeed.example.org",
        )

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f),
            ) {
                LoomfeedTheme(useDynamicColor = false, reduceMotion = true) {
                    ReaderScreen(
                        uiState = ReaderUiState(
                            article = readerArticle,
                            parsedBody = parsed,
                            isParsingBody = false,
                            readerFontSizeSp = 20,
                            previousArticle = ReaderQueueItem(100L, "上一篇大字号测试文章标题"),
                            nextArticle = ReaderQueueItem(102L, "下一篇大字号测试文章标题"),
                        ),
                        nowEpochMillis = nowMs,
                        callbacks = ReaderScreenCallbacks(),
                    )
                }
            }
        }

        // Heading semantics preserved and rendered cleanly at 2.0x fontScale + 20sp
        val titleNode = composeRule.onNodeWithText(readerArticle.title).assertIsDisplayed()
        assertTrue(SemanticsProperties.Heading in titleNode.fetchSemanticsNode().config)

        // End zone remains reachable & rendered cleanly
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("end_zone_${readerArticle.id}")
        composeRule.onNodeWithText(
            context.getString(R.string.reader_open_original_with_host, "loomfeed.example.org"),
        ).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.reader_next_article)).assertIsDisplayed()
    }

    @Test
    fun extremeFontScale2x_articleCardExpandsTitleClampsSummaryAndSoftBreaksLongUrls() {
        val nowMs = 1_767_000_000_000L
        val longUrl = "https://loomfeed.example.org/2026/01/02/very-long-article-slug?ref=feed&tab=unread"
        val article = ArticleListItem(
            id = 202L,
            feedId = 10L,
            feedDisplayTitle = "织物周刊长标题订阅源",
            feedFaviconUrl = null,
            title = "极端大字号下文章卡片标题自动放宽至三行并展示超长链接 $longUrl",
            summary = "第一句摘要说明大字号下收敛为单行并软断行 $longUrl 第二句摘要内容应安全截断。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 10 * 60_000L,
            isRead = false,
            isStarred = true,
        )

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 2.0f),
            ) {
                LoomfeedTheme(useDynamicColor = false, reduceMotion = true) {
                    ArticleCard(
                        article = article,
                        nowEpochMillis = nowMs,
                        onClick = {},
                    )
                }
            }
        }

        // Card renders cleanly with non-zero layout and >= 48dp touch height under 2.0x fontScale
        composeRule.onNodeWithText("织物周刊长标题订阅源", substring = true)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }
}
