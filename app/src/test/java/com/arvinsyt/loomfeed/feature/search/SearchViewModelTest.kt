package com.arvinsyt.loomfeed.feature.search

import androidx.paging.testing.asSnapshot
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FolderMutationResult
import com.arvinsyt.loomfeed.core.model.SearchScope
import com.arvinsyt.loomfeed.testing.FakeClock
import com.arvinsyt.loomfeed.testing.InMemoryFeedLocalDataSource
import com.arvinsyt.loomfeed.testing.TestAppContainer
import com.arvinsyt.loomfeed.testing.TestDispatcherProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun onQueryChanged_debouncesBy250msAndClearsImmediatelyWhenBlank() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = FakeClock(Instant.ofEpochMilli(10_000L)),
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = local,
        )
        val viewModel = SearchViewModel(feedRepository = container.feedRepository)
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        viewModel.onQueryChanged("安卓")
        runCurrent()
        assertEquals("安卓", viewModel.uiState.value.queryInput)
        assertEquals("", viewModel.uiState.value.submittedQuery)
        assertTrue(viewModel.uiState.value.isDebouncing)

        advanceTimeBy(249L)
        runCurrent()
        assertEquals("", viewModel.uiState.value.submittedQuery)
        assertTrue(viewModel.uiState.value.isDebouncing)

        advanceTimeBy(1L)
        runCurrent()
        assertEquals("安卓", viewModel.uiState.value.submittedQuery)
        assertTrue(viewModel.uiState.value.hasValidQuery)
        assertFalse(viewModel.uiState.value.isDebouncing)

        // Clearing query settles immediately without waiting 250ms
        viewModel.clearQuery()
        runCurrent()
        assertEquals("", viewModel.uiState.value.queryInput)
        assertEquals("", viewModel.uiState.value.submittedQuery)
        assertFalse(viewModel.uiState.value.hasValidQuery)
        assertFalse(viewModel.uiState.value.isDebouncing)

        collector.cancel()
    }

    @Test
    fun contextualScopeAndResultClick_filtersByScopeBroadensToAllHighlightsAuthorAndMarksRead() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val clock = FakeClock(Instant.ofEpochMilli(20_000L))
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = clock,
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = local,
        )
        val repo = container.feedRepository
        val folder = (repo.createFolder("技术") as FolderMutationResult.Success).folder

        val feedInFolder = local.insertFeed(
            Feed(
                canonicalUrl = "https://tech.example.com/rss.xml",
                remoteTitle = "技术周刊",
                folderId = folder.id,
                createdAtEpochMillis = 1_000L,
            ),
        )
        val otherFeed = local.insertFeed(
            Feed(
                canonicalUrl = "https://design.example.com/rss.xml",
                remoteTitle = "设计随笔",
                folderId = null,
                createdAtEpochMillis = 1_000L,
            ),
        )
        val ids = local.insertArticles(
            listOf(
                searchArticle(
                    feedId = feedInFolder,
                    title = "安卓离线检索实现",
                    author = "林墨",
                    body = "探讨FTS5中文检索方案",
                    effectiveDate = 2_000L,
                ),
                searchArticle(
                    feedId = otherFeed,
                    title = "安卓视觉设计原则",
                    author = "苏禾",
                    body = "探讨Material 3纸感设计",
                    effectiveDate = 3_000L,
                ),
            ),
        )

        val viewModel = SearchViewModel(
            feedRepository = repo,
            initialScope = SearchScope.Folder(folder.id),
        )
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        assertEquals("技术", viewModel.uiState.value.scopeTitle)
        assertTrue(viewModel.uiState.value.isScopedNarrowly)

        viewModel.onQueryChanged("林墨")
        advanceTimeBy(250L)
        runCurrent()
        val authorHits = viewModel.results.asSnapshot()
        assertEquals(listOf("安卓离线检索实现"), authorHits.map { it.article.title })
        val authorHl = authorHits.single().authorHighlighted
        assertNotNull(authorHl)
        assertEquals(
            listOf("林墨"),
            authorHl!!.highlights.map { authorHl.text.substring(it.start, it.end) },
        )

        viewModel.onQueryChanged("安卓")
        advanceTimeBy(250L)
        runCurrent()
        val folderHits = viewModel.results.asSnapshot()
        assertEquals(listOf("安卓离线检索实现"), folderHits.map { it.article.title })

        // Broaden to All scope -> returns both articles
        viewModel.selectScope(SearchScope.All)
        runCurrent()
        assertFalse(viewModel.uiState.value.isScopedNarrowly)
        val allHits = viewModel.results.asSnapshot()
        assertEquals(2, allHits.size)

        // Clicking a search result marks it as Read
        viewModel.onResultClick(folderHits.single())
        runCurrent()
        val stored = local.snapshotArticles().single { it.id == ids[0] }
        assertTrue(stored.isRead)
        assertEquals(20_000L, stored.readAtEpochMillis)

        collector.cancel()
    }

    @Test
    fun symbolOnlyQuery_setsHasValidQueryFalseAndReturnsEmptyResults() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val local = InMemoryFeedLocalDataSource()
        val container = TestAppContainer(
            clock = FakeClock(Instant.ofEpochMilli(10_000L)),
            dispatcherProvider = TestDispatcherProvider(dispatcher),
            feedLocalDataSource = local,
        )
        val viewModel = SearchViewModel(feedRepository = container.feedRepository)
        val collector = backgroundScope.launch(dispatcher) { viewModel.uiState.collect {} }
        runCurrent()

        viewModel.onQueryChanged("*** --- \"\"\"")
        advanceTimeBy(250L)
        runCurrent()
        assertFalse(viewModel.uiState.value.hasValidQuery)
        assertFalse(viewModel.uiState.value.isDebouncing)
        assertTrue(viewModel.results.asSnapshot().isEmpty())

        collector.cancel()
    }

    private fun searchArticle(
        feedId: Long,
        title: String,
        body: String,
        effectiveDate: Long,
        author: String? = null,
    ): Article = Article(
        feedId = feedId,
        remoteId = "guid-$title",
        canonicalLink = "https://example.com/$title",
        contentFingerprint = "fp-$title",
        title = title,
        author = author,
        summary = body,
        bodyHtml = "<p>$body</p>",
        bodyPlainText = body,
        fetchedAtEpochMillis = effectiveDate,
        effectiveDateEpochMillis = effectiveDate,
    )
}
