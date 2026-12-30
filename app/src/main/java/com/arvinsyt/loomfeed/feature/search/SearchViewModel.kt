package com.arvinsyt.loomfeed.feature.search

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.cachedIn
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.feed.ArticleSearchTextProcessor
import com.arvinsyt.loomfeed.core.model.ArticleSearchResult
import com.arvinsyt.loomfeed.core.model.SearchScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class SearchUiState(
    val queryInput: String = "",
    val submittedQuery: String = "",
    val hasValidQuery: Boolean = false,
    val activeScope: SearchScope = SearchScope.All,
    val initialScope: SearchScope = SearchScope.All,
    val scopeTitle: String? = null,
) {
    val isDebouncing: Boolean
        get() = queryInput.isNotBlank() && queryInput != submittedQuery

    val isScopedNarrowly: Boolean
        get() = activeScope != SearchScope.All
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val feedRepository: FeedRepository,
    private val initialScope: SearchScope = SearchScope.All,
    private val debounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS,
) : ViewModel() {

    private val queryInputFlow = MutableStateFlow("")
    private val activeScopeFlow = MutableStateFlow(initialScope)

    private val submittedQueryFlow: StateFlow<String> = queryInputFlow
        .debounce { query ->
            if (query.isBlank() || debounceMillis <= 0L) 0L else debounceMillis
        }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = "",
        )

    private val initialScopeTitleFlow: Flow<String?> = when (initialScope) {
        SearchScope.All,
        SearchScope.Starred,
        -> flowOf(null)

        is SearchScope.Folder -> feedRepository.observeFolder(initialScope.folderId)
            .map { it?.name }

        is SearchScope.Feed -> feedRepository.observeFeed(initialScope.feedId)
            .map { it?.displayTitle }
    }

    val uiState: StateFlow<SearchUiState> = combine(
        queryInputFlow,
        submittedQueryFlow,
        activeScopeFlow,
        initialScopeTitleFlow,
    ) { queryInput, submittedQuery, activeScope, initialScopeTitle ->
        val hasValidQuery = ArticleSearchTextProcessor.compileQuery(submittedQuery) != null
        SearchUiState(
            queryInput = queryInput,
            submittedQuery = submittedQuery,
            hasValidQuery = hasValidQuery,
            activeScope = activeScope,
            initialScope = initialScope,
            scopeTitle = initialScopeTitle,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SearchUiState(
            activeScope = initialScope,
            initialScope = initialScope,
        ),
    )

    val results: Flow<PagingData<ArticleSearchResult>> = combine(
        submittedQueryFlow,
        activeScopeFlow,
    ) { query, scope ->
        query to scope
    }
        .distinctUntilChanged()
        .flatMapLatest { (query, scope) ->
            if (ArticleSearchTextProcessor.compileQuery(query) == null) {
                Pager(
                    config = PagingConfig(pageSize = 30, enablePlaceholders = false),
                    pagingSourceFactory = { EmptySearchPagingSource() },
                ).flow
            } else {
                feedRepository.observePagedSearchResults(
                    rawQuery = query,
                    scope = scope,
                )
            }
        }
        .cachedIn(viewModelScope)

    fun onQueryChanged(value: String) {
        queryInputFlow.value = value
    }

    fun clearQuery() {
        queryInputFlow.value = ""
    }

    fun selectScope(scope: SearchScope) {
        if (scope == SearchScope.All || scope == initialScope) {
            activeScopeFlow.value = scope
        }
    }

    fun onResultClick(result: ArticleSearchResult) {
        if (result.article.isRead) return
        viewModelScope.launch {
            feedRepository.setArticleReadStatus(result.article.id, isRead = true)
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MILLIS = 250L
    }
}

private class EmptySearchPagingSource : PagingSource<Int, ArticleSearchResult>() {
    override fun getRefreshKey(state: PagingState<Int, ArticleSearchResult>): Int? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ArticleSearchResult> =
        LoadResult.Page(
            data = emptyList(),
            prevKey = null,
            nextKey = null,
        )
}
