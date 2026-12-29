package com.arvinsyt.loomfeed.feature.feed

import androidx.paging.PagingData
import androidx.paging.testing.asSnapshot
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.DiscoveredFeedCandidate
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDiscoveryResult
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import com.arvinsyt.loomfeed.core.model.SubscribeBatchResult
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.InMemoryFeedLocalDataSource
import com.arvinsyt.loomfeed.testing.TestAppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class FeedViewModelTest {

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initialState_defaultsToUnreadFilterAndTracksCountsAndFilterSwitching() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val repo = FakeFeedRepository(unreadCount = 5, totalCount = 12, activeFeedCount = 2)
        val viewModel = FeedViewModel(repo, FakeClock(Instant.parse("2026-12-29T04:00:00Z")))

        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        runCurrent()

        assertTrue(viewModel.uiState.value.isInitialLoadComplete)
        assertEquals(FeedFilter.UNREAD, viewModel.uiState.value.selectedFilter)
        assertEquals(5, viewModel.uiState.value.unreadCount)
        assertEquals(12, viewModel.uiState.value.totalCount)
        assertTrue(viewModel.uiState.value.hasActiveFeeds)

        viewModel.selectFilter(FeedFilter.ALL)
        runCurrent()
        assertEquals(FeedFilter.ALL, viewModel.uiState.value.selectedFilter)

        collector.cancel()
    }

    @Test
    fun onManualSync_holdsIndicatorForMinimum400msOnFastOnlineSync() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val repo = FakeFeedRepository(
            activeFeedCount = 1,
            syncAllResult = SyncBatchResult.Completed(syncedFeedCount = 1, failedFeedCount = 0, insertedArticleCount = 0),
        )
        val viewModel = FeedViewModel(repo, FakeClock(Instant.parse("2026-12-29T04:00:00Z")))

        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        runCurrent()

        viewModel.onManualSync()
        runCurrent()
        assertTrue("Indicator should stay visible for at least 400ms", viewModel.uiState.value.isSyncing)

        advanceTimeBy(399L)
        runCurrent()
        assertTrue("Indicator should still be visible at 399ms", viewModel.uiState.value.isSyncing)

        advanceTimeBy(1L)
        runCurrent()
        assertFalse("Indicator should clear at 400ms", viewModel.uiState.value.isSyncing)
        assertNull("Successful sync should stay silent without snackbar", viewModel.uiState.value.pendingMessage)

        collector.cancel()
    }

    @Test
    fun onManualSync_whenOfflineCollapsesIndicatorImmediatelyAndEmitsConsumableSnackbar() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val repo = FakeFeedRepository(
            activeFeedCount = 1,
            syncAllResult = SyncBatchResult.Offline,
        )
        val viewModel = FeedViewModel(repo, FakeClock(Instant.parse("2026-12-29T04:00:00Z")))

        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        runCurrent()

        viewModel.onManualSync()
        runCurrent()

        assertFalse("Offline sync must collapse immediately without 400ms wait", viewModel.uiState.value.isSyncing)
        val message = viewModel.uiState.value.pendingMessage
        assertTrue("Expected OfflineSyncBlocked, got $message", message is FeedSnackbarMessage.OfflineSyncBlocked)

        viewModel.onMessageShown(message!!.id)
        runCurrent()
        assertNull(viewModel.uiState.value.pendingMessage)

        collector.cancel()
    }

    @Test
    fun discoverAndSubscribeSelectedFeeds_supportsValidationMultiSelectAndBatchSnackbar() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)

        val candidateExisting = DiscoveredFeedCandidate(
            canonicalUrl = "https://example.com/existing.xml",
            title = "已订阅源",
            isAlreadySubscribed = true,
            isPreselected = false,
        )
        val candidateMain = DiscoveredFeedCandidate(
            canonicalUrl = "https://example.com/rss.xml",
            title = "织物周刊",
            isAlreadySubscribed = false,
            isPreselected = true,
        )
        val candidateJson = DiscoveredFeedCandidate(
            canonicalUrl = "https://example.com/feed.json",
            title = "织物快讯",
            isAlreadySubscribed = false,
            isPreselected = false,
        )
        val candidateComment = DiscoveredFeedCandidate(
            canonicalUrl = "https://example.com/comments/feed/",
            title = "评论订阅",
            isCommentFeed = true,
            isAlreadySubscribed = false,
            isPreselected = false,
        )

        val feed1 = Feed(id = 1L, canonicalUrl = candidateMain.canonicalUrl, remoteTitle = candidateMain.title, createdAtEpochMillis = 1_000L)
        val feed2 = Feed(id = 2L, canonicalUrl = candidateJson.canonicalUrl, remoteTitle = candidateJson.title, createdAtEpochMillis = 1_000L)
        val repo = FakeFeedRepository(
            discoverResult = FeedDiscoveryResult.Discovered(
                listOf(candidateExisting, candidateMain, candidateJson, candidateComment),
            ),
            batchSubscribeResult = SubscribeBatchResult(
                subscribed = listOf(
                    SubscribeResult.Subscribed(feed1, insertedArticleCount = 4),
                    SubscribeResult.Subscribed(feed2, insertedArticleCount = 6),
                ),
                alreadySubscribed = emptyList(),
                failures = emptyList(),
            ),
        )
        val viewModel = FeedViewModel(repo, FakeClock(Instant.parse("2026-12-29T04:00:00Z")))

        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        runCurrent()

        // Blank input -> validation error
        viewModel.openAddFeedSheet()
        viewModel.discoverFeeds()
        runCurrent()
        assertEquals(FeedErrorCode.INVALID_URL, viewModel.uiState.value.addFeedSheet.errorCode)
        assertTrue(viewModel.uiState.value.addFeedSheet.isOpen)

        // Discover candidates -> main feed preselected, existing & comment unselected
        viewModel.onAddFeedUrlChanged("example.com")
        viewModel.discoverFeeds()
        runCurrent()

        val afterDiscover = viewModel.uiState.value.addFeedSheet
        assertFalse(afterDiscover.isDiscovering)
        assertEquals(4, afterDiscover.discoveredCandidates.size)
        assertEquals(1, afterDiscover.selectedCount)
        assertFalse(afterDiscover.discoveredCandidates[0].isSelected)
        assertTrue(afterDiscover.discoveredCandidates[1].isSelected)
        assertFalse(afterDiscover.discoveredCandidates[2].isSelected)
        assertFalse(afterDiscover.discoveredCandidates[3].isSelected)

        // Already-subscribed candidate cannot be toggled on; second unsubscribed candidate can
        viewModel.toggleDiscoveredCandidate(candidateExisting.canonicalUrl)
        viewModel.toggleDiscoveredCandidate(candidateJson.canonicalUrl)
        runCurrent()
        assertEquals(2, viewModel.uiState.value.addFeedSheet.selectedCount)

        // Multi-subscribe selected candidates
        viewModel.subscribeSelectedFeeds()
        runCurrent()

        assertEquals(
            listOf(candidateMain.canonicalUrl, candidateJson.canonicalUrl),
            repo.lastSubscribedCandidates.map { it.canonicalUrl },
        )
        assertFalse(viewModel.uiState.value.addFeedSheet.isOpen)
        assertEquals("", viewModel.uiState.value.addFeedSheet.urlInput)
        assertTrue(viewModel.uiState.value.addFeedSheet.discoveredCandidates.isEmpty())

        val message = viewModel.uiState.value.pendingMessage
        assertTrue("Expected FeedsSubscribedBatch, got $message", message is FeedSnackbarMessage.FeedsSubscribedBatch)
        val batchMsg = message as FeedSnackbarMessage.FeedsSubscribedBatch
        assertEquals(2, batchMsg.subscribedCount)
        assertEquals(10, batchMsg.insertedCount)
        assertEquals(0, batchMsg.failedCount)

        collector.cancel()
    }

    @Test
    fun discoverFeeds_errorKeepsSheetOpenAndEditingUrlClearsStaleCandidates() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val repo = FakeFeedRepository(
            discoverResult = FeedDiscoveryResult.Failure(FeedErrorCode.NO_FEEDS_FOUND),
        )
        val viewModel = FeedViewModel(repo, FakeClock(Instant.parse("2026-12-29T04:00:00Z")))

        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        runCurrent()

        viewModel.openAddFeedSheet()
        viewModel.onAddFeedUrlChanged("nofeed.example.com")
        viewModel.discoverFeeds()
        runCurrent()

        assertTrue(viewModel.uiState.value.addFeedSheet.isOpen)
        assertEquals(FeedErrorCode.NO_FEEDS_FOUND, viewModel.uiState.value.addFeedSheet.errorCode)

        viewModel.onAddFeedUrlChanged("other.example.com")
        runCurrent()
        assertNull(viewModel.uiState.value.addFeedSheet.errorCode)
        assertTrue(viewModel.uiState.value.addFeedSheet.discoveredCandidates.isEmpty())

        collector.cancel()
    }

    @Test
    fun swipeMarkReadInUnreadView_removesImmediatelyEmitsUndoAndRestoresUnreadOnUndo() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val clock = FakeClock(Instant.ofEpochMilli(10_000L))
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(clock = clock, feedLocalDataSource = localDataSource)

        val feedId = localDataSource.insertFeed(
            Feed(canonicalUrl = "https://example.com/rss.xml", remoteTitle = "织物周刊", createdAtEpochMillis = 1_000L),
        )
        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "文章一", fetchedAt = 2_000L, effectiveDate = 2_000L),
                sampleArticle(feedId = feedId, title = "文章二", fetchedAt = 1_000L, effectiveDate = 1_000L),
            ),
        )

        val viewModel = FeedViewModel(container.feedRepository, clock)
        val collector = backgroundScope.launch { viewModel.uiState.collect {} }

        val initialItems = viewModel.articles.asSnapshot()
        assertEquals(listOf("文章一", "文章二"), initialItems.map { it.title })

        viewModel.onSwipeToggleRead(initialItems.first())
        val afterSwipe = localDataSource.snapshotArticles().single { it.id == ids[0] }
        assertTrue(afterSwipe.isRead)
        assertEquals(10_000L, afterSwipe.readAtEpochMillis)
        assertEquals(1, viewModel.uiState.value.unreadCount)

        val afterSwipeItems = viewModel.articles.asSnapshot()
        assertEquals(listOf("文章二"), afterSwipeItems.map { it.title })

        val message = viewModel.uiState.value.pendingMessage
        assertTrue("Expected MarkedReadWithUndo, got $message", message is FeedSnackbarMessage.MarkedReadWithUndo)
        val undoMsg = message as FeedSnackbarMessage.MarkedReadWithUndo
        assertEquals(ids[0], undoMsg.articleId)

        clock.advanceByMillis(500L)
        viewModel.onUndoMarkAsRead(undoMsg.articleId, undoMsg.id)

        val afterUndo = localDataSource.snapshotArticles().single { it.id == ids[0] }
        assertFalse(afterUndo.isRead)
        assertNull(afterUndo.readAtEpochMillis)
        assertEquals(2, viewModel.uiState.value.unreadCount)
        assertNull(viewModel.uiState.value.pendingMessage)

        val restoredItems = viewModel.articles.asSnapshot()
        assertEquals(listOf("文章一", "文章二"), restoredItems.map { it.title })

        collector.cancel()
    }

    @Test
    fun clickArticleInUnreadView_marksReadAndRetainsInPlaceUntilFilterSwitch() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val clock = FakeClock(Instant.ofEpochMilli(20_000L))
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(clock = clock, feedLocalDataSource = localDataSource)

        val feedId = localDataSource.insertFeed(
            Feed(canonicalUrl = "https://example.com/rss.xml", remoteTitle = "织物周刊", createdAtEpochMillis = 1_000L),
        )
        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "第一篇", fetchedAt = 3_000L, effectiveDate = 3_000L),
                sampleArticle(feedId = feedId, title = "点开这篇", fetchedAt = 2_000L, effectiveDate = 2_000L),
                sampleArticle(feedId = feedId, title = "第三篇", fetchedAt = 1_000L, effectiveDate = 1_000L),
            ),
        )

        val viewModel = FeedViewModel(container.feedRepository, clock)
        val collector = backgroundScope.launch { viewModel.uiState.collect {} }

        val initialItems = viewModel.articles.asSnapshot()
        viewModel.onArticleClick(initialItems[1])

        val clickedStored = localDataSource.snapshotArticles().single { it.id == ids[1] }
        assertTrue(clickedStored.isRead)
        assertEquals(20_000L, clickedStored.readAtEpochMillis)
        assertEquals(2, viewModel.uiState.value.unreadCount)
        assertNull("Opening an article should not emit undo snackbar", viewModel.uiState.value.pendingMessage)

        // Remains in place with Read style in Unread view
        val retainedItems = viewModel.articles.asSnapshot()
        assertEquals(listOf("第一篇", "点开这篇", "第三篇"), retainedItems.map { it.title })
        assertTrue(retainedItems[1].isRead)

        // Switching to ALL and back to UNREAD ends the retention session
        viewModel.selectFilter(FeedFilter.ALL)
        viewModel.selectFilter(FeedFilter.UNREAD)
        val afterSwitchItems = viewModel.articles.asSnapshot()
        assertEquals(listOf("第一篇", "第三篇"), afterSwitchItems.map { it.title })

        collector.cancel()
    }

    @Test
    fun swipeStarAndLongPressMenu_keepReadAndStarredIndependent() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val clock = FakeClock(Instant.ofEpochMilli(30_000L))
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(clock = clock, feedLocalDataSource = localDataSource)

        val feedId = localDataSource.insertFeed(
            Feed(canonicalUrl = "https://example.com/rss.xml", remoteTitle = "织物周刊", createdAtEpochMillis = 1_000L),
        )
        val articleId = localDataSource.insertArticles(
            listOf(sampleArticle(feedId = feedId, title = "独立状态文章", fetchedAt = 1_000L, effectiveDate = 1_000L)),
        ).single()

        val viewModel = FeedViewModel(container.feedRepository, clock)
        val collector = backgroundScope.launch { viewModel.uiState.collect {} }

        val item = viewModel.articles.asSnapshot().single()
        viewModel.onSwipeToggleStarred(item)

        var stored = localDataSource.snapshotArticles().single { it.id == articleId }
        assertTrue(stored.isStarred)
        assertEquals(30_000L, stored.starredAtEpochMillis)
        assertFalse(stored.isRead)
        assertNull(stored.readAtEpochMillis)

        // Open long-press context menu and unstar
        val starredItem = viewModel.articles.asSnapshot().single()
        viewModel.onArticleLongPress(starredItem)
        assertEquals(starredItem, viewModel.uiState.value.contextMenuArticle)

        clock.advanceByMillis(1_000L)
        viewModel.onContextToggleStarred()
        assertNull(viewModel.uiState.value.contextMenuArticle)

        stored = localDataSource.snapshotArticles().single { it.id == articleId }
        assertFalse(stored.isStarred)
        assertNull(stored.starredAtEpochMillis)
        assertFalse(stored.isRead)
        assertNull(stored.readAtEpochMillis)

        // Open long-press menu and mark Read -> emits undo snackbar in Unread view
        val unstarredItem = viewModel.articles.asSnapshot().single()
        viewModel.onArticleLongPress(unstarredItem)
        viewModel.onContextToggleRead()
        assertNull(viewModel.uiState.value.contextMenuArticle)
        assertTrue(viewModel.uiState.value.pendingMessage is FeedSnackbarMessage.MarkedReadWithUndo)

        collector.cancel()
    }

    @Test
    fun markAllAsRead_capturesCutoffBeforeConcurrentSyncAndPreservesStarredAndNewArrivals() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val clock = FakeClock(Instant.ofEpochMilli(40_000L))
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(clock = clock, feedLocalDataSource = localDataSource)

        val feedId = localDataSource.insertFeed(
            Feed(canonicalUrl = "https://example.com/rss.xml", remoteTitle = "织物周刊", createdAtEpochMillis = 1_000L),
        )
        val existingIds = localDataSource.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "旧未读已收藏",
                    fetchedAt = 39_000L,
                    effectiveDate = 39_000L,
                    isStarred = true,
                    starredAt = 35_000L,
                ),
                sampleArticle(
                    feedId = feedId,
                    title = "截点整点未读",
                    fetchedAt = 40_000L,
                    effectiveDate = 40_000L,
                ),
            ),
        )

        val viewModel = FeedViewModel(container.feedRepository, clock)
        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        runCurrent()

        viewModel.openMarkAllAsReadDialog()
        val dialog = viewModel.uiState.value.markAllAsReadDialog
        assertEquals(MarkAllAsReadScope.All, dialog?.scope)
        assertEquals(40_000L, dialog?.cutoffEpochMillis)
        assertEquals(2, dialog?.unreadCountSnapshot)

        // Concurrent sync delivers a new article AFTER dialog opened
        clock.advanceByMillis(500L)
        val concurrentId = localDataSource.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "并发新到未读",
                    fetchedAt = 40_500L,
                    effectiveDate = 40_500L,
                ),
            ),
        ).single()

        clock.advanceByMillis(500L) // clock = 41_000L
        viewModel.confirmMarkAllAsRead()
        assertNull(viewModel.uiState.value.markAllAsReadDialog)

        val byId = localDataSource.snapshotArticles().associateBy { it.id }
        assertTrue(byId.getValue(existingIds[0]).isRead)
        assertEquals(41_000L, byId.getValue(existingIds[0]).readAtEpochMillis)
        assertTrue(byId.getValue(existingIds[0]).isStarred)
        assertEquals(35_000L, byId.getValue(existingIds[0]).starredAtEpochMillis)

        assertTrue(byId.getValue(existingIds[1]).isRead)
        assertEquals(41_000L, byId.getValue(existingIds[1]).readAtEpochMillis)

        assertFalse("Article fetched after cutoff must remain unread", byId.getValue(concurrentId).isRead)
        assertNull(byId.getValue(concurrentId).readAtEpochMillis)
        assertEquals(1, viewModel.uiState.value.unreadCount)

        collector.cancel()
    }

    private fun sampleArticle(
        feedId: Long,
        title: String,
        fetchedAt: Long,
        effectiveDate: Long,
        isRead: Boolean = false,
        readAt: Long? = null,
        isStarred: Boolean = false,
        starredAt: Long? = null,
    ): Article = Article(
        feedId = feedId,
        remoteId = "guid-$title",
        canonicalLink = "https://example.com/$title",
        contentFingerprint = "fp-$title",
        title = title,
        summary = "摘要-$title",
        bodyHtml = "<p>$title</p>",
        bodyPlainText = title,
        fetchedAtEpochMillis = fetchedAt,
        effectiveDateEpochMillis = effectiveDate,
        isRead = isRead,
        readAtEpochMillis = readAt,
        isStarred = isStarred,
        starredAtEpochMillis = starredAt,
    )

    private class FakeFeedRepository(
        unreadCount: Int = 0,
        totalCount: Int = 0,
        activeFeedCount: Int = 0,
        private val syncAllResult: SyncBatchResult = SyncBatchResult.Completed(0, 0, 0),
        private val discoverResult: FeedDiscoveryResult = FeedDiscoveryResult.Failure(FeedErrorCode.NO_FEEDS_FOUND),
        private val batchSubscribeResult: SubscribeBatchResult = SubscribeBatchResult(emptyList(), emptyList(), emptyList()),
        private val subscribeResult: SubscribeResult = SubscribeResult.Failure(FeedErrorCode.INVALID_URL),
    ) : FeedRepository {
        override val inFlightFeedIds: StateFlow<Set<Long>> = MutableStateFlow(emptySet())
        private val unreadFlow = MutableStateFlow(unreadCount)
        private val totalFlow = MutableStateFlow(totalCount)
        private val activeFeedFlow = MutableStateFlow(activeFeedCount)

        var lastSubscribedCandidates: List<DiscoveredFeedCandidate> = emptyList()
            private set

        override fun observePagedArticles(
            filter: FeedFilter,
            retainedReadArticleIds: StateFlow<Set<Long>>,
        ): Flow<PagingData<ArticleListItem>> = emptyFlow()

        override fun observeUnreadCount(): Flow<Int> = unreadFlow

        override fun observeTotalCount(): Flow<Int> = totalFlow

        override fun observeActiveFeedCount(): Flow<Int> = activeFeedFlow

        override suspend fun discoverFeeds(rawInput: String): FeedDiscoveryResult = discoverResult

        override suspend fun subscribeDiscoveredFeeds(
            candidates: List<DiscoveredFeedCandidate>,
        ): SubscribeBatchResult {
            lastSubscribedCandidates = candidates
            return batchSubscribeResult
        }

        override suspend fun subscribeFeed(rawUrl: String): SubscribeResult = subscribeResult

        override suspend fun syncAllFeeds(): SyncBatchResult = syncAllResult

        override suspend fun syncFeed(feedId: Long): SyncSingleResult = SyncSingleResult.NotFound(feedId)

        override suspend fun setArticleReadStatus(articleId: Long, isRead: Boolean): Boolean = true

        override suspend fun setArticleStarredStatus(articleId: Long, isStarred: Boolean): Boolean = true

        override suspend fun markAllAsRead(scope: MarkAllAsReadScope, cutoffEpochMillis: Long): Int = 0
    }
}
