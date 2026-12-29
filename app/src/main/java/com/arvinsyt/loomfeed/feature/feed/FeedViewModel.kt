package com.arvinsyt.loomfeed.feature.feed

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDiscoveryResult
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.model.MarkAllAsReadScope
import com.arvinsyt.loomfeed.core.model.SubscribeBatchResult
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import com.arvinsyt.loomfeed.core.model.toMarkAllAsReadScope
import com.arvinsyt.loomfeed.core.ui.AddFeedCandidateItem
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
import kotlinx.coroutines.flow.flowOf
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
    data class FeedsSubscribedBatch(
        override val id: Long,
        val subscribedCount: Int,
        val insertedCount: Int,
        val failedCount: Int,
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

    @Immutable
    data class MarkedReadWithUndo(
        override val id: Long,
        val articleId: Long,
    ) : FeedSnackbarMessage
}

@Immutable
data class MarkAllAsReadDialogState(
    val scope: MarkAllAsReadScope,
    val cutoffEpochMillis: Long,
    val unreadCountSnapshot: Int,
)

@Immutable
data class FeedUiState(
    val isInitialLoadComplete: Boolean = true,
    val scope: ArticleListScope = ArticleListScope.All,
    val scopeTitle: String? = null,
    val scopeFeed: Feed? = null,
    val scopeExists: Boolean = true,
    val selectedFilter: FeedFilter = FeedFilter.UNREAD,
    val unreadCount: Int = 0,
    val totalCount: Int = 0,
    val activeFeedCount: Int = 0,
    val folders: List<Folder> = emptyList(),
    val isSyncing: Boolean = false,
    val addFeedSheet: AddFeedSheetState = AddFeedSheetState(),
    val contextMenuArticle: ArticleListItem? = null,
    val markAllAsReadDialog: MarkAllAsReadDialogState? = null,
    val pendingMessage: FeedSnackbarMessage? = null,
) {
    val hasActiveFeeds: Boolean
        get() = activeFeedCount > 0
}

private data class LocalFeedInteractionState(
    val selectedFilter: FeedFilter = FeedFilter.UNREAD,
    val isSyncing: Boolean = false,
    val addFeedSheet: AddFeedSheetState = AddFeedSheetState(),
    val contextMenuArticle: ArticleListItem? = null,
    val markAllAsReadDialog: MarkAllAsReadDialogState? = null,
    val pendingMessage: FeedSnackbarMessage? = null,
)

private data class ScopeHeaderMetadata(
    val title: String? = null,
    val feed: Feed? = null,
    val exists: Boolean = true,
)

@OptIn(ExperimentalCoroutinesApi::class)
class FeedViewModel(
    private val feedRepository: FeedRepository,
    private val clock: Clock,
    val scope: ArticleListScope = ArticleListScope.All,
) : ViewModel() {

    private var nextMessageId = 0L
    private val localState = MutableStateFlow(LocalFeedInteractionState())
    private val retainedReadArticleIds = MutableStateFlow<Set<Long>>(emptySet())

    val articles: Flow<PagingData<ArticleListItem>> = localState
        .map { it.selectedFilter }
        .distinctUntilChanged()
        .flatMapLatest { filter ->
            feedRepository.observePagedArticles(
                scope = scope,
                filter = filter,
                retainedReadArticleIds = retainedReadArticleIds,
            )
        }
        .cachedIn(viewModelScope)

    private val scopeHeaderFlow: Flow<ScopeHeaderMetadata> = when (scope) {
        ArticleListScope.All -> flowOf(ScopeHeaderMetadata())
        is ArticleListScope.Folder -> feedRepository.observeFolder(scope.folderId).map { folder ->
            ScopeHeaderMetadata(
                title = folder?.name,
                exists = folder != null,
            )
        }

        is ArticleListScope.Feed -> feedRepository.observeFeed(scope.feedId).map { feed ->
            ScopeHeaderMetadata(
                title = feed?.displayTitle,
                feed = feed,
                exists = feed != null,
            )
        }
    }

    private val countsAndFoldersFlow = combine(
        feedRepository.observeUnreadCount(scope),
        feedRepository.observeTotalCount(scope),
        feedRepository.observeActiveFeedCount(),
        feedRepository.observeFolders(),
    ) { unreadCount, totalCount, activeFeedCount, folders ->
        CountsAndFolders(
            unreadCount = unreadCount,
            totalCount = totalCount,
            activeFeedCount = activeFeedCount,
            folders = folders,
        )
    }

    val uiState: StateFlow<FeedUiState> = combine(
        localState,
        countsAndFoldersFlow,
        scopeHeaderFlow,
    ) { local, counts, header ->
        val validSelectedFolderId = local.addFeedSheet.selectedFolderId?.takeIf { selectedId ->
            counts.folders.any { it.id == selectedId }
        }
        FeedUiState(
            isInitialLoadComplete = true,
            scope = scope,
            scopeTitle = header.title,
            scopeFeed = header.feed,
            scopeExists = header.exists,
            selectedFilter = local.selectedFilter,
            unreadCount = counts.unreadCount,
            totalCount = counts.totalCount,
            activeFeedCount = counts.activeFeedCount,
            folders = counts.folders,
            isSyncing = local.isSyncing,
            addFeedSheet = local.addFeedSheet.copy(selectedFolderId = validSelectedFolderId),
            contextMenuArticle = local.contextMenuArticle,
            markAllAsReadDialog = local.markAllAsReadDialog,
            pendingMessage = local.pendingMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = FeedUiState(
            isInitialLoadComplete = false,
            scope = scope,
        ),
    )

    fun selectFilter(filter: FeedFilter) {
        if (localState.value.selectedFilter != filter) {
            retainedReadArticleIds.value = emptySet()
            localState.update { it.copy(selectedFilter = filter) }
        }
    }

    fun onArticleClick(article: ArticleListItem) {
        if (article.isRead) return
        if (localState.value.selectedFilter == FeedFilter.UNREAD) {
            retainedReadArticleIds.update { it + article.id }
        }
        viewModelScope.launch {
            feedRepository.setArticleReadStatus(article.id, isRead = true)
        }
    }

    fun toggleArticleReadStatus(article: ArticleListItem) {
        val targetRead = !article.isRead
        retainedReadArticleIds.update { it - article.id }
        viewModelScope.launch {
            val updated = feedRepository.setArticleReadStatus(article.id, isRead = targetRead)
            if (updated && targetRead && localState.value.selectedFilter == FeedFilter.UNREAD) {
                localState.update {
                    it.copy(
                        pendingMessage = FeedSnackbarMessage.MarkedReadWithUndo(
                            id = nextMessageId(),
                            articleId = article.id,
                        ),
                    )
                }
            }
        }
    }

    fun toggleArticleStarredStatus(article: ArticleListItem) {
        val targetStarred = !article.isStarred
        viewModelScope.launch {
            feedRepository.setArticleStarredStatus(article.id, isStarred = targetStarred)
        }
    }

    fun onUndoMarkAsRead(articleId: Long, messageId: Long) {
        onMessageShown(messageId)
        retainedReadArticleIds.update { it - articleId }
        viewModelScope.launch {
            feedRepository.setArticleReadStatus(articleId, isRead = false)
        }
    }

    fun onArticleLongPress(article: ArticleListItem) {
        localState.update { it.copy(contextMenuArticle = article) }
    }

    fun dismissArticleContextMenu() {
        localState.update { it.copy(contextMenuArticle = null) }
    }

    fun onContextToggleRead() {
        val article = localState.value.contextMenuArticle ?: return
        dismissArticleContextMenu()
        toggleArticleReadStatus(article)
    }

    fun onContextToggleStarred() {
        val article = localState.value.contextMenuArticle ?: return
        dismissArticleContextMenu()
        toggleArticleStarredStatus(article)
    }

    fun openMarkAllAsReadDialog() {
        val unreadSnapshot = uiState.value.unreadCount
        if (unreadSnapshot <= 0) return
        val cutoffEpochMillis = clock.now().toEpochMilli()
        localState.update {
            it.copy(
                markAllAsReadDialog = MarkAllAsReadDialogState(
                    scope = scope.toMarkAllAsReadScope(),
                    cutoffEpochMillis = cutoffEpochMillis,
                    unreadCountSnapshot = unreadSnapshot,
                ),
            )
        }
    }

    fun dismissMarkAllAsReadDialog() {
        localState.update { it.copy(markAllAsReadDialog = null) }
    }

    fun confirmMarkAllAsRead() {
        val dialog = localState.value.markAllAsReadDialog ?: return
        localState.update { it.copy(markAllAsReadDialog = null) }
        retainedReadArticleIds.value = emptySet()
        viewModelScope.launch {
            feedRepository.markAllAsRead(
                scope = dialog.scope,
                cutoffEpochMillis = dialog.cutoffEpochMillis,
            )
        }
    }

    fun onManualSync() {
        if (localState.value.isSyncing) return
        viewModelScope.launch {
            localState.update { it.copy(isSyncing = true) }
            val startedAtMs = clock.now().toEpochMilli()
            var failureMessage: FeedSnackbarMessage? = null
            try {
                val batchResult: SyncBatchResult = when (scope) {
                    ArticleListScope.All -> feedRepository.syncAllFeeds()
                    is ArticleListScope.Folder -> feedRepository.syncFolder(scope.folderId)
                    is ArticleListScope.Feed -> when (val single = feedRepository.syncFeed(scope.feedId)) {
                        is SyncSingleResult.Offline -> SyncBatchResult.Offline
                        is SyncSingleResult.Failed -> SyncBatchResult.Completed(
                            syncedFeedCount = 0,
                            failedFeedCount = 1,
                            insertedArticleCount = 0,
                        )
                        is SyncSingleResult.Updated -> SyncBatchResult.Completed(
                            syncedFeedCount = 1,
                            failedFeedCount = 0,
                            insertedArticleCount = single.insertedCount,
                        )
                        is SyncSingleResult.NotModified -> SyncBatchResult.Completed(
                            syncedFeedCount = 1,
                            failedFeedCount = 0,
                            insertedArticleCount = 0,
                        )
                        is SyncSingleResult.NotFound -> SyncBatchResult.Completed(
                            syncedFeedCount = 0,
                            failedFeedCount = 0,
                            insertedArticleCount = 0,
                        )
                    }
                }
                when (batchResult) {
                    SyncBatchResult.Offline -> {
                        failureMessage = FeedSnackbarMessage.OfflineSyncBlocked(nextMessageId())
                    }

                    is SyncBatchResult.Completed -> {
                        retainedReadArticleIds.value = emptySet()
                        val elapsedMs = (clock.now().toEpochMilli() - startedAtMs).coerceAtLeast(0L)
                        val remainingMs = MIN_SYNC_INDICATOR_MILLIS - elapsedMs
                        if (remainingMs > 0L) {
                            delay(remainingMs)
                        }
                        if (batchResult.failedFeedCount > 0) {
                            failureMessage = FeedSnackbarMessage.SyncPartialFailure(
                                id = nextMessageId(),
                                failedCount = batchResult.failedFeedCount,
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

    fun openAddFeedSheet(initialFolderId: Long? = null) {
        localState.update {
            it.copy(
                addFeedSheet = it.addFeedSheet.copy(
                    isOpen = true,
                    selectedFolderId = initialFolderId ?: it.addFeedSheet.selectedFolderId,
                    errorCode = null,
                    errorDetail = null,
                ),
            )
        }
    }

    fun dismissAddFeedSheet() {
        if (localState.value.addFeedSheet.isBusy) return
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
                    discoveredCandidates = emptyList(),
                    errorCode = null,
                    errorDetail = null,
                ),
            )
        }
    }

    fun onAddFeedFolderSelected(folderId: Long?) {
        if (localState.value.addFeedSheet.isBusy) return
        localState.update {
            it.copy(
                addFeedSheet = it.addFeedSheet.copy(selectedFolderId = folderId),
            )
        }
    }

    fun discoverFeeds() {
        val sheet = localState.value.addFeedSheet
        if (sheet.isBusy) return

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
                        isDiscovering = true,
                        discoveredCandidates = emptyList(),
                        errorCode = null,
                        errorDetail = null,
                    ),
                )
            }

            var discoveryResult: FeedDiscoveryResult? = null
            try {
                discoveryResult = feedRepository.discoverFeeds(rawUrl)
            } finally {
                when (val result = discoveryResult) {
                    is FeedDiscoveryResult.Discovered -> {
                        localState.update {
                            it.copy(
                                addFeedSheet = it.addFeedSheet.copy(
                                    isDiscovering = false,
                                    discoveredCandidates = result.candidates.map { candidate ->
                                        AddFeedCandidateItem(
                                            candidate = candidate,
                                            isSelected = candidate.isPreselected && !candidate.isAlreadySubscribed,
                                        )
                                    },
                                    errorCode = null,
                                    errorDetail = null,
                                ),
                            )
                        }
                    }

                    is FeedDiscoveryResult.Failure -> {
                        localState.update {
                            it.copy(
                                addFeedSheet = it.addFeedSheet.copy(
                                    isDiscovering = false,
                                    discoveredCandidates = emptyList(),
                                    errorCode = result.code,
                                    errorDetail = result.detail,
                                ),
                            )
                        }
                    }

                    null -> {
                        localState.update {
                            it.copy(
                                addFeedSheet = it.addFeedSheet.copy(isDiscovering = false),
                            )
                        }
                    }
                }
            }
        }
    }

    fun toggleDiscoveredCandidate(canonicalUrl: String) {
        val sheet = localState.value.addFeedSheet
        if (sheet.isBusy) return
        localState.update { current ->
            val updated = current.addFeedSheet.discoveredCandidates.map { item ->
                if (item.candidate.canonicalUrl == canonicalUrl && !item.candidate.isAlreadySubscribed) {
                    item.copy(isSelected = !item.isSelected)
                } else {
                    item
                }
            }
            current.copy(
                addFeedSheet = current.addFeedSheet.copy(
                    discoveredCandidates = updated,
                    errorCode = null,
                    errorDetail = null,
                ),
            )
        }
    }

    fun subscribeSelectedFeeds() {
        val sheet = localState.value.addFeedSheet
        if (sheet.isBusy) return
        val selected = sheet.discoveredCandidates
            .filter { it.isSelected && !it.candidate.isAlreadySubscribed }
            .map { it.candidate }
        if (selected.isEmpty()) return
        val targetFolderId = uiState.value.addFeedSheet.selectedFolderId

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

            var batchResult: SubscribeBatchResult? = null
            try {
                batchResult = feedRepository.subscribeDiscoveredFeeds(
                    candidates = selected,
                    folderId = targetFolderId,
                )
            } finally {
                val result = batchResult
                when {
                    result == null -> {
                        localState.update {
                            it.copy(addFeedSheet = it.addFeedSheet.copy(isSubmitting = false))
                        }
                    }

                    result.subscribed.size == 1 && result.failures.isEmpty() -> {
                        val single = result.subscribed.single()
                        localState.update {
                            it.copy(
                                addFeedSheet = AddFeedSheetState(),
                                pendingMessage = FeedSnackbarMessage.FeedSubscribed(
                                    id = nextMessageId(),
                                    feedTitle = single.feed.displayTitle,
                                    insertedCount = single.insertedArticleCount,
                                ),
                            )
                        }
                    }

                    result.subscribed.isNotEmpty() -> {
                        localState.update {
                            it.copy(
                                addFeedSheet = AddFeedSheetState(),
                                pendingMessage = FeedSnackbarMessage.FeedsSubscribedBatch(
                                    id = nextMessageId(),
                                    subscribedCount = result.subscribed.size,
                                    insertedCount = result.totalInsertedArticleCount,
                                    failedCount = result.failures.size,
                                ),
                            )
                        }
                    }

                    result.alreadySubscribed.isNotEmpty() && result.failures.isEmpty() -> {
                        localState.update {
                            it.copy(
                                addFeedSheet = AddFeedSheetState(),
                                pendingMessage = FeedSnackbarMessage.FeedAlreadySubscribed(
                                    id = nextMessageId(),
                                    feedTitle = result.alreadySubscribed.first().existingFeed.displayTitle,
                                ),
                            )
                        }
                    }

                    else -> {
                        val firstFailure = result.failures.firstOrNull()
                        localState.update {
                            it.copy(
                                addFeedSheet = it.addFeedSheet.copy(
                                    isSubmitting = false,
                                    errorCode = firstFailure?.code ?: FeedErrorCode.NETWORK_ERROR,
                                    errorDetail = firstFailure?.detail,
                                ),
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

    private data class CountsAndFolders(
        val unreadCount: Int,
        val totalCount: Int,
        val activeFeedCount: Int,
        val folders: List<Folder>,
    )

    companion object {
        const val MIN_SYNC_INDICATOR_MILLIS = 400L
    }
}
