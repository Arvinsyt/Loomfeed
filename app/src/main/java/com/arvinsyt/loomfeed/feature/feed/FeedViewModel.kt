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
import com.arvinsyt.loomfeed.core.ui.AddFeedSheetState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
sealed interface FeedSnackbarMessage {
    val id: Long

    @Immutable
    data class OfflineSyncBlocked(
        override val id: Long,
    ) : FeedSnackbarMessage

    @Immutable
    data class SyncPartialFailure(
        override val id: Long,
        val failedCount: Int,
    ) : FeedSnackbarMessage

    @Immutable
    data class FeedSubscribed(
        override val id: Long,
        val feedTitle: String,
        val insertedCount: Int,
    ) : FeedSnackbarMessage

    @Immutable
    data class FeedAlreadySubscribed(
        override val id: Long,
        val feedTitle: String,
    ) : FeedSnackbarMessage

    @Immutable
    data class ImportOpmlComingSoon(
        override val id: Long,
    ) : FeedSnackbarMessage
}

@Immutable
data class FeedUiState(
    val isInitialLoadComplete: Boolean = true,
    val selectedFilter: FeedFilter = FeedFilter.UNREAD,
    val unreadCount: Int = 0,
    val totalCount: Int = 0,
    val activeFeedCount: Int = 0,
    val isSyncing: Boolean = false,
    val addFeedSheet: AddFeedSheetState = AddFeedSheetState(),
    val pendingMessage: FeedSnackbarMessage? = null,
) {
    val hasActiveFeeds: Boolean
        get() = activeFeedCount > 0
}

private data class LocalFeedInteractionState(
    val selectedFilter: FeedFilter = FeedFilter.UNREAD,
    val isSyncing: Boolean = false,
    val addFeedSheet: AddFeedSheetState = AddFeedSheetState(),
    val pendingMessage: FeedSnackbarMessage? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class FeedViewModel(
    private val feedRepository: FeedRepository,
    private val clock: Clock,
) : ViewModel() {

    private var nextMessageId = 0L
    private val localState = MutableStateFlow(LocalFeedInteractionState())

    val articles: Flow<PagingData<ArticleListItem>> = localState
        .map { it.selectedFilter }
        .distinctUntilChanged()
        .flatMapLatest { filter -> feedRepository.observePagedArticles(filter) }
        .cachedIn(viewModelScope)

    val uiState: StateFlow<FeedUiState> = combine(
        localState,
        feedRepository.observeUnreadCount(),
        feedRepository.observeTotalCount(),
        feedRepository.observeActiveFeedCount(),
    ) { local, unreadCount, totalCount, activeFeedCount ->
        FeedUiState(
            isInitialLoadComplete = true,
            selectedFilter = local.selectedFilter,
            unreadCount = unreadCount,
            totalCount = totalCount,
            activeFeedCount = activeFeedCount,
            isSyncing = local.isSyncing,
            addFeedSheet = local.addFeedSheet,
            pendingMessage = local.pendingMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = FeedUiState(isInitialLoadComplete = false),
    )

    fun selectFilter(filter: FeedFilter) {
        localState.update { it.copy(selectedFilter = filter) }
    }

    fun onManualSync() {
        if (localState.value.isSyncing) return
        viewModelScope.launch {
            localState.update { it.copy(isSyncing = true) }
            val startedAtMs = clock.now().toEpochMilli()
            var failureMessage: FeedSnackbarMessage? = null
            try {
                when (val result = feedRepository.syncAllFeeds()) {
                    SyncBatchResult.Offline -> {
                        failureMessage = FeedSnackbarMessage.OfflineSyncBlocked(nextMessageId())
                    }

                    is SyncBatchResult.Completed -> {
                        val elapsedMs = (clock.now().toEpochMilli() - startedAtMs).coerceAtLeast(0L)
                        val remainingMs = MIN_SYNC_INDICATOR_MILLIS - elapsedMs
                        if (remainingMs > 0L) {
                            delay(remainingMs)
                        }
                        if (result.failedFeedCount > 0) {
                            failureMessage = FeedSnackbarMessage.SyncPartialFailure(
                                id = nextMessageId(),
                                failedCount = result.failedFeedCount,
                            )
                        }
                    }
                }
            } finally {
                localState.update { current ->
                    current.copy(
                        isSyncing = false,
                        pendingMessage = failureMessage ?: current.pendingMessage,
                    )
                }
            }
        }
    }

    fun openAddFeedSheet() {
        localState.update {
            it.copy(
                addFeedSheet = it.addFeedSheet.copy(
                    isOpen = true,
                    errorCode = null,
                    errorDetail = null,
                ),
            )
        }
    }

    fun dismissAddFeedSheet() {
        if (localState.value.addFeedSheet.isSubmitting) return
        localState.update {
            it.copy(
                addFeedSheet = it.addFeedSheet.copy(
                    isOpen = false,
                    errorCode = null,
                    errorDetail = null,
                ),
            )
        }
    }

    fun onAddFeedUrlChanged(value: String) {
        localState.update {
            it.copy(
                addFeedSheet = it.addFeedSheet.copy(
                    urlInput = value,
                    errorCode = null,
                    errorDetail = null,
                ),
            )
        }
    }

    fun submitAddFeed() {
        val sheet = localState.value.addFeedSheet
        if (sheet.isSubmitting) return

        val rawUrl = sheet.urlInput.trim()
        if (rawUrl.isEmpty()) {
            localState.update {
                it.copy(
                    addFeedSheet = it.addFeedSheet.copy(
                        errorCode = FeedErrorCode.INVALID_URL,
                        errorDetail = null,
                    ),
                )
            }
            return
        }

        viewModelScope.launch {
            localState.update {
                it.copy(
                    addFeedSheet = it.addFeedSheet.copy(
                        isSubmitting = true,
                        errorCode = null,
                        errorDetail = null,
                    ),
                )
            }

            var completedResult: SubscribeResult? = null
            try {
                completedResult = feedRepository.subscribeFeed(rawUrl)
            } finally {
                when (val result = completedResult) {
                    is SubscribeResult.Subscribed -> {
                        localState.update {
                            it.copy(
                                addFeedSheet = AddFeedSheetState(),
                                pendingMessage = FeedSnackbarMessage.FeedSubscribed(
                                    id = nextMessageId(),
                                    feedTitle = result.feed.displayTitle,
                                    insertedCount = result.insertedArticleCount,
                                ),
                            )
                        }
                    }

                    is SubscribeResult.AlreadySubscribed -> {
                        localState.update {
                            it.copy(
                                addFeedSheet = AddFeedSheetState(),
                                pendingMessage = FeedSnackbarMessage.FeedAlreadySubscribed(
                                    id = nextMessageId(),
                                    feedTitle = result.existingFeed.displayTitle,
                                ),
                            )
                        }
                    }

                    is SubscribeResult.Failure -> {
                        localState.update {
                            it.copy(
                                addFeedSheet = it.addFeedSheet.copy(
                                    isSubmitting = false,
                                    errorCode = result.code,
                                    errorDetail = result.detail,
                                ),
                            )
                        }
                    }

                    null -> {
                        localState.update {
                            it.copy(
                                addFeedSheet = it.addFeedSheet.copy(isSubmitting = false),
                            )
                        }
                    }
                }
            }
        }
    }

    fun onImportOpmlClick() {
        localState.update {
            it.copy(pendingMessage = FeedSnackbarMessage.ImportOpmlComingSoon(nextMessageId()))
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

    private fun nextMessageId(): Long {
        nextMessageId += 1L
        return nextMessageId
    }

    companion object {
        const val MIN_SYNC_INDICATOR_MILLIS = 400L
    }
}
