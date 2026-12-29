package com.arvinsyt.loomfeed.core.data

import androidx.paging.testing.asSnapshot
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arvinsyt.loomfeed.core.database.LoomfeedDatabase
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomFeedLocalDataSourceTest {

    private lateinit var database: LoomfeedDatabase
    private lateinit var localDataSource: RoomFeedLocalDataSource

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder<LoomfeedDatabase>(context)
            .setDriver(BundledSQLiteDriver())
            .build()
        localDataSource = RoomFeedLocalDataSource(database, pageSize = 2)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun observePagedArticles_ordersByEffectiveDateDescAndFiltersUnreadVsAll() = runTest {
        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://example.com/feed.xml",
                remoteTitle = "远端标题",
                customTitle = "自定义展示名",
                faviconUrl = "https://example.com/favicon.png",
                createdAtEpochMillis = 1_000L,
            ),
        )

        localDataSource.insertArticles(
            listOf(
                sampleArticle(feedId = feedId, title = "最旧未读", effectiveDate = 100L, isRead = false),
                sampleArticle(feedId = feedId, title = "最新已读", effectiveDate = 300L, isRead = true, isStarred = true),
                sampleArticle(feedId = feedId, title = "居中未读", effectiveDate = 200L, isRead = false),
                sampleArticle(feedId = feedId, title = "最新未读", effectiveDate = 400L, isRead = false),
            ),
        )

        assertEquals(1, localDataSource.observeActiveFeedCount().first())
        assertEquals(3, localDataSource.observeUnreadCount().first())
        assertEquals(4, localDataSource.observeTotalCount().first())

        val unreadItems = localDataSource.observePagedArticles(FeedFilter.UNREAD).asSnapshot {
            scrollTo(index = 2)
        }
        assertEquals(listOf("最新未读", "居中未读", "最旧未读"), unreadItems.map { it.title })
        assertTrue(unreadItems.all { !it.isRead && it.feedDisplayTitle == "自定义展示名" })

        val allItems = localDataSource.observePagedArticles(FeedFilter.ALL).asSnapshot {
            scrollTo(index = 3)
        }
        assertEquals(listOf("最新未读", "最新已读", "居中未读", "最旧未读"), allItems.map { it.title })
        assertTrue(allItems[1].isRead)
        assertTrue(allItems[1].isStarred)
    }

    @Test
    fun updateArticleSyncedContent_preservesReadAndStarredStateWhileResettingProgressWhenBodyChanges() = runTest {
        val feedId = localDataSource.insertFeed(
            Feed(
                canonicalUrl = "https://example.com/atom.xml",
                remoteTitle = "技术博客",
                createdAtEpochMillis = 1_000L,
            ),
        )

        val insertedId = localDataSource.insertArticles(
            listOf(
                sampleArticle(
                    feedId = feedId,
                    title = "旧标题",
                    effectiveDate = 500L,
                    isRead = true,
                    isStarred = true,
                    remoteId = "old-guid",
                    canonicalLink = "https://example.com/posts/1",
                    bodyHtml = "<p>旧正文</p>",
                    progressBlockIndex = 4,
                    progressBlockOffset = 0.5f,
                ),
            ),
        ).single()

        localDataSource.updateArticleSyncedContent(
            ArticleSyncedContentUpdate(
                articleId = insertedId,
                remoteId = "new-guid",
                canonicalLink = "https://example.com/posts/1",
                contentFingerprint = "fp-updated",
                title = "新标题",
                author = "林墨",
                summary = "新摘要",
                bodyHtml = "<p>新正文</p>",
                bodyPlainText = "新正文",
                coverImageUrl = "https://example.com/cover.jpg",
                publishedAtEpochMillis = 450L,
                effectiveDateEpochMillis = 450L,
                resetReadingProgress = true,
            ),
        )

        val updatedRow = database.articleDao().getById(insertedId)!!
        assertEquals("new-guid", updatedRow.remoteId)
        assertEquals("新标题", updatedRow.title)
        assertEquals("<p>新正文</p>", updatedRow.bodyHtml)
        assertTrue("Read status must survive sync update", updatedRow.isRead)
        assertEquals(900L, updatedRow.readAt)
        assertTrue("Starred status must survive sync update", updatedRow.isStarred)
        assertEquals(950L, updatedRow.starredAt)
        assertEquals(0, updatedRow.readingProgressBlockIndex)
        assertEquals(0f, updatedRow.readingProgressBlockOffset)
        assertFalse(localDataSource.observeUnreadCount().first() > 0)
    }

    private fun sampleArticle(
        feedId: Long,
        title: String,
        effectiveDate: Long,
        isRead: Boolean,
        isStarred: Boolean = false,
        remoteId: String? = "guid-$title",
        canonicalLink: String? = "https://example.com/$title",
        bodyHtml: String = "<p>$title</p>",
        progressBlockIndex: Int = 0,
        progressBlockOffset: Float = 0f,
    ): Article = Article(
        feedId = feedId,
        remoteId = remoteId,
        canonicalLink = canonicalLink,
        contentFingerprint = "fp-$title",
        title = title,
        summary = "摘要-$title",
        bodyHtml = bodyHtml,
        bodyPlainText = title,
        fetchedAtEpochMillis = effectiveDate + 10L,
        effectiveDateEpochMillis = effectiveDate,
        isRead = isRead,
        readAtEpochMillis = if (isRead) 900L else null,
        isStarred = isStarred,
        starredAtEpochMillis = if (isStarred) 950L else null,
        readingProgressBlockIndex = progressBlockIndex,
        readingProgressBlockOffset = progressBlockOffset,
    )
}
