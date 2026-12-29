package com.arvinsyt.loomfeed.feature.feed

import androidx.paging.PagingData
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.DiscoveredFeedCandidate
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDiscoveryResult
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.SubscribeBatchResult
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import com.arvinsyt.loomfeed.testing.FakeClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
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
            isPreflighted = true,
        )
        val candidateMain = DiscoveredFeedCandidate(
            canonicalUrl = "https://example.com/rss.xml",
            title = "织物周刊",
            isAlreadySubscribed = false,
            isPreselected = true,
            isPreflighted = true,
        )
        val candidateJson = DiscoveredFeedCandidate(
            canonicalUrl = "https://example.com/feed.json",
            title = "织物快讯",
            isAlreadySubscribed = false,
            isPreselected = false,
            isPreflighted = true,
        )
        val candidateComment = DiscoveredFeedCandidate(
            canonicalUrl = "https://example.com/comments/feed/",
            title = "评论订阅",
            isCommentFeed = true,
            isAlreadySubscribed = false,
            isPreselected = false,
            isPreflighted = false,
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

        override fun observePagedArticles(filter: FeedFilter): Flow<PagingData<ArticleListItem>> = emptyFlow()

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
    }
}
