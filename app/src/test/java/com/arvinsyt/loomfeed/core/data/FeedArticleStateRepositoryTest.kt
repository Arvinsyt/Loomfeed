package com.arvinsyt.loomfeed.core.data

import androidx.paging.testing.asSnapshot
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.InMemoryFeedLocalDataSource
import com.arvinsyt.loomfeed.testing.TestAppContainer
import com.arvinsyt.loomfeed.testing.sampleArticle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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
class FeedArticleStateRepositoryTest {

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun setReadAndStarredStatus_updatesAndClearsTimestampsIndependently() = runTest {
        val clock = FakeClock(Instant.ofEpochMilli(10_000L))
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(clock = clock, feedLocalDataSource = localDataSource)
        val repo = container.feedRepository

        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://example.com/feed.xml",
                remoteTitle = "织物周刊",
                createdAtEpochMillis = 1_000L,
            ),
        )
        val articleId = localDataSource.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "文章一",
                    fetchedAt = 5_000L,
                    effectiveDate = 5_000L,
                ),
            ),
        ).single()

        // Mark Read -> sets readAt, does not affect Starred
        assertTrue(repo.setArticleReadStatus(articleId, isRead = true))
        var stored = localDataSource.snapshotArticles().single { it.id == articleId }
        assertTrue(stored.isRead)
        assertEquals(10_000L, stored.readAtEpochMillis)
        assertFalse(stored.isStarred)
        assertNull(stored.starredAtEpochMillis)

        // Mark Starred at later clock -> sets starredAt, preserves readAt
        clock.advanceByMillis(2_500L)
        assertTrue(repo.setArticleStarredStatus(articleId, isStarred = true))
        stored = localDataSource.snapshotArticles().single { it.id == articleId }
        assertTrue(stored.isRead)
        assertEquals(10_000L, stored.readAtEpochMillis)
        assertTrue(stored.isStarred)
        assertEquals(12_500L, stored.starredAtEpochMillis)

        // Mark Unread -> clears readAt, preserves Starred and starredAt
        clock.advanceByMillis(1_000L)
        assertTrue(repo.setArticleReadStatus(articleId, isRead = false))
        stored = localDataSource.snapshotArticles().single { it.id == articleId }
        assertFalse(stored.isRead)
        assertNull(stored.readAtEpochMillis)
        assertTrue(stored.isStarred)
        assertEquals(12_500L, stored.starredAtEpochMillis)

        // Unstar -> clears starredAt, preserves Read Status
        clock.advanceByMillis(1_000L)
        assertTrue(repo.setArticleStarredStatus(articleId, isStarred = false))
        stored = localDataSource.snapshotArticles().single { it.id == articleId }
        assertFalse(stored.isRead)
        assertNull(stored.readAtEpochMillis)
        assertFalse(stored.isStarred)
        assertNull(stored.starredAtEpochMillis)
    }

    @Test
    fun observePagedArticles_retainsSessionReadArticleInPlaceUnderUnreadFilter() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val clock = FakeClock(Instant.ofEpochMilli(20_000L))
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(clock = clock, feedLocalDataSource = localDataSource)
        val repo = container.feedRepository

        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://example.com/feed.xml",
                remoteTitle = "织物周刊",
                createdAtEpochMillis = 1_000L,
            ),
        )
        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "最新未读", fetchedAt = 3_000L, effectiveDate = 3_000L),
                sampleArticle(feedId = feedId, title = "点开后留位", fetchedAt = 2_000L, effectiveDate = 2_000L),
                sampleArticle(feedId = feedId, title = "右滑直接已读", fetchedAt = 1_500L, effectiveDate = 1_500L),
                sampleArticle(feedId = feedId, title = "较早未读", fetchedAt = 1_000L, effectiveDate = 1_000L),
            ),
        )

        val retainedIds = MutableStateFlow(setOf(ids[1]))
        repo.setArticleReadStatus(ids[1], isRead = true)
        repo.setArticleReadStatus(ids[2], isRead = true)

        assertEquals(2, repo.observeUnreadCount().first())

        val unreadItems = repo.observePagedArticles(
            filter = FeedFilter.UNREAD,
            retainedReadArticleIds = retainedIds,
        ).asSnapshot()
        assertEquals(listOf("最新未读", "点开后留位", "较早未读"), unreadItems.map { it.title })
        assertTrue(unreadItems[1].isRead)
        assertEquals("https://example.com/点开后留位", unreadItems[1].canonicalLink)
    }

    @Test
    fun markAllAsRead_respectsAllFolderAndFeedScopesCutoffAndStarredIndependence() = runTest {
        val clock = FakeClock(Instant.ofEpochMilli(50_000L))
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(clock = clock, feedLocalDataSource = localDataSource)
        val repo = container.feedRepository

        val folder1Id = localDataSource.insertFolder(
            Folder(name = "分组一", createdAtEpochMillis = 500L),
        )
        val feedFolder1A = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://a.example.com/rss.xml",
                remoteTitle = "分组一源A",
                folderId = folder1Id,
                createdAtEpochMillis = 1_000L,
            ),
        )
        val feedFolder1B = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://b.example.com/rss.xml",
                remoteTitle = "分组一源B",
                folderId = folder1Id,
                createdAtEpochMillis = 1_000L,
            ),
        )
        val feedUnfiled = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://c.example.com/rss.xml",
                remoteTitle = "未分组源C",
                folderId = null,
                createdAtEpochMillis = 1_000L,
            ),
        )

        val ids = localDataSource.insertArticles(
            listOf(
                // 0: feedA, unread, starred, fetchedAt == cutoff
                sampleArticle(
                    feedId = feedFolder1A,
                    title = "A-截点内已收藏未读",
                    fetchedAt = 10_000L,
                    effectiveDate = 10_000L,
                    isRead = false,
                    isStarred = true,
                    starredAt = 8_000L,
                ),
                // 1: feedA, unread, fetchedAt > cutoff (arrived concurrently after dialog opened)
                sampleArticle(
                    feedId = feedFolder1A,
                    title = "A-截点后新到未读",
                    fetchedAt = 10_001L,
                    effectiveDate = 10_001L,
                    isRead = false,
                ),
                // 2: feedA, already read before cutoff (original readAt must remain intact)
                sampleArticle(
                    feedId = feedFolder1A,
                    title = "A-早已读",
                    fetchedAt = 5_000L,
                    effectiveDate = 5_000L,
                    isRead = true,
                    readAt = 7_777L,
                ),
                // 3: feedB (same folder 10), unread before cutoff
                sampleArticle(
                    feedId = feedFolder1B,
                    title = "B-同分组未读",
                    fetchedAt = 9_000L,
                    effectiveDate = 9_000L,
                    isRead = false,
                ),
                // 4: feedC (unfiled), unread before cutoff
                sampleArticle(
                    feedId = feedUnfiled,
                    title = "C-未分组未读",
                    fetchedAt = 9_000L,
                    effectiveDate = 9_000L,
                    isRead = false,
                ),
            ),
        )

        // 1. Single Feed scope (feedFolder1A) with cutoff = 10_000L
        val feedMarked = repo.markAllAsRead(MarkAllAsReadScope.Feed(feedFolder1A), cutoffEpochMillis = 10_000L)
        assertEquals(1, feedMarked)

        var byId = localDataSource.snapshotArticles().associateBy { it.id }
        assertTrue(byId.getValue(ids[0]).isRead)
        assertEquals(50_000L, byId.getValue(ids[0]).readAtEpochMillis)
        assertTrue("Starred state must not be altered", byId.getValue(ids[0]).isStarred)
        assertEquals(8_000L, byId.getValue(ids[0]).starredAtEpochMillis)
        assertFalse("Post-cutoff article must stay unread", byId.getValue(ids[1]).isRead)
        assertEquals(7_777L, byId.getValue(ids[2]).readAtEpochMillis)
        assertFalse("Other feed in same folder untouched", byId.getValue(ids[3]).isRead)
        assertFalse("Unfiled feed untouched", byId.getValue(ids[4]).isRead)

        // 2. Single Folder scope with cutoff = 10_000L
        clock.advanceByMillis(5_000L)
        val folderMarked = repo.markAllAsRead(MarkAllAsReadScope.Folder(folder1Id), cutoffEpochMillis = 10_000L)
        assertEquals(1, folderMarked)

        byId = localDataSource.snapshotArticles().associateBy { it.id }
        assertTrue(byId.getValue(ids[3]).isRead)
        assertEquals(55_000L, byId.getValue(ids[3]).readAtEpochMillis)
        assertFalse("Post-cutoff article in folder still stays unread", byId.getValue(ids[1]).isRead)
        assertFalse("Unfiled feed outside folder stays unread", byId.getValue(ids[4]).isRead)

        // 3. All scope with cutoff = 10_000L
        clock.advanceByMillis(5_000L)
        val allMarked = repo.markAllAsRead(MarkAllAsReadScope.All, cutoffEpochMillis = 10_000L)
        assertEquals(1, allMarked)

        byId = localDataSource.snapshotArticles().associateBy { it.id }
        assertTrue(byId.getValue(ids[4]).isRead)
        assertEquals(60_000L, byId.getValue(ids[4]).readAtEpochMillis)
        assertFalse("Post-cutoff article stays unread across All scope too", byId.getValue(ids[1]).isRead)
    }

    @Test
    fun observeReaderArticleAndReaderQueue_preserveOrderAndIncludeAnchorArticleWhenMarkedRead() = runTest {
        val clock = FakeClock(Instant.ofEpochMilli(10_000L))
        val localDataSource = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(clock = clock, feedLocalDataSource = localDataSource)
        val repo = container.feedRepository

        val folderId = localDataSource.insertFolder(Folder(name = "阅读", createdAtEpochMillis = 500L))
        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://journal.example.com/feed.xml",
                siteUrl = "https://journal.example.com",
                remoteTitle = "远端刊物",
                customTitle = "纸感月刊",
                folderId = folderId,
                createdAtEpochMillis = 1_000L,
            ),
        )
        val ids = localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "文章一", fetchedAt = 3_000L, effectiveDate = 3_000L, isRead = false),
                sampleArticle(feedId = feedId, title = "文章二", fetchedAt = 2_000L, effectiveDate = 2_000L, isRead = true),
                sampleArticle(feedId = feedId, title = "文章三", fetchedAt = 1_000L, effectiveDate = 1_000L, isRead = false, isStarred = true, starredAt = 8_000L),
            ),
        )

        val detail = repo.observeReaderArticle(ids[0]).first()!!
        assertEquals("纸感月刊", detail.feedDisplayTitle)
        assertEquals("https://journal.example.com", detail.feedSiteUrl)
        assertFalse(detail.isDetached)

        // Even if anchorArticleId (ids[1]) is already marked Read, UNREAD snapshot queue still includes it in order
        val unreadQueue = repo.getReaderQueue(
            source = ReaderQueueSource.AllArticles(FeedFilter.UNREAD),
            anchorArticleId = ids[1],
        )
        assertEquals(listOf(ids[0], ids[1], ids[2]), unreadQueue.map { it.articleId })

        val folderAllQueue = repo.getReaderQueue(
            source = ReaderQueueSource.FolderArticles(folderId, FeedFilter.ALL),
            anchorArticleId = ids[0],
        )
        assertEquals(listOf("文章一", "文章二", "文章三"), folderAllQueue.map { it.title })

        val starredQueue = repo.getReaderQueue(
            source = ReaderQueueSource.StarredArticles,
            anchorArticleId = ids[2],
        )
        assertEquals(listOf(ids[2]), starredQueue.map { it.articleId })
    }
}
