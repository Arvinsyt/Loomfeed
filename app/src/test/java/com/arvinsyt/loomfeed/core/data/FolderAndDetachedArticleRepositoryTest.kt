package com.arvinsyt.loomfeed.core.data

import androidx.paging.testing.asSnapshot
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.FolderMutationResult
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import com.arvinsyt.loomfeed.core.model.UpdateFeedResult
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.FakeNetworkMonitor
import com.arvinsyt.loomfeed.testing.InMemoryFeedLocalDataSource
import com.arvinsyt.loomfeed.testing.TestAppContainer
import com.arvinsyt.loomfeed.testing.TestDispatcherProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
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
import org.junit.Before
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class FolderAndDetachedArticleRepositoryTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        server.shutdown()
    }

    @Test
    fun folderLifecycle_enforcesCaseInsensitiveUniquenessAndMovesFeedsToUnfiledOnDelete() = runTest {
        val clock = FakeClock(Instant.ofEpochMilli(10_000L))
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
            feedLocalDataSource = local,
        )
        val repo = container.feedRepository

        assertEquals(FolderMutationResult.BlankName, repo.createFolder("   "))

        val created = repo.createFolder("  Tech News  ")
        assertTrue("Expected Success, got $created", created is FolderMutationResult.Success)
        val techFolder = (created as FolderMutationResult.Success).folder
        assertEquals("Tech News", techFolder.name)
        assertEquals("tech news", techFolder.normalizedName)

        // Case-insensitive duplicate rejected
        assertEquals(FolderMutationResult.DuplicateName, repo.createFolder("tech news"))
        assertEquals(FolderMutationResult.DuplicateName, repo.createFolder("TECH NEWS"))

        val designFolder = (repo.createFolder("设计") as FolderMutationResult.Success).folder

        // Renaming to another folder's case-insensitive name rejected
        assertEquals(FolderMutationResult.DuplicateName, repo.renameFolder(designFolder.id, "tech news"))
        // Renaming same folder with different casing allowed
        val recased = repo.renameFolder(techFolder.id, "TECH news")
        assertTrue(recased is FolderMutationResult.Success)
        assertEquals("TECH news", (recased as FolderMutationResult.Success).folder.name)

        // Subscribe a feed into that folder
        val feedUrl = server.url("/tech.xml").toString()
        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleRss("Tech Remote", "guid-1", "Article 1")))
        val subResult = repo.subscribeFeed(feedUrl, folderId = techFolder.id)
        assertTrue(subResult is SubscribeResult.Subscribed)
        val feed = (subResult as SubscribeResult.Subscribed).feed
        assertEquals(techFolder.id, feed.folderId)

        // Deleting folder moves feed back to Unfiled without deleting feed or articles
        assertTrue(repo.deleteFolder(techFolder.id))
        assertEquals(listOf("设计"), repo.observeFolders().first().map { it.name })
        val afterDelete = local.getFeedById(feed.id)!!
        assertNull("Feed must move to Unfiled after folder deletion", afterDelete.folderId)
        assertEquals(1, local.snapshotArticles().size)
    }

    @Test
    fun editFeedCustomTitle_takesPrecedenceAndIsNeverOverwrittenBySync() = runTest {
        val clock = FakeClock(Instant.ofEpochMilli(20_000L))
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
            feedLocalDataSource = local,
        )
        val repo = container.feedRepository

        val folder = (repo.createFolder("深度阅读") as FolderMutationResult.Success).folder
        val feedUrl = server.url("/blog.xml").toString()
        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleRss("Original Remote Title", "g1", "Post 1")))
        val feed = (repo.subscribeFeed(feedUrl) as SubscribeResult.Subscribed).feed

        val updatedResult = repo.updateFeed(
            feedId = feed.id,
            customTitle = "  我的定制名称  ",
            folderId = folder.id,
        )
        assertTrue(updatedResult is UpdateFeedResult.Updated)
        val updatedFeed = (updatedResult as UpdateFeedResult.Updated).feed
        assertEquals("我的定制名称", updatedFeed.customTitle)
        assertEquals("我的定制名称", updatedFeed.displayTitle)
        assertEquals(folder.id, updatedFeed.folderId)

        // Remote title changes on subsequent Sync -> remoteTitle updates, customTitle stays intact
        clock.advanceByMillis(5_000L)
        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleRss("New Remote Title v2", "g1", "Post 1")))
        val syncResult = repo.syncFeed(feed.id)
        assertTrue(syncResult is SyncSingleResult.Updated)

        val syncedFeed = local.getFeedById(feed.id)!!
        assertEquals("New Remote Title v2", syncedFeed.remoteTitle)
        assertEquals("我的定制名称", syncedFeed.customTitle)
        assertEquals("我的定制名称", syncedFeed.displayTitle)

        // Clearing customTitle falls back to latest remoteTitle
        val cleared = repo.updateFeed(feedId = feed.id, customTitle = "   ", folderId = null) as UpdateFeedResult.Updated
        assertNull(cleared.feed.customTitle)
        assertEquals("New Remote Title v2", cleared.feed.displayTitle)
        assertNull(cleared.feed.folderId)
    }

    @Test
    fun unsubscribeDetachesStarred_andResubscribeReattachesWithZeroDuplicatesAcrossSync() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val clock = FakeClock(Instant.ofEpochMilli(30_000L))
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler)),
            feedLocalDataSource = local,
        )
        val repo = container.feedRepository

        val feedUrl = server.url("/weekly.xml").toString()
        val rssTwoArticles = """
            <rss version="2.0">
              <channel>
                <title>织物周刊原名</title>
                <link>https://weekly.example.com</link>
                <item>
                  <guid>post-starred</guid>
                  <title>收藏保留文章</title>
                  <link>https://weekly.example.com/posts/starred</link>
                  <description>收藏正文</description>
                </item>
                <item>
                  <guid>post-unstarred</guid>
                  <title>未收藏文章</title>
                  <link>https://weekly.example.com/posts/unstarred</link>
                  <description>未收藏正文</description>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(rssTwoArticles))
        val feed = (repo.subscribeFeed(feedUrl) as SubscribeResult.Subscribed).feed
        repo.updateFeed(feedId = feed.id, customTitle = "织物精选", folderId = null)

        val initialArticles = local.snapshotArticles()
        val starredArticle = initialArticles.single { it.remoteId == "post-starred" }
        clock.advanceByMillis(1_000L)
        repo.setArticleStarredStatus(starredArticle.id, isStarred = true)
        repo.setArticleReadStatus(starredArticle.id, isRead = true)

        // Unsubscribe -> deletes unstarred article, keeps starred as Detached Article with Display Title snapshot
        assertTrue(repo.unsubscribeFeed(feed.id))
        assertEquals(0, repo.observeActiveFeedCount().first())
        val afterUnsubscribe = local.snapshotArticles()
        assertEquals(1, afterUnsubscribe.size)
        val detached = afterUnsubscribe.single()
        assertTrue(detached.isDetached)
        assertNull(detached.feedId)
        assertEquals("织物精选", detached.originFeedTitle)
        assertEquals(feed.canonicalUrl, detached.originCanonicalUrl)
        assertEquals("https://weekly.example.com", detached.originSiteUrl)

        val starredList = repo.observePagedStarredArticles().asSnapshot()
        assertEquals(1, starredList.size)
        assertTrue(starredList.single().isDetached)
        assertEquals("织物精选", starredList.single().feedDisplayTitle)

        // Re-subscribe to same Canonical Feed URL -> re-attaches in same transaction, zero duplicates!
        clock.advanceByMillis(5_000L)
        server.enqueue(MockResponse().setResponseCode(200).setBody(rssTwoArticles))
        val resubResult = repo.subscribeFeed(feedUrl)
        assertTrue("Expected Subscribed, got $resubResult", resubResult is SubscribeResult.Subscribed)
        val newFeed = (resubResult as SubscribeResult.Subscribed).feed
        assertEquals("Only the previously deleted unstarred article should be newly inserted", 1, resubResult.insertedArticleCount)

        val afterResub = local.snapshotArticles()
        assertEquals("Must have exactly 2 articles with zero duplicates", 2, afterResub.size)
        val reattached = afterResub.single { it.id == starredArticle.id }
        assertEquals(newFeed.id, reattached.feedId)
        assertNull(reattached.originFeedTitle)
        assertNull(reattached.originCanonicalUrl)
        assertNull(reattached.originSiteUrl)
        assertTrue("Starred state preserved across re-attach", reattached.isStarred)
        assertTrue("Read state preserved across re-attach", reattached.isRead)

        // Subsequent Sync also produces zero duplicates
        clock.advanceByMillis(5_000L)
        server.enqueue(MockResponse().setResponseCode(200).setBody(rssTwoArticles))
        val syncAfterResub = repo.syncFeed(newFeed.id) as SyncSingleResult.Updated
        assertEquals(0, syncAfterResub.insertedCount)
        assertEquals(2, local.snapshotArticles().size)
    }

    @Test
    fun syncFolder_syncsOnlyFeedsInFolderAndHonorsOfflineGuard() = runTest {
        val clock = FakeClock(Instant.ofEpochMilli(40_000L))
        val local = InMemoryFeedLocalDataSource()
        val networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED)
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
            networkMonitor = networkMonitor,
            feedLocalDataSource = local,
        )
        val repo = container.feedRepository

        val folder = (repo.createFolder("前端") as FolderMutationResult.Success).folder
        val inFolderUrl = server.url("/in-folder.xml").toString()
        val unfiledUrl = server.url("/unfiled.xml").toString()
        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleRss("前端源", "a1", "旧前端文")))
        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleRss("未分组源", "b1", "未分组文")))

        repo.subscribeFeed(inFolderUrl, folderId = folder.id)
        repo.subscribeFeed(unfiledUrl, folderId = null)

        // Offline guard
        networkMonitor.setStatus(NetworkStatus.OFFLINE)
        assertEquals(SyncBatchResult.Offline, repo.syncFolder(folder.id))

        // Online syncFolder only fetches feeds inside the folder
        networkMonitor.setStatus(NetworkStatus.UNMETERED)
        server.enqueue(MockResponse().setResponseCode(200).setBody(sampleRss("前端源", "a2", "新前端文")))
        val batchResult = repo.syncFolder(folder.id) as SyncBatchResult.Completed
        assertEquals(1, batchResult.syncedFeedCount)
        assertEquals(0, batchResult.failedFeedCount)
        assertEquals(1, batchResult.insertedArticleCount)
        assertEquals(2, repo.observeUnreadCount(ArticleListScope.Folder(folder.id)).first())
        assertEquals(3, repo.observeUnreadCount(ArticleListScope.All).first())
    }

    private fun sampleRss(feedTitle: String, guid: String, articleTitle: String): String = """
        <rss version="2.0">
          <channel>
            <title>$feedTitle</title>
            <item>
              <guid>$guid</guid>
              <title>$articleTitle</title>
              <link>https://example.com/$guid</link>
              <description>正文内容 $articleTitle</description>
            </item>
          </channel>
        </rss>
    """.trimIndent()
}
