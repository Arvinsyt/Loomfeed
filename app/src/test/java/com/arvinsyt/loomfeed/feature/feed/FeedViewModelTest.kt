package com.arvinsyt.loomfeed.feature.feed

import androidx.paging.PagingData
import androidx.paging.testing.asSnapshot
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.ArticleSearchResult
import com.arvinsyt.loomfeed.core.model.DiscoveredFeedCandidate
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDirectoryItem
import com.arvinsyt.loomfeed.core.model.FeedDiscoveryResult
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.model.FolderMutationResult
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import com.arvinsyt.loomfeed.core.model.ReadRetentionPolicy
import com.arvinsyt.loomfeed.core.model.ReaderArticle
import com.arvinsyt.loomfeed.core.model.ReaderQueueItem
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.ReadingProgress
import com.arvinsyt.loomfeed.core.model.SearchScope
import com.arvinsyt.loomfeed.core.model.SubscribeBatchResult
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import com.arvinsyt.loomfeed.core.model.UpdateFeedResult
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.InMemoryFeedLocalDataSource
import com.arvinsyt.loomfeed.testing.TestAppContainer
import com.arvinsyt.loomfeed.testing.sampleArticle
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

        viewModel.toggleArticleReadStatus(initialItems.first())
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
        viewModel.toggleArticleStarredStatus(item)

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

    @Test
    fun scopedFeedViewModel_filtersFolderAndFeedArticlesAndMarksOnlyScopeAsRead() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val clock = FakeClock(Instant.ofEpochMilli(50_000L))
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = com.arvinsyt.loomfeed.testing.TestDispatcherProvider(dispatcher),
            feedLocalDataSource = local,
        )
        val repo = container.feedRepository
        val folder = (repo.createFolder("技术") as FolderMutationResult.Success).folder

        val feedInFolder = local.insertFeed(
            Feed(
                canonicalUrl = "https://tech.example.com/feed.xml",
                remoteTitle = "技术源原名",
                customTitle = "我的技术源",
                folderId = folder.id,
                createdAtEpochMillis = 1_000L,
            ),
        )
        val unfiledFeed = local.insertFeed(
            Feed(
                canonicalUrl = "https://other.example.com/feed.xml",
                remoteTitle = "未分组源",
                folderId = null,
                createdAtEpochMillis = 1_000L,
            ),
        )
        local.insertArticles(
            listOf(
                sampleArticle(feedId = feedInFolder, title = "技术文章", fetchedAt = 10_000L, effectiveDate = 10_000L),
                sampleArticle(feedId = unfiledFeed, title = "未分组文章", fetchedAt = 10_000L, effectiveDate = 10_000L),
            ),
        )

        val folderVm = FeedViewModel(repo, clock, scope = ArticleListScope.Folder(folder.id))
        val feedVm = FeedViewModel(repo, clock, scope = ArticleListScope.Feed(feedInFolder))
        val c1 = backgroundScope.launch(dispatcher) { folderVm.uiState.collect {} }
        val c2 = backgroundScope.launch(dispatcher) { feedVm.uiState.collect {} }
        runCurrent()

        assertEquals("技术", folderVm.uiState.value.scopeTitle)
        assertEquals(1, folderVm.uiState.value.unreadCount)
        assertEquals(listOf("技术文章"), folderVm.articles.asSnapshot().map { it.title })

        assertEquals("我的技术源", feedVm.uiState.value.scopeTitle)
        assertEquals(1, feedVm.uiState.value.unreadCount)
        assertEquals(listOf("技术文章"), feedVm.articles.asSnapshot().map { it.title })

        // Mark all as read in Folder scope leaves unfiled article unread
        folderVm.openMarkAllAsReadDialog()
        assertEquals(MarkAllAsReadScope.Folder(folder.id), folderVm.uiState.value.markAllAsReadDialog?.scope)
        folderVm.confirmMarkAllAsRead()

        assertEquals(0, folderVm.uiState.value.unreadCount)
        val unfiledStored = local.snapshotArticles().single { it.feedId == unfiledFeed }
        assertFalse("Unfiled article must remain unread after Folder Mark All as Read", unfiledStored.isRead)

        c1.cancel()
        c2.cancel()
    }

    @Test
    fun addFeedSheet_passesSelectedFolderIdToSubscribeDiscoveredFeeds() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val folder = Folder(id = 42L, name = "精选", createdAtEpochMillis = 1_000L)
        val candidate = DiscoveredFeedCandidate(
            canonicalUrl = "https://example.com/rss.xml",
            title = "精选源",
            isPreselected = true,
        )
        val feed = Feed(
            id = 1L,
            canonicalUrl = candidate.canonicalUrl,
            remoteTitle = candidate.title,
            folderId = folder.id,
            createdAtEpochMillis = 1_000L,
        )
        val repo = FakeFeedRepository(
            folders = listOf(folder),
            discoverResult = FeedDiscoveryResult.Discovered(listOf(candidate)),
            batchSubscribeResult = SubscribeBatchResult(
                subscribed = listOf(SubscribeResult.Subscribed(feed, insertedArticleCount = 2)),
                alreadySubscribed = emptyList(),
                failures = emptyList(),
            ),
        )
        val viewModel = FeedViewModel(repo, FakeClock(Instant.parse("2026-12-29T04:00:00Z")))
        val collector = backgroundScope.launch { viewModel.uiState.collect {} }
        runCurrent()

        viewModel.openAddFeedSheet()
        viewModel.onAddFeedUrlChanged("example.com")
        viewModel.discoverFeeds()
        runCurrent()

        viewModel.onAddFeedFolderSelected(folder.id)
        runCurrent()
        assertEquals(folder.id, viewModel.uiState.value.addFeedSheet.selectedFolderId)

        viewModel.subscribeSelectedFeeds()
        runCurrent()
        assertEquals(folder.id, repo.lastSubscribedFolderId)

        collector.cancel()
    }

    @Test
    fun onManualSync_emitsPartialFailureSnackbarForRealFailuresAndStaysSilentWhenOnlyCooledDown() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val clock = FakeClock(Instant.parse("2026-12-29T04:00:00Z"))

        // Case 1: 1 real failure + 2 skipped backoff feeds -> snackbar reports 1 failure only
        val partialRepo = FakeFeedRepository(
            activeFeedCount = 3,
            syncAllResult = SyncBatchResult.Completed(
                syncedFeedCount = 0,
                failedFeedCount = 1,
                insertedArticleCount = 0,
                skippedBackoffFeedCount = 2,
            ),
        )
        val partialVm = FeedViewModel(partialRepo, clock)
        val c1 = backgroundScope.launch(dispatcher) { partialVm.uiState.collect {} }
        runCurrent()

        partialVm.onManualSync()
        advanceTimeBy(FeedViewModel.MIN_SYNC_INDICATOR_MILLIS)
        runCurrent()

        val msg = partialVm.uiState.value.pendingMessage
        assertTrue("Expected SyncPartialFailure, got $msg", msg is FeedSnackbarMessage.SyncPartialFailure)
        assertEquals(1, (msg as FeedSnackbarMessage.SyncPartialFailure).failedCount)
        c1.cancel()

        // Case 2: 0 real failures + 2 skipped backoff feeds -> silent completion, no snackbar
        val cooledOnlyRepo = FakeFeedRepository(
            activeFeedCount = 2,
            syncAllResult = SyncBatchResult.Completed(
                syncedFeedCount = 0,
                failedFeedCount = 0,
                insertedArticleCount = 0,
                skippedBackoffFeedCount = 2,
            ),
        )
        val silentVm = FeedViewModel(cooledOnlyRepo, clock)
        val c2 = backgroundScope.launch(dispatcher) { silentVm.uiState.collect {} }
        runCurrent()

        silentVm.onManualSync()
        advanceTimeBy(FeedViewModel.MIN_SYNC_INDICATOR_MILLIS)
        runCurrent()

        assertNull("Cooled-down feeds must not trigger partial failure snackbar", silentVm.uiState.value.pendingMessage)
        c2.cancel()
    }

    @Test
    fun canSearch_hidesOnlyWhenNeitherActiveFeedsNorDetachedArticlesExist() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val clock = FakeClock(Instant.parse("2026-12-29T04:00:00Z"))

        val emptyVm = FeedViewModel(FakeFeedRepository(activeFeedCount = 0, detachedArticleCount = 0), clock)
        val c1 = backgroundScope.launch(dispatcher) { emptyVm.uiState.collect {} }
        runCurrent()
        assertFalse(emptyVm.uiState.value.canSearch)
        c1.cancel()

        val detachedOnlyVm = FeedViewModel(FakeFeedRepository(activeFeedCount = 0, detachedArticleCount = 1), clock)
        val c2 = backgroundScope.launch(dispatcher) { detachedOnlyVm.uiState.collect {} }
        runCurrent()
        assertFalse(detachedOnlyVm.uiState.value.hasActiveFeeds)
        assertTrue(detachedOnlyVm.uiState.value.canSearch)
        c2.cancel()

        val activeOnlyVm = FeedViewModel(FakeFeedRepository(activeFeedCount = 1, detachedArticleCount = 0), clock)
        val c3 = backgroundScope.launch(dispatcher) { activeOnlyVm.uiState.collect {} }
        runCurrent()
        assertTrue(activeOnlyVm.uiState.value.canSearch)
        c3.cancel()
    }

    private class FakeFeedRepository(
        unreadCount: Int = 0,
        totalCount: Int = 0,
        activeFeedCount: Int = 0,
        detachedArticleCount: Int = 0,
        folders: List<Folder> = emptyList(),
        private val syncAllResult: SyncBatchResult = SyncBatchResult.Completed(0, 0, 0),
        private val discoverResult: FeedDiscoveryResult = FeedDiscoveryResult.Failure(FeedErrorCode.NO_FEEDS_FOUND),
        private val batchSubscribeResult: SubscribeBatchResult = SubscribeBatchResult(emptyList(), emptyList(), emptyList()),
        private val subscribeResult: SubscribeResult = SubscribeResult.Failure(FeedErrorCode.INVALID_URL),
    ) : FeedRepository {
        override val inFlightFeedIds: StateFlow<Set<Long>> = MutableStateFlow(emptySet())
        private val unreadFlow = MutableStateFlow(unreadCount)
        private val totalFlow = MutableStateFlow(totalCount)
        private val activeFeedFlow = MutableStateFlow(activeFeedCount)
        private val detachedArticleFlow = MutableStateFlow(detachedArticleCount)
        private val foldersFlow = MutableStateFlow(folders)

        var lastSubscribedCandidates: List<DiscoveredFeedCandidate> = emptyList()
            private set

        var lastSubscribedFolderId: Long? = null
            private set

        override fun observeFolders(): Flow<List<Folder>> = foldersFlow

        override fun observeFolder(folderId: Long): Flow<Folder?> = MutableStateFlow(null)

        override fun observeFeed(feedId: Long): Flow<Feed?> = MutableStateFlow(null)

        override fun observeFeedsWithUnreadCounts(): Flow<List<FeedDirectoryItem>> = MutableStateFlow(emptyList())

        override fun observePagedArticles(
            scope: ArticleListScope,
            filter: FeedFilter,
            retainedReadArticleIds: StateFlow<Set<Long>>,
        ): Flow<PagingData<ArticleListItem>> = emptyFlow()

        override fun observePagedStarredArticles(): Flow<PagingData<ArticleListItem>> = emptyFlow()

        override fun observePagedSearchResults(
            rawQuery: String,
            scope: SearchScope,
        ): Flow<PagingData<ArticleSearchResult>> = emptyFlow()

        override fun observeReaderArticle(articleId: Long): Flow<ReaderArticle?> = MutableStateFlow(null)

        override suspend fun getReaderQueue(
            source: ReaderQueueSource,
            anchorArticleId: Long,
        ): List<ReaderQueueItem> = emptyList()

        override fun observeUnreadCount(scope: ArticleListScope): Flow<Int> = unreadFlow

        override fun observeTotalCount(scope: ArticleListScope): Flow<Int> = totalFlow

        override fun observeStarredCount(): Flow<Int> = MutableStateFlow(0)

        override fun observeDetachedArticleCount(): Flow<Int> = detachedArticleFlow

        override fun observeActiveFeedCount(): Flow<Int> = activeFeedFlow

        override suspend fun createFolder(name: String): FolderMutationResult = FolderMutationResult.BlankName

        override suspend fun renameFolder(folderId: Long, newName: String): FolderMutationResult = FolderMutationResult.NotFound

        override suspend fun deleteFolder(folderId: Long): Boolean = false

        override suspend fun updateFeed(
            feedId: Long,
            customTitle: String?,
            folderId: Long?,
        ): UpdateFeedResult = UpdateFeedResult.NotFound

        override suspend fun unsubscribeFeed(feedId: Long): Boolean = false

        override suspend fun discoverFeeds(rawInput: String): FeedDiscoveryResult = discoverResult

        override suspend fun subscribeDiscoveredFeeds(
            candidates: List<DiscoveredFeedCandidate>,
            folderId: Long?,
        ): SubscribeBatchResult {
            lastSubscribedCandidates = candidates
            lastSubscribedFolderId = folderId
            return batchSubscribeResult
        }

        override suspend fun subscribeFeed(rawUrl: String, folderId: Long?): SubscribeResult = subscribeResult

        override suspend fun syncAllFeeds(): SyncBatchResult = syncAllResult

        override suspend fun syncFolder(folderId: Long): SyncBatchResult = syncAllResult

        override suspend fun syncFeed(feedId: Long): SyncSingleResult = SyncSingleResult.NotFound(feedId)

        override suspend fun syncScope(scope: ArticleListScope): SyncBatchResult = syncAllResult

        override suspend fun setArticleReadStatus(articleId: Long, isRead: Boolean): Boolean = true

        override suspend fun setArticleStarredStatus(articleId: Long, isStarred: Boolean): Boolean = true

        override suspend fun updateArticleReadingProgress(articleId: Long, progress: ReadingProgress): Boolean = true

        override suspend fun deleteDetachedArticle(articleId: Long): Boolean = true

        override suspend fun markAllAsRead(scope: MarkAllAsReadScope, cutoffEpochMillis: Long): Int = 0

        override suspend fun runReadArticleRetentionCleanup(policy: ReadRetentionPolicy): Int = 0
    }
}
