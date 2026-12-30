package com.arvinsyt.loomfeed.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.SearchScope
import com.arvinsyt.loomfeed.di.loomfeedViewModelFactory
import com.arvinsyt.loomfeed.feature.search.SearchScreen
import com.arvinsyt.loomfeed.feature.search.SearchViewModel

@Composable
internal fun SearchRoute(
    initialScope: SearchScope,
    nowEpochMillis: Long,
    onNavigateBack: () -> Unit,
    onOpenArticle: (Long, ReaderQueueSource) -> Unit,
) {
    val searchViewModel: SearchViewModel = viewModel(
        factory = loomfeedViewModelFactory { container ->
            SearchViewModel(
                feedRepository = container.feedRepository,
                initialScope = initialScope,
            )
        },
    )
    val uiState by searchViewModel.uiState.collectAsStateWithLifecycle()
    val results = searchViewModel.results.collectAsLazyPagingItems()

    SearchScreen(
        uiState = uiState,
        results = results,
        nowEpochMillis = nowEpochMillis,
        onQueryChange = searchViewModel::onQueryChanged,
        onClearQuery = searchViewModel::clearQuery,
        onSelectScope = searchViewModel::selectScope,
        onResultClick = { result ->
            searchViewModel.onResultClick(result)
            val activeQuery = uiState.submittedQuery.ifBlank { uiState.queryInput }
            onOpenArticle(
                result.article.id,
                ReaderQueueSource.SearchResults(
                    rawQuery = activeQuery,
                    scope = uiState.activeScope,
                ),
            )
        },
        onNavigateBack = onNavigateBack,
    )
}
