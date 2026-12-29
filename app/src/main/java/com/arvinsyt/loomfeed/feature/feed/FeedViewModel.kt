package com.arvinsyt.loomfeed.feature.feed

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.SubscribeResult
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class FeedSnackbarKind {
    OFFLINE_SYNC_BLOCKED,
    SYNC_PARTIAL_FAILURE,
    FEED_SUBSCRIBED,
    FEED_ALREADY_SUBSCRIBED,
    IMPORT_OPML_COMING_SOON,
}

@Immutable
data class FeedSnackbarMessage(
    val id: Long,
    val kind: FeedSnackbarKind,
    val failedCount: Int = 0,
    val feedTitle: String? = null,
    val insertedCount: Int = 0,
)

@Immutable
data class FeedUiState(
    val selectedFilter: FeedFilter = FeedFilter.UNREAD,
    val unreadCount: Int = 0,
    val totalCount: Int = 0,
    val activeFeedCount: Int = 0,
    val isRefreshing: Boolean = false,
    val isAddFeedSheetOpen: Boolean = false,
    val addFeedUrlInput: String = "",
    val isSubmittingFeed: Boolean = false,
    val addFeedError: FeedErrorCode? = null,
    val addFeedErrorDetail: String? = null,
    val pendingMessage: FeedSnackbarMessage? = null,
) {
    val hasActiveFeeds: Boolean
        get() = activeFeedCount > 0
}

private data class LocalFeedState(
    val selectedFilter: FeedFilter = FeedFilter.UNREAD,
    val isRefreshing: Boolean = false,
    val isAddFeedSheetOpen: Boolean = false,
    val addFeedUrlInput: String = "",
    val isSubmittingFeed: Boolean = false,
    val addFeedError: FeedErrorCode? = null,
    val addFeedErrorDetail: String? = null,
    val pendingMessage: FeedSnackbarMessage? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class FeedViewModel(
    private val feedRepository: FeedRepository,
    private val clock: Clock,
) : ViewModel() {

    private var nextMessageId = 0L
    private val selectedFilterFlow = MutableStateFlow(FeedFilter.UNREAD)
    private val localState = MutableStateFlow(LocalFeedState())

    val articles: Flow<PagingData<ArticleListItem>> = selectedFilterFlow
        .flatMapLatest { filter -> feedRepository.observePagedArticles(filter) }
        .cachedIn(viewModelScope)

    val uiState: StateFlow<FeedUiState> = combine(
        localState,
        feedRepository.observeUnreadCount(),
        feedRepository.observeTotalCount(),
        feedRepository.observeActiveFeedCount(),
    ) { local, unreadCount, totalCount, activeFeedCount ->
        FeedUiState(
            selectedFilter = local.selectedFilter,
            unreadCount = unreadCount,
            totalCount = totalCount,
            activeFeedCount = activeFeedCount,
            isRefreshing = local.isRefreshing,
            isAddFeedSheetOpen = local.isAddFeedSheetOpen,
            addFeedUrlInput = local.addFeedUrlInput,
            isSubmittingFeed = local.isSubmittingFeed,
            addFeedError = local.addFeedError,
            addFeedErrorDetail = local.addFeedErrorDetail,
            pendingMessage = local.pendingMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = FeedUiState(),
    )

    fun selectFilter(filter: FeedFilter) {
        selectedFilterFlow.value = filter
        localState.update { it.copy(selectedFilter = filter) }
    }

    fun onPullToRefresh() {
        if (localState.value.isRefreshing) return
        viewModelScope.launch {
            localState.update { it.copy(isRefreshing = true) }
            val startedAtMs = clock.now().toEpochMilli()

            when (val result = feedRepository.syncAllFeeds()) {
                SyncBatchResult.Offline -> {
                    localState.update {
                        it.copy(
                            isRefreshing = false,
                            pendingMessage = nextMessage(FeedSnackbarKind.OFFLINE_SYNC_BLOCKED),
                        )
                    }
                }

                is SyncBatchResult.Completed -> {
                    val elapsedMs = (clock.now().toEpochMilli() - startedAtMs).coerceAtLeast(0L)
                    val remainingMs = MIN_REFRESH_INDICATOR_MILLIS - elapsedMs
                    if (remainingMs > 0L) {
                        delay(remainingMs)
                    }
                    localState.update { current ->
                        current.copy(
                            isRefreshing = false,
                            pendingMessage = if (result.failedFeedCount > 0) {
                                nextMessage(
                                    kind = FeedSnackbarKind.SYNC_PARTIAL_FAILURE,
                                    failedCount = result.failedFeedCount,
                                )
                            } else {
                                current.pendingMessage
                            },
                        )
                    }
                }
            }
        }
    }

    fun openAddFeedSheet() {
        localState.update {
            it.copy(
                isAddFeedSheetOpen = true,
                addFeedError = null,
                addFeedErrorDetail = null,
            )
        }
    }

    fun dismissAddFeedSheet() {
        if (localState.value.isSubmittingFeed) return
        localState.update {
            it.copy(
                isAddFeedSheetOpen = false,
                addFeedError = null,
                addFeedErrorDetail = null,
            )
        }
    }

    fun onAddFeedUrlChanged(value: String) {
        localState.update {
            it.copy(
                addFeedUrlInput = value,
                addFeedError = null,
                addFeedErrorDetail = null,
            )
        }
    }

    fun submitAddFeed() {
        val snapshot = localState.value
        if (snapshot.isSubmittingFeed) return

        val rawUrl = snapshot.addFeedUrlInput.trim()
        if (rawUrl.isEmpty()) {
            localState.update { it.copy(addFeedError = FeedErrorCode.INVALID_URL, addFeedErrorDetail = null) }
            return
        }

        viewModelScope.launch {
            localState.update {
                it.copy(
                    isSubmittingFeed = true,
                    addFeedError = null,
                    addFeedErrorDetail = null,
                )
            }

            when (val result = feedRepository.subscribeFeed(rawUrl)) {
                is SubscribeResult.Subscribed -> {
                    localState.update {
                        it.copy(
                            isAddFeedSheetOpen = false,
                            addFeedUrlInput = "",
                            isSubmittingFeed = false,
                            addFeedError = null,
                            addFeedErrorDetail = null,
                            pendingMessage = nextMessage(
                                kind = FeedSnackbarKind.FEED_SUBSCRIBED,
                                feedTitle = result.feed.displayTitle,
                                insertedCount = result.insertedArticleCount,
                            ),
                        )
                    }
                }

                is SubscribeResult.AlreadySubscribed -> {
                    localState.update {
                        it.copy(
                            isAddFeedSheetOpen = false,
                            addFeedUrlInput = "",
                            isSubmittingFeed = false,
                            addFeedError = null,
                            addFeedErrorDetail = null,
                            pendingMessage = nextMessage(
                                kind = FeedSnackbarKind.FEED_ALREADY_SUBSCRIBED,
                                feedTitle = result.existingFeed.displayTitle,
                            ),
                        )
                    }
                }

                is SubscribeResult.Failure -> {
                    localState.update {
                        it.copy(
                            isSubmittingFeed = false,
                            addFeedError = result.code,
                            addFeedErrorDetail = result.detail,
                        )
                    }
                }
            }
        }
    }

    fun onImportOpmlClick() {
        localState.update {
            it.copy(pendingMessage = nextMessage(FeedSnackbarKind.IMPORT_OPML_COMING_SOON))
        }
    }

    fun onMessageShown(id: Long) {
        localState.update { current ->
            if (current.pendingMessage?.id == id) {
                current.copy(pendingMessage = null)
            } else {
                current
            }
        }
    }

    private fun nextMessage(
        kind: FeedSnackbarKind,
        failedCount: Int = 0,
        feedTitle: String? = null,
        insertedCount: Int = 0,
    ): FeedSnackbarMessage {
        nextMessageId += 1L
        return FeedSnackbarMessage(
            id = nextMessageId,
            kind = kind,
            failedCount = failedCount,
            feedTitle = feedTitle,
            insertedCount = insertedCount,
        )
    }

    companion object {
        const val MIN_REFRESH_INDICATOR_MILLIS = 400L
    }
}
