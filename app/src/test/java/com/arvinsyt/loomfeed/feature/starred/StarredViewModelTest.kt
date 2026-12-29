package com.arvinsyt.loomfeed.feature.starred

import androidx.paging.testing.asSnapshot
import com.arvinsyt.loomfeed.core.model.Feed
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
class StarredViewModelTest {

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun starredList_ordersByStarredAtDescAndProtectsDetachedArticleUnstarWithConfirmation() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val clock = FakeClock(Instant.ofEpochMilli(10_000L))
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = local,
        )
        val repo = container.feedRepository

        val activeFeedId = local.insertFeed(
            Feed(
                canonicalUrl = "https://active.example.com/rss.xml",
                remoteTitle = "活跃源",
                createdAtEpochMillis = 1_000L,
            ),
        )
        val detachedFeedId = local.insertFeed(
            Feed(
                canonicalUrl = "https://gone.example.com/rss.xml",
                remoteTitle = "已退订源",
                customTitle = "退订前展示名",
                createdAtEpochMillis = 1_000L,
            ),
        )

        val ids = local.insertArticles(
            listOf(
                sampleArticle(
                    feedId = activeFeedId,
                    title = "较早收藏的活跃文章",
                    fetchedAt = 5_000L,
                    effectiveDate = 5_000L,
                    isStarred = true,
                    starredAt = 10_000L,
                ),
                sampleArticle(
                    feedId = detachedFeedId,
                    title = "较新收藏的脱钩文章",
                    fetchedAt = 4_000L,
                    effectiveDate = 4_000L,
                    isStarred = true,
                    starredAt = 20_000L,
                ),
            ),
        )
        assertTrue(repo.unsubscribeFeed(detachedFeedId))

        val viewModel = StarredViewModel(repo)
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }

        assertEquals(2, viewModel.uiState.value.starredCount)
        val initialItems = viewModel.articles.asSnapshot()
        assertEquals(listOf("较新收藏的脱钩文章", "较早收藏的活跃文章"), initialItems.map { it.title })
        assertTrue(initialItems[0].isDetached)
        assertEquals("退订前展示名", initialItems[0].feedDisplayTitle)
        assertFalse(initialItems[1].isDetached)

        // 1. Active-feed article unstars immediately without any confirmation dialog
        viewModel.requestToggleStarred(initialItems[1])
        assertNull(viewModel.uiState.value.pendingDetachedUnstarArticle)
        val activeAfter = local.snapshotArticles().single { it.id == ids[0] }
        assertFalse(activeAfter.isStarred)
        assertEquals(1, viewModel.uiState.value.starredCount)

        // 2. Detached Article unstar via swipe opens confirmation dialog without deleting yet
        val detachedItem = viewModel.articles.asSnapshot().single()
        viewModel.requestToggleStarred(detachedItem)
        assertEquals(detachedItem.id, viewModel.uiState.value.pendingDetachedUnstarArticle?.id)
        assertEquals(1, viewModel.uiState.value.starredCount)

        // Dismissing keeps the Detached Article safe
        viewModel.dismissDetachedUnstarDialog()
        assertNull(viewModel.uiState.value.pendingDetachedUnstarArticle)
        assertEquals(1, viewModel.uiState.value.starredCount)

        // 3. Long-press context menu unstar on Detached Article also opens confirmation dialog
        viewModel.onArticleLongPress(detachedItem)
        viewModel.onContextToggleStarred()
        assertNull(viewModel.uiState.value.contextMenuArticle)
        assertEquals(detachedItem.id, viewModel.uiState.value.pendingDetachedUnstarArticle?.id)

        // Confirming permanently deletes the Detached Article
        viewModel.confirmUnstarDetachedArticle()
        assertNull(viewModel.uiState.value.pendingDetachedUnstarArticle)
        assertEquals(0, viewModel.uiState.value.starredCount)
        assertTrue(local.snapshotArticles().none { it.id == ids[1] })
        assertTrue(viewModel.uiState.value.pendingMessage is StarredSnackbarMessage.DetachedArticleRemoved)

        collector.cancel()
    }
}
