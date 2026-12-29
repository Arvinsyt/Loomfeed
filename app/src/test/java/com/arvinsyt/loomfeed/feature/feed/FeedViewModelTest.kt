package com.arvinsyt.loomfeed.feature.feed

import androidx.paging.PagingData
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedFilter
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
import org.junit.Assert.assertNotNull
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
    fun onPullToRefresh_holdsIndicatorForMinimum400msOnFastOnlineSync() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val repo = FakeFeedRepository(
            activeFeedCount = 1,
            syncAllResult = SyncBatchResult.Completed(syncedFeedCount = 1, failedFeedCount = 0, insertedArticleCount = 0),
        )
        val viewModel = FeedViewModel(repo, FakeClock(Instant.parse("2026-12-29T04:00:00Z")))

        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        runCurrent()

        viewModel.onPullToRefresh()
        runCurrent()
        assertTrue("Indicator should stay visible for at least 400ms", viewModel.uiState.value.isRefreshing)

        advanceTimeBy(399L)
        runCurrent()
        assertTrue("Indicator should still be visible at 399ms", viewModel.uiState.value.isRefreshing)

        advanceTimeBy(1L)
        runCurrent()
        assertFalse("Indicator should clear at 400ms", viewModel.uiState.value.isRefreshing)
        assertNull("Successful sync should stay silent without snackbar", viewModel.uiState.value.pendingMessage)

        collector.cancel()
    }

    @Test
    fun onPullToRefresh_whenOfflineCollapsesIndicatorImmediatelyAndEmitsConsumableSnackbar() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val repo = FakeFeedRepository(
            activeFeedCount = 1,
            syncAllResult = SyncBatchResult.Offline,
        )
        val viewModel = FeedViewModel(repo, FakeClock(Instant.parse("2026-12-29T04:00:00Z")))

        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        runCurrent()

        viewModel.onPullToRefresh()
        runCurrent()

        assertFalse("Offline refresh must collapse immediately without 400ms wait", viewModel.uiState.value.isRefreshing)
        val message = viewModel.uiState.value.pendingMessage
        assertNotNull(message)
        assertEquals(FeedSnackbarKind.OFFLINE_SYNC_BLOCKED, message!!.kind)

        viewModel.onMessageShown(message.id)
        runCurrent()
        assertNull(viewModel.uiState.value.pendingMessage)

        collector.cancel()
    }

    @Test
    fun submitAddFeed_handlesValidationErrorAndSuccessfulSubscribe() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val subscribedFeed = Feed(
            id = 1L,
            canonicalUrl = "https://example.com/rss.xml",
            remoteTitle = "织物周刊",
            createdAtEpochMillis = 1_000L,
        )
        val repo = FakeFeedRepository(
            subscribeResult = SubscribeResult.Subscribed(subscribedFeed, insertedArticleCount = 4),
        )
        val viewModel = FeedViewModel(repo, FakeClock(Instant.parse("2026-12-29T04:00:00Z")))

        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        runCurrent()

        viewModel.openAddFeedSheet()
        viewModel.submitAddFeed()
        runCurrent()
        assertEquals(FeedErrorCode.INVALID_URL, viewModel.uiState.value.addFeedError)
        assertTrue(viewModel.uiState.value.isAddFeedSheetOpen)

        viewModel.onAddFeedUrlChanged("https://example.com/rss.xml")
        viewModel.submitAddFeed()
        runCurrent()

        assertFalse(viewModel.uiState.value.isAddFeedSheetOpen)
        assertEquals("", viewModel.uiState.value.addFeedUrlInput)
        assertNull(viewModel.uiState.value.addFeedError)
        val message = viewModel.uiState.value.pendingMessage
        assertNotNull(message)
        assertEquals(FeedSnackbarKind.FEED_SUBSCRIBED, message!!.kind)
        assertEquals("织物周刊", message.feedTitle)
        assertEquals(4, message.insertedCount)

        collector.cancel()
    }

    private class FakeFeedRepository(
        unreadCount: Int = 0,
        totalCount: Int = 0,
        activeFeedCount: Int = 0,
        private val syncAllResult: SyncBatchResult = SyncBatchResult.Completed(0, 0, 0),
        private val subscribeResult: SubscribeResult = SubscribeResult.Failure(FeedErrorCode.INVALID_URL),
    ) : FeedRepository {
        override val inFlightFeedIds: StateFlow<Set<Long>> = MutableStateFlow(emptySet())
        private val unreadFlow = MutableStateFlow(unreadCount)
        private val totalFlow = MutableStateFlow(totalCount)
        private val activeFeedFlow = MutableStateFlow(activeFeedCount)

        override fun observePagedArticles(filter: FeedFilter): Flow<PagingData<ArticleListItem>> = emptyFlow()

        override fun observeUnreadCount(): Flow<Int> = unreadFlow

        override fun observeTotalCount(): Flow<Int> = totalFlow

        override fun observeActiveFeedCount(): Flow<Int> = activeFeedFlow

        override suspend fun subscribeFeed(rawUrl: String): SubscribeResult = subscribeResult

        override suspend fun syncAllFeeds(): SyncBatchResult = syncAllResult

        override suspend fun syncFeed(feedId: Long): SyncSingleResult = SyncSingleResult.NotFound(feedId)
    }
}
