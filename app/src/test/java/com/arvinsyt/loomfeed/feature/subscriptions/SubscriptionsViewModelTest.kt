package com.arvinsyt.loomfeed.feature.subscriptions

import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FolderMutationResult
import com.arvinsyt.loomfeed.testing.FakeClock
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
}
