package com.arvinsyt.loomfeed.feature.reader

import com.arvinsyt.loomfeed.core.data.ArticleSyncedContentUpdate
import com.arvinsyt.loomfeed.core.feed.ArticleBodyBlock
import com.arvinsyt.loomfeed.core.model.ArticleImageExporter
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.ImageSaveResult
import com.arvinsyt.loomfeed.core.model.ImageShareResult
import com.arvinsyt.loomfeed.core.model.ReaderFontFamily
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.ReaderThemeOption
import com.arvinsyt.loomfeed.core.model.ReadingProgress
import com.arvinsyt.loomfeed.core.model.ThemeMode
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.InMemoryFeedLocalDataSource
import com.arvinsyt.loomfeed.testing.TestAppContainer
import com.arvinsyt.loomfeed.testing.TestDispatcherProvider
import com.arvinsyt.loomfeed.testing.sampleArticle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModelTest {

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun enteringUnreadArticle_autoMarksReadWithTimestampParsesBodyAndOpensFootnote() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val clock = FakeClock(Instant.ofEpochMilli(20_000L))
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = localDataSource,
        )

        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://journal.example.com/feed.xml",
                remoteTitle = "纸感月刊",
                createdAtEpochMillis = 1_000L,
            ),
        )
        val articleId = localDataSource.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "第一篇未读文章",
                    fetchedAt = 5_000L,
                    effectiveDate = 5_000L,
                    isRead = false,
                    bodyHtml = """
                        <p>纸感阅读体验<sup id="fnref:1"><a href="#fn:1">1</a></sup>。</p>
                        <ol><li id="fn:1">这是脚注注释内容。<a href="#fnref:1">↩</a></li></ol>
                    """.trimIndent(),
                ),
            ),
        ).single()

        val viewModel = ReaderViewModel(
            initialArticleId = articleId,
            queueSource = ReaderQueueSource.AllArticles(FeedFilter.UNREAD),
            feedRepository = container.feedRepository,
            userPreferencesRepository = container.userPreferencesRepository,
            articleBodyParser = container.articleBodyParser,
            articleImageExporter = container.articleImageExporter,
            dispatcherProvider = container.dispatcherProvider,
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(articleId, state.article?.id)
        assertTrue(state.article?.isRead == true)
        val stored = localDataSource.snapshotArticles().single { it.id == articleId }
        assertTrue(stored.isRead)
        assertEquals(20_000L, stored.readAtEpochMillis)
        assertFalse(state.isParsingBody)
        assertTrue(state.parsedBody?.blocks?.firstOrNull() is ArticleBodyBlock.ParagraphGroup)

        viewModel.openFootnote("fn:1")
        runCurrent()
        assertEquals("这是脚注注释内容。", viewModel.uiState.value.activeFootnote?.content?.text)

        viewModel.dismissFootnote()
        runCurrent()
        assertNull(viewModel.uiState.value.activeFootnote)

        collector.cancel()
    }

    @Test
    fun enteringAlreadyReadArticle_preservesExistingReadAtTimestamp() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val clock = FakeClock(Instant.ofEpochMilli(50_000L))
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = localDataSource,
        )

        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://journal.example.com/feed.xml",
                remoteTitle = "纸感月刊",
                createdAtEpochMillis = 1_000L,
            ),
        )
        val articleId = localDataSource.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "早已读文章",
                    fetchedAt = 5_000L,
                    effectiveDate = 5_000L,
                    isRead = true,
                    readAt = 9_999L,
                ),
            ),
        ).single()

        val viewModel = ReaderViewModel(
            initialArticleId = articleId,
            queueSource = ReaderQueueSource.AllArticles(FeedFilter.ALL),
            feedRepository = container.feedRepository,
            userPreferencesRepository = container.userPreferencesRepository,
            articleBodyParser = container.articleBodyParser,
            articleImageExporter = container.articleImageExporter,
            dispatcherProvider = container.dispatcherProvider,
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        val stored = localDataSource.snapshotArticles().single { it.id == articleId }
        assertTrue(stored.isRead)
        assertEquals(9_999L, stored.readAtEpochMillis)

        collector.cancel()
    }

    @Test
    fun snapshotQueueNavigation_switchesPrevNextAndAutoMarksEachOpenedUnreadArticleAsRead() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val clock = FakeClock(Instant.ofEpochMilli(30_000L))
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = localDataSource,
        )

        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://journal.example.com/feed.xml",
                remoteTitle = "纸感月刊",
                createdAtEpochMillis = 1_000L,
            ),
        )
        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "文章一", fetchedAt = 3_000L, effectiveDate = 3_000L, isRead = false),
                sampleArticle(feedId = feedId, title = "文章二", fetchedAt = 2_000L, effectiveDate = 2_000L, isRead = false),
                sampleArticle(feedId = feedId, title = "文章三", fetchedAt = 1_000L, effectiveDate = 1_000L, isRead = false),
            ),
        )

        val autoMarkedIds = mutableListOf<Long>()
        val viewModel = ReaderViewModel(
            initialArticleId = ids[1],
            queueSource = ReaderQueueSource.AllArticles(FeedFilter.UNREAD),
            feedRepository = container.feedRepository,
            userPreferencesRepository = container.userPreferencesRepository,
            articleBodyParser = container.articleBodyParser,
            articleImageExporter = container.articleImageExporter,
            dispatcherProvider = container.dispatcherProvider,
            onArticleAutoMarkedRead = { autoMarkedIds += it },
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        assertEquals(ids[1], viewModel.uiState.value.article?.id)
        assertEquals(ids[0], viewModel.uiState.value.previousArticle?.articleId)
        assertEquals("文章一", viewModel.uiState.value.previousArticle?.title)
        assertEquals(ids[2], viewModel.uiState.value.nextArticle?.articleId)
        assertEquals("文章三", viewModel.uiState.value.nextArticle?.title)
        assertTrue(localDataSource.snapshotArticles().single { it.id == ids[1] }.isRead)
        assertFalse(localDataSource.snapshotArticles().single { it.id == ids[2] }.isRead)

        // Navigate to Next (文章三)
        clock.advanceByMillis(1_000L)
        viewModel.navigateToNext()
        runCurrent()

        assertEquals(ids[2], viewModel.uiState.value.article?.id)
        assertEquals(ids[1], viewModel.uiState.value.previousArticle?.articleId)
        assertNull(viewModel.uiState.value.nextArticle)
        val third = localDataSource.snapshotArticles().single { it.id == ids[2] }
        assertTrue(third.isRead)
        assertEquals(31_000L, third.readAtEpochMillis)

        // Navigate back to Previous (文章二) -> still available in snapshot queue even though now Read
        viewModel.navigateToPrevious()
        runCurrent()
        assertEquals(ids[1], viewModel.uiState.value.article?.id)
        assertEquals(ids[0], viewModel.uiState.value.previousArticle?.articleId)
        assertEquals(ids[2], viewModel.uiState.value.nextArticle?.articleId)
        assertEquals(listOf(ids[1], ids[2]), autoMarkedIds)

        collector.cancel()
    }

    @Test
    fun deletingDetachedArticle_stepsToNextInQueueAndNavigatesBackWhenNoNextExists() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val clock = FakeClock(Instant.ofEpochMilli(40_000L))
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = localDataSource,
        )

        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://detached.example.com/feed.xml",
                remoteTitle = "已退订刊物",
                createdAtEpochMillis = 1_000L,
            ),
        )
        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "脱钩文章一",
                    fetchedAt = 3_000L,
                    effectiveDate = 3_000L,
                    isStarred = true,
                    starredAt = 9_000L,
                ),
                sampleArticle(
                    feedId = feedId,
                    title = "脱钩文章二",
                    fetchedAt = 2_000L,
                    effectiveDate = 2_000L,
                    isStarred = true,
                    starredAt = 8_000L,
                ),
            ),
        )
        // Unsubscribe -> both starred articles become Detached Articles
        assertTrue(container.feedRepository.unsubscribeFeed(feedId))

        val viewModel = ReaderViewModel(
            initialArticleId = ids[0],
            queueSource = ReaderQueueSource.StarredArticles,
            feedRepository = container.feedRepository,
            userPreferencesRepository = container.userPreferencesRepository,
            articleBodyParser = container.articleBodyParser,
            articleImageExporter = container.articleImageExporter,
            dispatcherProvider = container.dispatcherProvider,
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        assertEquals(ids[0], viewModel.uiState.value.article?.id)
        assertTrue(viewModel.uiState.value.article?.isDetached == true)
        assertEquals(ids[1], viewModel.uiState.value.nextArticle?.articleId)

        // Request unstarring Detached Article -> shows confirmation dialog first
        viewModel.requestToggleStarred()
        runCurrent()
        assertTrue(viewModel.uiState.value.showDetachedUnstarDialog)

        // Confirm removal -> deletes ids[0] and smoothly steps to ids[1]
        viewModel.confirmUnstarDetachedArticle()
        runCurrent()

        assertFalse(viewModel.uiState.value.showDetachedUnstarDialog)
        assertFalse(viewModel.uiState.value.shouldNavigateBack)
        assertEquals(ids[1], viewModel.uiState.value.article?.id)
        assertNull(viewModel.uiState.value.previousArticle)
        assertNull(viewModel.uiState.value.nextArticle)
        assertTrue(viewModel.uiState.value.pendingMessage is ReaderSnackbarMessage.DetachedArticleRemoved)

        // Removing the last remaining article in the queue -> shouldNavigateBack becomes true
        viewModel.requestToggleStarred()
        viewModel.confirmUnstarDetachedArticle()
        runCurrent()

        assertTrue(viewModel.uiState.value.shouldNavigateBack)
        assertNull(viewModel.uiState.value.article)

        collector.cancel()
    }

    @Test
    fun externalDeletionDuringReading_skipsDeletedNextItemsUntilSurvivingArticle() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = localDataSource,
        )

        val feedId = localDataSource.insertFeed(
            Feed(canonicalUrl = "https://multi.example.com/feed.xml", remoteTitle = "测试源", createdAtEpochMillis = 1L),
        )
        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "第1篇", fetchedAt = 3_000L, effectiveDate = 3_000L, isStarred = true, starredAt = 3_000L),
                sampleArticle(feedId = feedId, title = "第2篇", fetchedAt = 2_000L, effectiveDate = 2_000L, isStarred = true, starredAt = 2_000L),
                sampleArticle(feedId = feedId, title = "第3篇", fetchedAt = 1_000L, effectiveDate = 1_000L, isStarred = true, starredAt = 1_000L),
            ),
        )
        assertTrue(container.feedRepository.unsubscribeFeed(feedId))

        val viewModel = ReaderViewModel(
            initialArticleId = ids[0],
            queueSource = ReaderQueueSource.StarredArticles,
            feedRepository = container.feedRepository,
            userPreferencesRepository = container.userPreferencesRepository,
            articleBodyParser = container.articleBodyParser,
            articleImageExporter = container.articleImageExporter,
            dispatcherProvider = container.dispatcherProvider,
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        // Delete #2 externally, then delete current #1 -> should skip #2 and land on #3
        assertTrue(container.feedRepository.deleteDetachedArticle(ids[1]))
        assertTrue(container.feedRepository.deleteDetachedArticle(ids[0]))
        runCurrent()

        assertFalse(viewModel.uiState.value.shouldNavigateBack)
        assertEquals(ids[2], viewModel.uiState.value.article?.id)
        assertEquals("第3篇", viewModel.uiState.value.article?.title)

        collector.cancel()
    }

    @Test
    fun navigatingNextOntoDeletedTailArticle_staysOnCurrentArticleInsteadOfClosingReader() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = localDataSource,
        )

        val feedId = localDataSource.insertFeed(
            Feed(canonicalUrl = "https://tail.example.com/feed.xml", remoteTitle = "尾篇源", createdAtEpochMillis = 1L),
        )
        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "文章A", fetchedAt = 2_000L, effectiveDate = 2_000L, isStarred = true, starredAt = 2_000L),
                sampleArticle(feedId = feedId, title = "文章B", fetchedAt = 1_000L, effectiveDate = 1_000L, isStarred = true, starredAt = 1_000L),
            ),
        )
        assertTrue(container.feedRepository.unsubscribeFeed(feedId))

        val viewModel = ReaderViewModel(
            initialArticleId = ids[0],
            queueSource = ReaderQueueSource.StarredArticles,
            feedRepository = container.feedRepository,
            userPreferencesRepository = container.userPreferencesRepository,
            articleBodyParser = container.articleBodyParser,
            articleImageExporter = container.articleImageExporter,
            dispatcherProvider = container.dispatcherProvider,
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        // Delete tail article B externally, then tap Next from A -> should stay on A and clear nextArticle
        assertTrue(container.feedRepository.deleteDetachedArticle(ids[1]))
        viewModel.navigateToNext()
        runCurrent()

        assertFalse(viewModel.uiState.value.shouldNavigateBack)
        assertEquals(ids[0], viewModel.uiState.value.article?.id)
        assertNull(viewModel.uiState.value.nextArticle)

        collector.cancel()
    }

    @Test
    fun codeCopiedMessage_emitsAndClearsViaOnMessageShown() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = localDataSource,
        )
        val feedId = localDataSource.insertFeed(
            Feed(canonicalUrl = "https://code.example.com/feed.xml", remoteTitle = "代码源", createdAtEpochMillis = 1L),
        )
        val articleId = localDataSource.insertArticles(
            listOf(sampleArticle(feedId = feedId, title = "代码文章")),
        ).single()

        val viewModel = ReaderViewModel(
            initialArticleId = articleId,
            queueSource = ReaderQueueSource.AllArticles(FeedFilter.ALL),
            feedRepository = container.feedRepository,
            userPreferencesRepository = container.userPreferencesRepository,
            articleBodyParser = container.articleBodyParser,
            articleImageExporter = container.articleImageExporter,
            dispatcherProvider = container.dispatcherProvider,
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        viewModel.onCodeCopied()
        runCurrent()
        val msg = viewModel.uiState.value.pendingMessage
        assertNotNull(msg)
        assertTrue(msg is ReaderSnackbarMessage.CodeCopied)

        viewModel.onMessageShown(msg!!.id)
        runCurrent()
        assertNull(viewModel.uiState.value.pendingMessage)

        collector.cancel()
    }

    @Test
    fun complexTableAndImageGallery_openIndexPreserveLinkMetadataAndInvokeExporter() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val localDataSource = InMemoryFeedLocalDataSource()
        val savedUrls = mutableListOf<String>()
        val sharedUrls = mutableListOf<String>()
        val fakeExporter = object : ArticleImageExporter {
            override suspend fun saveImageToGallery(imageUrl: String): ImageSaveResult {
                savedUrls += imageUrl
                return if (imageUrl.contains("cached")) {
                    ImageSaveResult.Saved("loomfeed-test.png")
                } else {
                    ImageSaveResult.CacheMiss
                }
            }

            override suspend fun shareImage(imageUrl: String): ImageShareResult {
                sharedUrls += imageUrl
                return if (imageUrl.contains("cached")) {
                    ImageShareResult.Launched
                } else {
                    ImageShareResult.CacheMiss
                }
            }
        }
        val container = TestAppContainer(
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = localDataSource,
            articleImageExporter = fakeExporter,
        )
        val feedId = localDataSource.insertFeed(
            Feed(canonicalUrl = "https://rich.example.com/feed.xml", remoteTitle = "图文周刊", createdAtEpochMillis = 1L),
        )
        val bodyHtml = """
            <figure>
              <img src="https://cdn.example.com/cached-1.jpg" alt="第一张" width="800" height="600" />
              <figcaption>第一张图注</figcaption>
            </figure>
            <table>
              <tr><th colspan="2">复杂汇总</th><th colspan="2">备注</th></tr>
              <tr><td>A</td><td>1</td><td>B</td><td>2</td></tr>
            </table>
            <figure>
              <a href="https://example.com/linked-target">
                <img src="https://cdn.example.com/missing-2.png" alt="第二张带链" width="1200" height="900" />
              </a>
              <figcaption>第二张带链图注</figcaption>
            </figure>
        """.trimIndent()
        val articleId = localDataSource.insertArticles(
            listOf(sampleArticle(feedId = feedId, title = "富媒体文章", bodyHtml = bodyHtml)),
        ).single()

        val viewModel = ReaderViewModel(
            initialArticleId = articleId,
            queueSource = ReaderQueueSource.AllArticles(FeedFilter.ALL),
            feedRepository = container.feedRepository,
            userPreferencesRepository = container.userPreferencesRepository,
            articleBodyParser = container.articleBodyParser,
            articleImageExporter = container.articleImageExporter,
            dispatcherProvider = container.dispatcherProvider,
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        // Gallery exposes all article images in order with hyperlink & caption metadata intact
        val gallery = viewModel.uiState.value.galleryImages
        assertEquals(2, gallery.size)
        assertEquals("https://cdn.example.com/cached-1.jpg", gallery[0].imageUrl)
        assertNull(gallery[0].linkUrl)
        assertEquals("https://cdn.example.com/missing-2.png", gallery[1].imageUrl)
        assertEquals("https://example.com/linked-target", gallery[1].linkUrl)
        assertEquals("第二张带链图注", gallery[1].caption)

        // Open complex table sandbox and dismiss
        val complexTable = viewModel.uiState.value.parsedBody!!.blocks
            .filterIsInstance<ArticleBodyBlock.ComplexTable>()
            .single()
        viewModel.openComplexTable(complexTable)
        runCurrent()
        assertEquals(complexTable, viewModel.uiState.value.activeComplexTable)
        viewModel.dismissComplexTable()
        runCurrent()
        assertNull(viewModel.uiState.value.activeComplexTable)

        // Long-press image opens context menu -> View opens gallery at index 1
        viewModel.openImageContextMenu(gallery[1])
        runCurrent()
        assertEquals(gallery[1], viewModel.uiState.value.contextMenuImage)
        viewModel.viewContextMenuImage()
        runCurrent()
        assertNull(viewModel.uiState.value.contextMenuImage)
        assertEquals(1, viewModel.uiState.value.activeImageViewerIndex)

        // Save cached image while viewer is open emits viewerMessage (not hidden behind dialog)
        viewModel.saveImage("https://cdn.example.com/cached-1.jpg")
        runCurrent()
        assertEquals(listOf("https://cdn.example.com/cached-1.jpg"), savedUrls)
        val savedMsg = viewModel.uiState.value.viewerMessage
        assertTrue(savedMsg is ReaderSnackbarMessage.ImageSaved)
        assertNull(viewModel.uiState.value.pendingMessage)
        viewModel.onViewerMessageShown(savedMsg!!.id)
        runCurrent()
        assertNull(viewModel.uiState.value.viewerMessage)

        // Share uncached image while viewer is open emits ImageCacheMiss in viewerMessage
        viewModel.shareImage("https://cdn.example.com/missing-2.png")
        runCurrent()
        assertEquals(listOf("https://cdn.example.com/missing-2.png"), sharedUrls)
        assertTrue(viewModel.uiState.value.viewerMessage is ReaderSnackbarMessage.ImageCacheMiss)

        // Dismiss viewer -> saving from reader context menu emits pendingMessage on ReaderScreen
        viewModel.dismissImageViewer()
        runCurrent()
        assertNull(viewModel.uiState.value.activeImageViewerIndex)
        assertNull(viewModel.uiState.value.viewerMessage)

        viewModel.openImageContextMenu(gallery[0])
        viewModel.saveImage(gallery[0].imageUrl)
        runCurrent()
        assertNull(viewModel.uiState.value.contextMenuImage)
        assertTrue(viewModel.uiState.value.pendingMessage is ReaderSnackbarMessage.ImageSaved)

        collector.cancel()
    }

    @Test
    fun typographySheetAndThemeQuickToggle_reflectAndPersistToUserPreferencesRepository() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = localDataSource,
        )
        val feedId = localDataSource.insertFeed(
            Feed(canonicalUrl = "https://type.example.com/feed.xml", remoteTitle = "排版刊", createdAtEpochMillis = 1L),
        )
        val articleId = localDataSource.insertArticles(
            listOf(sampleArticle(feedId = feedId, title = "排版测试文章")),
        ).single()

        val viewModel = ReaderViewModel(
            initialArticleId = articleId,
            queueSource = ReaderQueueSource.AllArticles(FeedFilter.ALL),
            feedRepository = container.feedRepository,
            userPreferencesRepository = container.userPreferencesRepository,
            articleBodyParser = container.articleBodyParser,
            articleImageExporter = container.articleImageExporter,
            dispatcherProvider = container.dispatcherProvider,
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        assertFalse(viewModel.uiState.value.isTypographySheetOpen)
        assertEquals(16, viewModel.uiState.value.readerFontSizeSp)
        assertEquals(1.7f, viewModel.uiState.value.readerLineHeight, 0.001f)
        assertEquals(ReaderFontFamily.SANS, viewModel.uiState.value.readerFontFamily)
        assertEquals(ReaderThemeOption.SYSTEM, viewModel.uiState.value.activeThemeOption)

        viewModel.openTypographySheet()
        runCurrent()
        assertTrue(viewModel.uiState.value.isTypographySheetOpen)

        viewModel.setReaderFontSizeSp(18)
        viewModel.setReaderLineHeight(1.9f)
        viewModel.setReaderFontFamily(ReaderFontFamily.SERIF)
        viewModel.selectReaderThemeOption(ReaderThemeOption.AMOLED_BLACK)
        runCurrent()

        assertEquals(18, viewModel.uiState.value.readerFontSizeSp)
        assertEquals(1.9f, viewModel.uiState.value.readerLineHeight, 0.001f)
        assertEquals(ReaderFontFamily.SERIF, viewModel.uiState.value.readerFontFamily)
        assertEquals(ReaderThemeOption.AMOLED_BLACK, viewModel.uiState.value.activeThemeOption)

        // Switching to LIGHT preserves useAmoledBlack = true in DataStore
        viewModel.selectReaderThemeOption(ReaderThemeOption.LIGHT)
        runCurrent()
        assertEquals(ReaderThemeOption.LIGHT, viewModel.uiState.value.activeThemeOption)
        val persisted = container.userPreferencesRepository.preferences.first()
        assertEquals(ThemeMode.LIGHT, persisted.themeMode)
        assertTrue(persisted.useAmoledBlack)

        viewModel.dismissTypographySheet()
        runCurrent()
        assertFalse(viewModel.uiState.value.isTypographySheetOpen)

        collector.cancel()
    }

    @Test
    fun readingProgress_debounces500msRestoresOnReentryClearsOnBoundaryAndSyncAndPreservesOnUnread() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val clock = FakeClock(Instant.ofEpochMilli(100_000L))
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = localDataSource,
        )
        val feedId = localDataSource.insertFeed(
            Feed(canonicalUrl = "https://progress.example.com/feed.xml", remoteTitle = "长文刊", createdAtEpochMillis = 1L),
        )
        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "长文章一",
                    fetchedAt = 2_000L,
                    effectiveDate = 2_000L,
                    bodyHtml = "<p>段落一</p><p>段落二</p><p>段落三</p>",
                ),
                sampleArticle(
                    feedId = feedId,
                    title = "长文章二",
                    fetchedAt = 1_000L,
                    effectiveDate = 1_000L,
                    bodyHtml = "<p>第二篇</p>",
                ),
            ),
        )

        val viewModel = ReaderViewModel(
            initialArticleId = ids[0],
            queueSource = ReaderQueueSource.AllArticles(FeedFilter.ALL),
            feedRepository = container.feedRepository,
            userPreferencesRepository = container.userPreferencesRepository,
            articleBodyParser = container.articleBodyParser,
            articleImageExporter = container.articleImageExporter,
            dispatcherProvider = container.dispatcherProvider,
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        // Rapid scroll updates debounce at 500ms: not persisted at 499ms, persisted at 500ms
        viewModel.onReadingPositionChanged(blockIndex = 1, blockOffsetFraction = 0.2f)
        advanceTimeBy(300L)
        runCurrent()
        assertEquals(0, localDataSource.snapshotArticles().single { it.id == ids[0] }.readingProgressBlockIndex)

        viewModel.onReadingPositionChanged(blockIndex = 2, blockOffsetFraction = 0.65f)
        advanceTimeBy(499L)
        runCurrent()
        assertEquals(0, localDataSource.snapshotArticles().single { it.id == ids[0] }.readingProgressBlockIndex)

        advanceTimeBy(1L)
        runCurrent()
        val persistedAfterDebounce = localDataSource.snapshotArticles().single { it.id == ids[0] }
        assertEquals(2, persistedAfterDebounce.readingProgressBlockIndex)
        assertEquals(0.65f, persistedAfterDebounce.readingProgressBlockOffset, 0.001f)

        // Manually toggling back to Unread preserves Reading Progress and clears readAt
        viewModel.toggleReadStatus()
        runCurrent()
        val unreadArticle = localDataSource.snapshotArticles().single { it.id == ids[0] }
        assertFalse(unreadArticle.isRead)
        assertNull(unreadArticle.readAtEpochMillis)
        assertEquals(2, unreadArticle.readingProgressBlockIndex)
        assertEquals(0.65f, unreadArticle.readingProgressBlockOffset, 0.001f)
        assertEquals(
            ReadingProgress(blockIndex = 2, blockOffsetFraction = 0.65f),
            viewModel.uiState.value.article?.readingProgress,
        )

        // Re-entering reader observes preserved Reading Progress silently
        collector.cancel()
        val reopenedViewModel = ReaderViewModel(
            initialArticleId = ids[0],
            queueSource = ReaderQueueSource.AllArticles(FeedFilter.ALL),
            feedRepository = container.feedRepository,
            userPreferencesRepository = container.userPreferencesRepository,
            articleBodyParser = container.articleBodyParser,
            articleImageExporter = container.articleImageExporter,
            dispatcherProvider = container.dispatcherProvider,
        )
        val reopenedCollector = backgroundScope.launch(dispatcher) { reopenedViewModel.uiState.collect {} }
        runCurrent()
        assertEquals(
            ReadingProgress(blockIndex = 2, blockOffsetFraction = 0.65f),
            reopenedViewModel.uiState.value.article?.readingProgress,
        )

        // Reaching top or end boundary clears Reading Progress immediately (and cancels pending save)
        reopenedViewModel.onReadingPositionChanged(blockIndex = 4, blockOffsetFraction = 0.5f)
        advanceTimeBy(200L)
        reopenedViewModel.onReachedReadingBoundary()
        advanceTimeBy(600L)
        runCurrent()
        val clearedArticle = localDataSource.snapshotArticles().single { it.id == ids[0] }
        assertEquals(0, clearedArticle.readingProgressBlockIndex)
        assertEquals(0f, clearedArticle.readingProgressBlockOffset, 0.001f)

        // Pending debounced progress is cancelled when Sync updates article Body and resets progress
        reopenedViewModel.onReadingPositionChanged(blockIndex = 3, blockOffsetFraction = 0.4f)
        advanceTimeBy(250L)
        localDataSource.updateArticleSyncedContent(
            ArticleSyncedContentUpdate(
                articleId = ids[0],
                remoteId = clearedArticle.remoteId,
                canonicalLink = clearedArticle.canonicalLink,
                contentFingerprint = "fp-updated-body",
                title = clearedArticle.title,
                author = clearedArticle.author,
                summary = "新摘要",
                bodyHtml = "<p>Sync 更新后的全新正文</p>",
                bodyPlainText = "Sync 更新后的全新正文",
                coverImageUrl = null,
                publishedAtEpochMillis = clearedArticle.publishedAtEpochMillis,
                effectiveDateEpochMillis = clearedArticle.effectiveDateEpochMillis,
                resetReadingProgress = true,
            ),
        )
        advanceTimeBy(600L)
        runCurrent()
        val syncedArticle = localDataSource.snapshotArticles().single { it.id == ids[0] }
        assertEquals(0, syncedArticle.readingProgressBlockIndex)
        assertEquals(0f, syncedArticle.readingProgressBlockOffset, 0.001f)

        // Switching to Next article flushes any pending debounced progress on the departing article
        reopenedViewModel.onReadingPositionChanged(blockIndex = 1, blockOffsetFraction = 0.8f)
        advanceTimeBy(100L)
        reopenedViewModel.navigateToNext()
        runCurrent()
        val flushedDeparting = localDataSource.snapshotArticles().single { it.id == ids[0] }
        assertEquals(1, flushedDeparting.readingProgressBlockIndex)
        assertEquals(0.8f, flushedDeparting.readingProgressBlockOffset, 0.001f)
        assertEquals(ids[1], reopenedViewModel.uiState.value.article?.id)

        // Scrolling back into the header before 500ms cancels the pending debounced save
        reopenedViewModel.onReadingPositionChanged(blockIndex = 1, blockOffsetFraction = 0.3f)
        advanceTimeBy(250L)
        reopenedViewModel.onCancelPendingReadingProgress()
        advanceTimeBy(500L)
        runCurrent()
        val secondArticle = localDataSource.snapshotArticles().single { it.id == ids[1] }
        assertEquals(0, secondArticle.readingProgressBlockIndex)
        assertEquals(0f, secondArticle.readingProgressBlockOffset, 0.001f)

        reopenedCollector.cancel()
    }
}
