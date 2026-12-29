package com.arvinsyt.loomfeed.feature.subscriptions

import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.FolderMutationResult
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.FakeNetworkMonitor
import com.arvinsyt.loomfeed.testing.InMemoryFeedLocalDataSource
import com.arvinsyt.loomfeed.testing.TestAppContainer
import com.arvinsyt.loomfeed.testing.TestDispatcherProvider
import com.arvinsyt.loomfeed.testing.sampleArticle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SubscriptionsViewModelTest {

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun folderCreateRenameDuplicateValidationAndDeleteRollback_updatesDirectoryAndMovesFeedsToUnfiled() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val clock = FakeClock(Instant.ofEpochMilli(10_000L))
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = local,
        )
        val viewModel = SubscriptionsViewModel(container.feedRepository)
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        assertFalse(viewModel.uiState.value.hasAnyDirectoryContent)

        // Blank name shows inline error and keeps dialog open
        viewModel.openCreateFolderDialog()
        viewModel.onFolderNameInputChanged("   ")
        viewModel.submitFolderEditor()
        assertEquals(FolderNameValidationError.BLANK, viewModel.uiState.value.folderEditorDialog?.validationError)

        // Valid name creates Folder
        viewModel.onFolderNameInputChanged("Tech")
        viewModel.submitFolderEditor()
        assertNull(viewModel.uiState.value.folderEditorDialog)
        assertEquals(listOf("Tech"), viewModel.uiState.value.folders.map { it.name })
        assertTrue(viewModel.uiState.value.pendingMessage is SubscriptionsSnackbarMessage.FolderCreated)

        // Case-insensitive duplicate rejected inline
        viewModel.openCreateFolderDialog()
        viewModel.onFolderNameInputChanged("  tech ")
        viewModel.submitFolderEditor()
        assertEquals(FolderNameValidationError.DUPLICATE, viewModel.uiState.value.folderEditorDialog?.validationError)
        viewModel.dismissFolderEditorDialog()

        // Rename existing folder
        val techFolder = viewModel.uiState.value.folders.single()
        viewModel.openRenameFolderDialog(techFolder)
        viewModel.onFolderNameInputChanged("技术深读")
        viewModel.submitFolderEditor()
        assertEquals(listOf("技术深读"), viewModel.uiState.value.folders.map { it.name })
        assertTrue(viewModel.uiState.value.pendingMessage is SubscriptionsSnackbarMessage.FolderRenamed)

        // Add a feed with 2 unread articles into the folder
        val feedId = local.insertFeed(
            Feed(
                canonicalUrl = "https://tech.example.com/rss.xml",
                remoteTitle = "技术博客",
                folderId = techFolder.id,
                createdAtEpochMillis = 11_000L,
            ),
        )
        local.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "未读1", fetchedAt = 12_000L, effectiveDate = 12_000L),
                sampleArticle(feedId = feedId, title = "未读2", fetchedAt = 13_000L, effectiveDate = 13_000L),
            ),
        )

        val section = viewModel.uiState.value.folderSections.single()
        assertEquals(2, section.unreadCount)
        assertEquals(1, section.feeds.size)
        assertTrue(viewModel.uiState.value.unfiledFeeds.isEmpty())

        // Delete folder -> moves feed to Unfiled at bottom, retains articles
        viewModel.openDeleteFolderDialog(section)
        assertEquals(1, viewModel.uiState.value.deleteFolderDialog?.feedCount)
        viewModel.confirmDeleteFolder()

        assertTrue(viewModel.uiState.value.folderSections.isEmpty())
        assertEquals(1, viewModel.uiState.value.unfiledFeeds.size)
        assertEquals(2, viewModel.uiState.value.unfiledFeeds.single().unreadCount)
        assertTrue(viewModel.uiState.value.pendingMessage is SubscriptionsSnackbarMessage.FolderDeleted)

        collector.cancel()
    }

    @Test
    fun editFeedCustomTitleFolderAndUnsubscribe_updatesDisplayTitleAndDetachesStarredArticles() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val clock = FakeClock(Instant.ofEpochMilli(20_000L))
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = local,
        )
        val repo = container.feedRepository
        val designFolder = (repo.createFolder("设计") as FolderMutationResult.Success).folder

        val feedId = local.insertFeed(
            Feed(
                canonicalUrl = "https://design.example.com/feed.xml",
                siteUrl = "https://design.example.com",
                remoteTitle = "远端设计源",
                folderId = null,
                createdAtEpochMillis = 20_000L,
            ),
        )
        local.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "未收藏文", fetchedAt = 21_000L, effectiveDate = 21_000L),
                sampleArticle(
                    feedId = feedId,
                    title = "已收藏文",
                    fetchedAt = 22_000L,
                    effectiveDate = 22_000L,
                    isStarred = true,
                    starredAt = 23_000L,
                ),
            ),
        )

        val viewModel = SubscriptionsViewModel(repo)
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        val initialFeed = viewModel.uiState.value.unfiledFeeds.single().feed
        viewModel.openEditFeedSheet(initialFeed)
        viewModel.onEditFeedCustomTitleChanged("我的设计精选")
        viewModel.onEditFeedFolderSelected(designFolder.id)
        viewModel.saveFeedEdits()

        assertNull(viewModel.uiState.value.editFeedSheet)
        assertTrue(viewModel.uiState.value.unfiledFeeds.isEmpty())
        val movedFeed = viewModel.uiState.value.folderSections.single().feeds.single().feed
        assertEquals("我的设计精选", movedFeed.displayTitle)
        assertEquals(designFolder.id, movedFeed.folderId)

        // Unsubscribe via Edit Feed sheet requires confirmation step
        viewModel.openEditFeedSheet(movedFeed)
        viewModel.requestUnsubscribeFeed()
        assertTrue(viewModel.uiState.value.editFeedSheet?.showUnsubscribeConfirm == true)
        viewModel.confirmUnsubscribeFeed()

        assertNull(viewModel.uiState.value.editFeedSheet)
        assertTrue(viewModel.uiState.value.folderSections.single().feeds.isEmpty())
        assertTrue(viewModel.uiState.value.pendingMessage is SubscriptionsSnackbarMessage.FeedUnsubscribed)

        // Verify Detached Article survived with Display Title snapshot while unstarred was deleted
        val remaining = local.snapshotArticles()
        assertEquals(1, remaining.size)
        assertNull(remaining.single().feedId)
        assertEquals("我的设计精选", remaining.single().originFeedTitle)

        collector.cancel()
    }

    @Test
    fun saveFeedEdits_usesSanitizedUnfiledSelectionWhenSelectedFolderWasDeletedConcurrently() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val clock = FakeClock(Instant.ofEpochMilli(30_000L))
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = local,
        )
        val repo = container.feedRepository
        val folder = (repo.createFolder("临时分组") as FolderMutationResult.Success).folder
        val feedId = local.insertFeed(
            Feed(
                canonicalUrl = "https://temp.example.com/rss.xml",
                remoteTitle = "测试源",
                folderId = folder.id,
                createdAtEpochMillis = 30_000L,
            ),
        )

        val viewModel = SubscriptionsViewModel(repo)
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        viewModel.openEditFeedSheet(local.getFeedById(feedId)!!)
        viewModel.onEditFeedCustomTitleChanged("改名后")
        // Delete folder while Edit Feed sheet is open -> UI sanitizes selectedFolderId to null (Unfiled)
        assertTrue(repo.deleteFolder(folder.id))
        assertNull(viewModel.uiState.value.editFeedSheet?.selectedFolderId)

        // Saving succeeds cleanly instead of failing with FolderNotFound
        viewModel.saveFeedEdits()
        assertNull(viewModel.uiState.value.editFeedSheet)
        val updated = local.getFeedById(feedId)!!
        assertEquals("改名后", updated.customTitle)
        assertNull(updated.folderId)

        collector.cancel()
    }

    @Test
    fun failingFeeds_resolvesRedirectCollisionTargetBypassesBackoffOnRetryAndUnsubscribesDuplicate() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val server = MockWebServer()
        server.start()
        try {
            val t0 = Instant.parse("2026-12-29T04:00:00Z")
            val clock = FakeClock(t0)
            val networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED)
            val local = InMemoryFeedLocalDataSource()
            val container = TestAppContainer(
                clock = clock,
                dispatcherProvider = TestDispatcherProvider(dispatcher),
                networkMonitor = networkMonitor,
                feedLocalDataSource = local,
            )

            val targetUrl = server.url("/main/feed.xml").toString()
            val duplicateUrl = server.url("/dup/feed.xml").toString()
            val goneUrl = server.url("/gone/feed.xml").toString()

            val targetId = local.insertFeed(
                Feed(
                    canonicalUrl = targetUrl,
                    remoteTitle = "主目标源",
                    createdAtEpochMillis = t0.toEpochMilli(),
                ),
            )
            val duplicateId = local.insertFeed(
                Feed(
                    canonicalUrl = duplicateUrl,
                    remoteTitle = "重复旧地址源",
                    status = FeedStatus.FAILING,
                    consecutiveFailures = 2,
                    lastErrorCode = FeedErrorCode.REDIRECT_COLLISION,
                    lastErrorSummary = "主目标源",
                    lastErrorDetail = targetUrl,
                    lastSyncedAtEpochMillis = t0.toEpochMilli() + 2_000L,
                    createdAtEpochMillis = t0.toEpochMilli(),
                ),
            )
            val goneId = local.insertFeed(
                Feed(
                    canonicalUrl = goneUrl,
                    remoteTitle = "410冷却源",
                    status = FeedStatus.FAILING,
                    consecutiveFailures = 1,
                    lastErrorCode = FeedErrorCode.HTTP_ERROR,
                    lastErrorSummary = "HTTP 410",
                    lastErrorDetail = "HTTP 410 Gone",
                    backoffUntilEpochMillis = t0.toEpochMilli() + 86_400_000L,
                    lastSyncedAtEpochMillis = t0.toEpochMilli() + 1_000L,
                    createdAtEpochMillis = t0.toEpochMilli(),
                ),
            )
            local.insertArticles(
                listOf(
                    sampleArticle(
                        feedId = duplicateId,
                        title = "重复源里的收藏文",
                        fetchedAt = t0.toEpochMilli(),
                        effectiveDate = t0.toEpochMilli(),
                        isStarred = true,
                        starredAt = t0.toEpochMilli(),
                    ),
                ),
            )

            val viewModel = SubscriptionsViewModel(container.feedRepository)
            val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

            assertEquals(listOf(duplicateId, goneId), viewModel.uiState.value.failingFeeds.map { it.feed.id })
            val collisionItem = viewModel.uiState.value.failingFeeds.first { it.feed.id == duplicateId }
            assertEquals(targetId, collisionItem.collisionTargetFeed?.id)

            // Retry while offline from row (sheet closed) -> emits offline snackbar without mutating Feed Status
            networkMonitor.setStatus(NetworkStatus.OFFLINE)
            viewModel.retryFeed(goneId)
            assertTrue(viewModel.uiState.value.pendingMessage is SubscriptionsSnackbarMessage.FeedRetryOffline)
            viewModel.onMessageShown(viewModel.uiState.value.pendingMessage!!.id)
            assertEquals(FeedStatus.FAILING, local.getFeedById(goneId)!!.status)
            assertEquals(1, local.getFeedById(goneId)!!.consecutiveFailures)

            // Open diagnostics for 410 feed and retry while offline -> shows inline feedback inside sheet instead of hidden snackbar
            viewModel.openFeedDiagnostics(goneId)
            assertEquals(goneId, viewModel.uiState.value.diagnosticsSheet?.feed?.id)
            viewModel.retryFeed(goneId)
            assertEquals(DiagnosticRetryFeedback.OFFLINE, viewModel.uiState.value.diagnosticsSheet?.inlineFeedback)
            assertNull(viewModel.uiState.value.pendingMessage)
            assertEquals(FeedStatus.FAILING, local.getFeedById(goneId)!!.status)
            assertEquals(1, local.getFeedById(goneId)!!.consecutiveFailures)

            // Come back online and manually retry 410 feed -> bypasses 24h backoff, recovers Healthy, closes sheet
            networkMonitor.setStatus(NetworkStatus.UNMETERED)
            server.enqueue(MockResponse().setBody("<rss version=\"2.0\"><channel><title>410冷却源</title></channel></rss>"))
            viewModel.retryFeed(goneId)
            assertEquals(FeedStatus.HEALTHY, local.getFeedById(goneId)!!.status)
            assertEquals(0, local.getFeedById(goneId)!!.consecutiveFailures)
            assertNull(local.getFeedById(goneId)!!.backoffUntilEpochMillis)
            assertNull(viewModel.uiState.value.diagnosticsSheet)
            assertTrue(viewModel.uiState.value.pendingMessage is SubscriptionsSnackbarMessage.FeedRetrySucceeded)
            assertEquals(listOf(duplicateId), viewModel.uiState.value.failingFeeds.map { it.feed.id })

            // External recovery while diagnostics sheet is open automatically dismisses the sheet
            val externalRecoveryId = local.insertFeed(
                Feed(
                    canonicalUrl = server.url("/external/feed.xml").toString(),
                    remoteTitle = "外部恢复源",
                    status = FeedStatus.FAILING,
                    consecutiveFailures = 1,
                    lastErrorCode = FeedErrorCode.HTTP_ERROR,
                    lastErrorSummary = "HTTP 500",
                    createdAtEpochMillis = t0.toEpochMilli(),
                ),
            )
            viewModel.openFeedDiagnostics(externalRecoveryId)
            assertEquals(externalRecoveryId, viewModel.uiState.value.diagnosticsSheet?.feed?.id)
            server.enqueue(MockResponse().setBody("<rss version=\"2.0\"><channel><title>外部恢复源</title></channel></rss>"))
            container.feedRepository.syncFeed(externalRecoveryId)
            assertNull(viewModel.uiState.value.diagnosticsSheet)

            // Open diagnostics for colliding duplicate feed -> confirm unsubscribe removes feed & preserves Starred as Detached
            viewModel.openFeedDiagnostics(duplicateId)
            assertEquals(targetId, viewModel.uiState.value.diagnosticsSheet?.collisionTargetFeed?.id)
            viewModel.requestUnsubscribeDiagnosticFeed()
            assertTrue(viewModel.uiState.value.diagnosticsSheet?.showUnsubscribeConfirm == true)
            viewModel.confirmUnsubscribeDiagnosticFeed()

            assertNull(viewModel.uiState.value.diagnosticsSheet)
            assertTrue(viewModel.uiState.value.failingFeeds.isEmpty())
            assertNull(local.getFeedById(duplicateId))
            assertEquals(targetId, local.getFeedById(targetId)?.id)
            val detached = local.snapshotArticles().single()
            assertNull(detached.feedId)
            assertEquals("重复旧地址源", detached.originFeedTitle)

            collector.cancel()
        } finally {
            server.shutdown()
        }
    }
}
