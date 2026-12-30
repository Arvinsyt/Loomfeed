package com.arvinsyt.loomfeed.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.feed.ArticleSearchTextProcessor
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleSearchResult
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.SearchScope
import com.arvinsyt.loomfeed.feature.feed.FeedUiState
import com.arvinsyt.loomfeed.feature.search.SearchScreen
import com.arvinsyt.loomfeed.feature.search.SearchUiState
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchScreenUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun feedTopBarSearchIcon_hidesWhenNoFeedsAndNoDetachedArticlesAndShowsWhenDetachedExists() {
        val context = composeRule.activity
        val searchCd = context.getString(R.string.cd_search)
        var activeFeedCount by mutableStateOf(0)
        var detachedArticleCount by mutableStateOf(0)
        var openedSearchScope: SearchScope? = null

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                val emptyPaging = remember { flowOf(PagingData.empty<ArticleListItem>()) }
                    .collectAsLazyPagingItems()
                LoomfeedAppContent(
                    feedUiState = FeedUiState(
                        activeFeedCount = activeFeedCount,
                        detachedArticleCount = detachedArticleCount,
                    ),
                    feedArticles = emptyPaging,
                    nowEpochMillis = 1_767_000_000_000L,
                    callbacks = FeedAppCallbacks(),
                    searchRoute = { scope, _, _ ->
                        openedSearchScope = scope
                    },
                )
            }
        }

        // Neither active Feed nor Detached Article -> Search icon hidden
        composeRule.onNodeWithContentDescription(searchCd).assertDoesNotExist()

        // 1 Detached Article (0 active Feeds) -> Search icon shown and opens SearchScope.All
        composeRule.runOnUiThread {
            detachedArticleCount = 1
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(searchCd).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(searchCd).performClick()
        composeRule.waitForIdle()
        assertEquals(SearchScope.All, openedSearchScope)
    }

    @Test
    fun searchScreen_displaysHighlightedNaturalSnippetAndOpensArticleReader() {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val compiled = ArticleSearchTextProcessor.compileQuery("离线阅读")!!
        val sampleResult = ArticleSearchResult(
            article = ArticleListItem(
                id = 501L,
                feedId = null,
                feedDisplayTitle = "织物周刊",
                feedFaviconUrl = null,
                title = "构建离线阅读体验",
                summary = "摘要",
                coverImageUrl = null,
                effectiveDateEpochMillis = nowMs - 60_000L,
                isRead = false,
                isStarred = true,
            ),
            titleHighlighted = ArticleSearchTextProcessor.highlightText("构建离线阅读体验", compiled.highlightTerms),
            feedTitleHighlighted = ArticleSearchTextProcessor.highlightText("织物周刊", compiled.highlightTerms),
            authorHighlighted = ArticleSearchTextProcessor.highlightText("林墨", compiled.highlightTerms),
            snippetHighlighted = ArticleSearchTextProcessor.buildContextSnippet(
                bodyPlainText = "纯本地单设备离线阅读器支持毫秒级中文检索体验。",
                summary = "摘要",
                terms = compiled.highlightTerms,
            ),
        )
        var openedArticleId: Long? = null
        var openedQueueSource: ReaderQueueSource? = null

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                var query by remember { mutableStateOf("") }
                val activeResults = remember(query) {
                    if (query == "离线阅读") listOf(sampleResult) else emptyList()
                }
                val pagingItems = remember(activeResults) {
                    flowOf(PagingData.from(activeResults))
                }.collectAsLazyPagingItems()

                SearchScreen(
                    uiState = SearchUiState(
                        queryInput = query,
                        submittedQuery = query,
                        hasValidQuery = query.isNotBlank(),
                        activeScope = SearchScope.All,
                        initialScope = SearchScope.All,
                    ),
                    results = pagingItems,
                    nowEpochMillis = nowMs,
                    onQueryChange = { query = it },
                    onClearQuery = { query = "" },
                    onSelectScope = {},
                    onResultClick = { result ->
                        openedArticleId = result.article.id
                        openedQueueSource = ReaderQueueSource.SearchResults(query, SearchScope.All)
                    },
                    onNavigateBack = {},
                )
            }
        }

        // Idle state visible before typing
        composeRule.onNodeWithText(context.getString(R.string.search_idle_subtitle)).assertIsDisplayed()

        // Type Chinese query into search input
        composeRule.onNode(hasSetTextAction()).performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("离线阅读")
        composeRule.waitForIdle()

        // Result title, feed + author metadata, Detached badge, and natural snippet (no pretokenization spaces) displayed
        composeRule.onNodeWithText("构建离线阅读体验").assertIsDisplayed()
        composeRule.onNodeWithText("织物周刊 · 林墨").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.label_detached_feed)).assertIsDisplayed()
        composeRule.onNodeWithText("纯本地单设备离线阅读器支持毫秒级中文检索体验。").assertIsDisplayed()

        // Clicking result opens Reader with SearchResults queue source
        composeRule.onNodeWithText("构建离线阅读体验").performClick()
        composeRule.waitForIdle()
        assertEquals(501L, openedArticleId)
        assertEquals(ReaderQueueSource.SearchResults("离线阅读", SearchScope.All), openedQueueSource)
    }
}
