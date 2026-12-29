package com.arvinsyt.loomfeed.feature.subscriptions

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDirectoryItem
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.model.FolderMutationResult
import com.arvinsyt.loomfeed.core.model.SyncSingleResult
import com.arvinsyt.loomfeed.core.model.UpdateFeedResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class FolderDirectorySection(
    val folder: Folder,
    val feeds: List<FeedDirectoryItem>,
    val unreadCount: Int,
)

enum class FolderNameValidationError {
    BLANK,
    DUPLICATE,
}

@Immutable
data class FolderEditorDialogState(
    val editingFolderId: Long? = null,
    val nameInput: String = "",
    val validationError: FolderNameValidationError? = null,
    val isSubmitting: Boolean = false,
) {
    val isEditing: Boolean
        get() = editingFolderId != null
}

@Immutable
data class DeleteFolderDialogState(
    val folderId: Long,
    val folderName: String,
    val feedCount: Int,
)

@Immutable
data class FailingFeedItem(
    val feed: Feed,
    val collisionTargetFeed: Feed? = null,
)

enum class DiagnosticRetryFeedback {
    OFFLINE,
    FAILED,
}

@Immutable
data class FeedDiagnosticsSheetState(
    val feed: Feed,
    val collisionTargetFeed: Feed? = null,
    val isUnsubscribing: Boolean = false,
    val showUnsubscribeConfirm: Boolean = false,
    val inlineFeedback: DiagnosticRetryFeedback? = null,
)

@Immutable
data class EditFeedSheetState(
    val feed: Feed,
    val customTitleInput: String,
    val selectedFolderId: Long?,
    val isSubmitting: Boolean = false,
    val showUnsubscribeConfirm: Boolean = false,
)

@Immutable
sealed interface SubscriptionsSnackbarMessage {
    val id: Long

    @Immutable
    data class FolderCreated(
        override val id: Long,
        val folderName: String,
    ) : SubscriptionsSnackbarMessage

    @Immutable
    data class FolderRenamed(
        override val id: Long,
        val folderName: String,
    ) : SubscriptionsSnackbarMessage

    @Immutable
    data class FolderDeleted(
        override val id: Long,
        val folderName: String,
    ) : SubscriptionsSnackbarMessage

    @Immutable
    data class FeedUpdated(
        override val id: Long,
        val displayTitle: String,
    ) : SubscriptionsSnackbarMessage

    @Immutable
    data class FeedUnsubscribed(
        override val id: Long,
        val displayTitle: String,
    ) : SubscriptionsSnackbarMessage

    @Immutable
    data class FeedRetrySucceeded(
        override val id: Long,
        val displayTitle: String,
    ) : SubscriptionsSnackbarMessage

    @Immutable
    data class FeedRetryOffline(
        override val id: Long,
    ) : SubscriptionsSnackbarMessage

    @Immutable
    data class FeedRetryFailed(
        override val id: Long,
        val displayTitle: String,
    ) : SubscriptionsSnackbarMessage
}

@Immutable
data class SubscriptionsUiState(
    val isInitialLoadComplete: Boolean = true,
    val folders: List<Folder> = emptyList(),
    val failingFeeds: List<FailingFeedItem> = emptyList(),
    val folderSections: List<FolderDirectorySection> = emptyList(),
    val unfiledFeeds: List<FeedDirectoryItem> = emptyList(),
    val inFlightFeedIds: Set<Long> = emptySet(),
    val folderEditorDialog: FolderEditorDialogState? = null,
    val deleteFolderDialog: DeleteFolderDialogState? = null,
    val editFeedSheet: EditFeedSheetState? = null,
    val diagnosticsSheet: FeedDiagnosticsSheetState? = null,
    val pendingMessage: SubscriptionsSnackbarMessage? = null,
) {
    val hasAnyDirectoryContent: Boolean
        get() = folderSections.isNotEmpty() || unfiledFeeds.isNotEmpty()
}

private data class LocalDiagnosticsSheetState(
    val feedId: Long,
    val isUnsubscribing: Boolean = false,
    val showUnsubscribeConfirm: Boolean = false,
    val inlineFeedback: DiagnosticRetryFeedback? = null,
)

private data class LocalSubscriptionsInteractionState(
    val folderEditorDialog: FolderEditorDialogState? = null,
    val deleteFolderDialog: DeleteFolderDialogState? = null,
    val editFeedSheet: EditFeedSheetState? = null,
    val diagnosticsSheet: LocalDiagnosticsSheetState? = null,
    val pendingMessage: SubscriptionsSnackbarMessage? = null,
)

class SubscriptionsViewModel(
    private val feedRepository: FeedRepository,
) : ViewModel() {

    private var nextMessageId = 0L
    private val localState = MutableStateFlow(LocalSubscriptionsInteractionState())

    val uiState: StateFlow<SubscriptionsUiState> = combine(
        localState,
        feedRepository.observeFolders(),
        feedRepository.observeFeedsWithUnreadCounts(),
        feedRepository.inFlightFeedIds,
    ) { local, folders, feedsWithCounts, inFlightIds ->
        val feedsByCanonicalUrl = feedsWithCounts.associate { it.feed.canonicalUrl to it.feed }
        val feedsByFolderId = feedsWithCounts.groupBy { it.feed.folderId }
        val sections = folders.map { folder ->
            val folderFeeds = feedsByFolderId[folder.id].orEmpty()
            FolderDirectorySection(
                folder = folder,
                feeds = folderFeeds,
                unreadCount = folderFeeds.sumOf { it.unreadCount },
            )
        }
        val unfiled = feedsByFolderId[null].orEmpty()
        val failing = feedsWithCounts
            .asSequence()
            .filter { it.feed.status == FeedStatus.FAILING }
            .sortedWith(
                compareByDescending<FeedDirectoryItem> { it.feed.lastSyncedAtEpochMillis ?: Long.MIN_VALUE }
                    .thenBy { it.feed.displayTitle.lowercase() },
            )
            .map { item ->
                FailingFeedItem(
                    feed = item.feed,
                    collisionTargetFeed = resolveCollisionTarget(item.feed, feedsByCanonicalUrl),
                )
            }
            .toList()
        val editSheet = local.editFeedSheet?.let { currentSheet ->
            val refreshedFeed = feedsWithCounts.firstOrNull { it.feed.id == currentSheet.feed.id }?.feed
                ?: currentSheet.feed
            val validFolderId = currentSheet.selectedFolderId?.takeIf { folderId ->
                folders.any { it.id == folderId }
            }
            currentSheet.copy(
                feed = refreshedFeed,
                selectedFolderId = validFolderId,
            )
        }
        val diagnosticsSheet = local.diagnosticsSheet?.let { localDiag ->
            val liveFeed = feedsWithCounts
                .firstOrNull { it.feed.id == localDiag.feedId }
                ?.feed
                ?.takeIf { it.status == FeedStatus.FAILING }
            liveFeed?.let { feed ->
                FeedDiagnosticsSheetState(
                    feed = feed,
                    collisionTargetFeed = resolveCollisionTarget(feed, feedsByCanonicalUrl),
                    isUnsubscribing = localDiag.isUnsubscribing,
                    showUnsubscribeConfirm = localDiag.showUnsubscribeConfirm,
                    inlineFeedback = localDiag.inlineFeedback,
                )
            }
        }
        SubscriptionsUiState(
            isInitialLoadComplete = true,
            folders = folders,
            failingFeeds = failing,
            folderSections = sections,
            unfiledFeeds = unfiled,
            inFlightFeedIds = inFlightIds,
            folderEditorDialog = local.folderEditorDialog,
            deleteFolderDialog = local.deleteFolderDialog,
            editFeedSheet = editSheet,
            diagnosticsSheet = diagnosticsSheet,
            pendingMessage = local.pendingMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SubscriptionsUiState(isInitialLoadComplete = false),
    )

    fun openCreateFolderDialog() {
        localState.update {
            it.copy(folderEditorDialog = FolderEditorDialogState())
        }
    }

    fun openRenameFolderDialog(folder: Folder) {
        localState.update {
            it.copy(
                folderEditorDialog = FolderEditorDialogState(
                    editingFolderId = folder.id,
                    nameInput = folder.name,
                ),
            )
        }
    }

    fun onFolderNameInputChanged(value: String) {
        localState.update { current ->
            val dialog = current.folderEditorDialog ?: return@update current
            current.copy(
                folderEditorDialog = dialog.copy(
                    nameInput = value,
                    validationError = null,
                ),
            )
        }
    }

    fun dismissFolderEditorDialog() {
        if (localState.value.folderEditorDialog?.isSubmitting == true) return
        localState.update { it.copy(folderEditorDialog = null) }
    }

    fun submitFolderEditor() {
        val dialog = localState.value.folderEditorDialog ?: return
        if (dialog.isSubmitting) return

        viewModelScope.launch {
            localState.update { current ->
                current.copy(
                    folderEditorDialog = current.folderEditorDialog?.copy(
                        isSubmitting = true,
                        validationError = null,
                    ),
                )
            }
            var result: FolderMutationResult? = null
            try {
                result = if (dialog.editingFolderId == null) {
                    feedRepository.createFolder(dialog.nameInput)
                } else {
                    feedRepository.renameFolder(dialog.editingFolderId, dialog.nameInput)
                }
            } finally {
                when (val outcome = result) {
                    is FolderMutationResult.Success -> {
                        val message = if (dialog.editingFolderId == null) {
                            SubscriptionsSnackbarMessage.FolderCreated(
                                id = nextMessageId(),
                                folderName = outcome.folder.name,
                            )
                        } else {
                            SubscriptionsSnackbarMessage.FolderRenamed(
                                id = nextMessageId(),
                                folderName = outcome.folder.name,
                            )
                        }
                        localState.update {
                            it.copy(
                                folderEditorDialog = null,
                                pendingMessage = message,
                            )
                        }
                    }

                    FolderMutationResult.BlankName -> {
                        localState.update { current ->
                            current.copy(
                                folderEditorDialog = current.folderEditorDialog?.copy(
                                    isSubmitting = false,
                                    validationError = FolderNameValidationError.BLANK,
                                ),
                            )
                        }
                    }

                    FolderMutationResult.DuplicateName -> {
                        localState.update { current ->
                            current.copy(
                                folderEditorDialog = current.folderEditorDialog?.copy(
                                    isSubmitting = false,
                                    validationError = FolderNameValidationError.DUPLICATE,
                                ),
                            )
                        }
                    }

                    FolderMutationResult.NotFound -> {
                        localState.update { it.copy(folderEditorDialog = null) }
                    }

                    null -> {
                        localState.update { current ->
                            current.copy(
                                folderEditorDialog = current.folderEditorDialog?.copy(isSubmitting = false),
                            )
                        }
                    }
                }
            }
        }
    }

    fun openDeleteFolderDialog(section: FolderDirectorySection) {
        localState.update {
            it.copy(
                deleteFolderDialog = DeleteFolderDialogState(
                    folderId = section.folder.id,
                    folderName = section.folder.name,
                    feedCount = section.feeds.size,
                ),
            )
        }
    }

    fun dismissDeleteFolderDialog() {
        localState.update { it.copy(deleteFolderDialog = null) }
    }

    fun confirmDeleteFolder() {
        val dialog = localState.value.deleteFolderDialog ?: return
        localState.update { it.copy(deleteFolderDialog = null) }
        viewModelScope.launch {
            val deleted = feedRepository.deleteFolder(dialog.folderId)
            if (deleted) {
                localState.update {
                    it.copy(
                        pendingMessage = SubscriptionsSnackbarMessage.FolderDeleted(
                            id = nextMessageId(),
                            folderName = dialog.folderName,
                        ),
                    )
                }
            }
        }
    }

    fun openEditFeedSheet(feed: Feed) {
        localState.update {
            it.copy(
                editFeedSheet = EditFeedSheetState(
                    feed = feed,
                    customTitleInput = feed.customTitle.orEmpty(),
                    selectedFolderId = feed.folderId,
                ),
            )
        }
    }

    fun onEditFeedCustomTitleChanged(value: String) {
        localState.update { current ->
            val sheet = current.editFeedSheet ?: return@update current
            current.copy(editFeedSheet = sheet.copy(customTitleInput = value))
        }
    }

    fun onEditFeedFolderSelected(folderId: Long?) {
        localState.update { current ->
            val sheet = current.editFeedSheet ?: return@update current
            if (sheet.isSubmitting) return@update current
            current.copy(editFeedSheet = sheet.copy(selectedFolderId = folderId))
        }
    }

    fun dismissEditFeedSheet() {
        if (localState.value.editFeedSheet?.isSubmitting == true) return
        localState.update { it.copy(editFeedSheet = null) }
    }

    fun saveFeedEdits() {
        val sheet = uiState.value.editFeedSheet ?: localState.value.editFeedSheet ?: return
        if (sheet.isSubmitting) return

        viewModelScope.launch {
            localState.update { current ->
                current.copy(
                    editFeedSheet = current.editFeedSheet?.copy(
                        selectedFolderId = sheet.selectedFolderId,
                        isSubmitting = true,
                    ),
                )
            }
            var result: UpdateFeedResult? = null
            try {
                result = feedRepository.updateFeed(
                    feedId = sheet.feed.id,
                    customTitle = sheet.customTitleInput,
                    folderId = sheet.selectedFolderId,
                )
            } finally {
                when (val outcome = result) {
                    is UpdateFeedResult.Updated -> {
                        localState.update {
                            it.copy(
                                editFeedSheet = null,
                                pendingMessage = SubscriptionsSnackbarMessage.FeedUpdated(
                                    id = nextMessageId(),
                                    displayTitle = outcome.feed.displayTitle,
                                ),
                            )
                        }
                    }

                    UpdateFeedResult.NotFound -> {
                        localState.update { it.copy(editFeedSheet = null) }
                    }

                    UpdateFeedResult.FolderNotFound -> {
                        localState.update { current ->
                            current.copy(
                                editFeedSheet = current.editFeedSheet?.copy(
                                    selectedFolderId = null,
                                    isSubmitting = false,
                                ),
                            )
                        }
                    }

                    null -> {
                        localState.update { current ->
                            current.copy(
                                editFeedSheet = current.editFeedSheet?.copy(isSubmitting = false),
                            )
                        }
                    }
                }
            }
        }
    }

    fun requestUnsubscribeFeed() {
        localState.update { current ->
            val sheet = current.editFeedSheet ?: return@update current
            if (sheet.isSubmitting) return@update current
            current.copy(editFeedSheet = sheet.copy(showUnsubscribeConfirm = true))
        }
    }

    fun dismissUnsubscribeConfirm() {
        localState.update { current ->
            val sheet = current.editFeedSheet ?: return@update current
            current.copy(editFeedSheet = sheet.copy(showUnsubscribeConfirm = false))
        }
    }

    fun confirmUnsubscribeFeed() {
        val sheet = localState.value.editFeedSheet ?: return
        if (sheet.isSubmitting) return
        runFeedUnsubscribe(
            feed = sheet.feed,
            markBusy = { current ->
                current.copy(
                    editFeedSheet = current.editFeedSheet?.copy(
                        isSubmitting = true,
                        showUnsubscribeConfirm = false,
                    ),
                )
            },
            clearSheet = { current -> current.copy(editFeedSheet = null) },
        )
    }

    fun openFeedDiagnostics(feedId: Long) {
        localState.update {
            it.copy(diagnosticsSheet = LocalDiagnosticsSheetState(feedId = feedId))
        }
    }

    fun dismissFeedDiagnostics() {
        if (localState.value.diagnosticsSheet?.isUnsubscribing == true) return
        localState.update { it.copy(diagnosticsSheet = null) }
    }

    fun retryFeed(feedId: Long) {
        if (feedId in feedRepository.inFlightFeedIds.value) return
        val knownTitle = findFeedDisplayTitle(feedId)
        localState.update { current ->
            if (current.diagnosticsSheet?.feedId == feedId) {
                current.copy(diagnosticsSheet = current.diagnosticsSheet.copy(inlineFeedback = null))
            } else {
                current
            }
        }
        viewModelScope.launch {
            val result = feedRepository.syncFeed(feedId)
            val resolvedTitle = findFeedDisplayTitle(feedId).ifBlank { knownTitle }
            when (result) {
                is SyncSingleResult.Updated,
                is SyncSingleResult.NotModified,
                -> {
                    localState.update { current ->
                        current.copy(
                            diagnosticsSheet = if (current.diagnosticsSheet?.feedId == feedId) {
                                null
                            } else {
                                current.diagnosticsSheet
                            },
                            pendingMessage = SubscriptionsSnackbarMessage.FeedRetrySucceeded(
                                id = nextMessageId(),
                                displayTitle = resolvedTitle,
                            ),
                        )
                    }
                }

                is SyncSingleResult.Offline -> {
                    localState.update { current ->
                        if (current.diagnosticsSheet?.feedId == feedId) {
                            current.copy(
                                diagnosticsSheet = current.diagnosticsSheet.copy(
                                    inlineFeedback = DiagnosticRetryFeedback.OFFLINE,
                                ),
                            )
                        } else {
                            current.copy(
                                pendingMessage = SubscriptionsSnackbarMessage.FeedRetryOffline(
                                    id = nextMessageId(),
                                ),
                            )
                        }
                    }
                }

                is SyncSingleResult.Failed -> {
                    localState.update { current ->
                        if (current.diagnosticsSheet?.feedId == feedId) {
                            current.copy(
                                diagnosticsSheet = current.diagnosticsSheet.copy(
                                    inlineFeedback = DiagnosticRetryFeedback.FAILED,
                                ),
                            )
                        } else {
                            current.copy(
                                pendingMessage = SubscriptionsSnackbarMessage.FeedRetryFailed(
                                    id = nextMessageId(),
                                    displayTitle = resolvedTitle,
                                ),
                            )
                        }
                    }
                }

                is SyncSingleResult.NotFound -> {
                    localState.update { current ->
                        if (current.diagnosticsSheet?.feedId == feedId) {
                            current.copy(diagnosticsSheet = null)
                        } else {
                            current
                        }
                    }
                }
            }
        }
    }

    fun requestUnsubscribeDiagnosticFeed() {
        val sheet = uiState.value.diagnosticsSheet ?: return
        if (sheet.isUnsubscribing) return
        localState.update { current ->
            current.copy(
                diagnosticsSheet = current.diagnosticsSheet?.copy(showUnsubscribeConfirm = true),
            )
        }
    }

    fun dismissDiagnosticUnsubscribeConfirm() {
        localState.update { current ->
            current.copy(
                diagnosticsSheet = current.diagnosticsSheet?.copy(showUnsubscribeConfirm = false),
            )
        }
    }

    fun confirmUnsubscribeDiagnosticFeed() {
        val sheet = uiState.value.diagnosticsSheet ?: return
        if (sheet.isUnsubscribing) return
        runFeedUnsubscribe(
            feed = sheet.feed,
            markBusy = { current ->
                current.copy(
                    diagnosticsSheet = current.diagnosticsSheet?.copy(
                        isUnsubscribing = true,
                        showUnsubscribeConfirm = false,
                    ),
                )
            },
            clearSheet = { current -> current.copy(diagnosticsSheet = null) },
        )
    }

    private fun runFeedUnsubscribe(
        feed: Feed,
        markBusy: (LocalSubscriptionsInteractionState) -> LocalSubscriptionsInteractionState,
        clearSheet: (LocalSubscriptionsInteractionState) -> LocalSubscriptionsInteractionState,
    ) {
        viewModelScope.launch {
            localState.update(markBusy)
            var unsubscribed = false
            try {
                unsubscribed = feedRepository.unsubscribeFeed(feed.id)
            } finally {
                localState.update { current ->
                    clearSheet(current).copy(
                        pendingMessage = if (unsubscribed) {
                            SubscriptionsSnackbarMessage.FeedUnsubscribed(
                                id = nextMessageId(),
                                displayTitle = feed.displayTitle,
                            )
                        } else {
                            current.pendingMessage
                        },
                    )
                }
            }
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

    private fun findFeedDisplayTitle(feedId: Long): String {
        val state = uiState.value
        state.failingFeeds.firstOrNull { it.feed.id == feedId }?.let { return it.feed.displayTitle }
        state.folderSections.forEach { section ->
            section.feeds.firstOrNull { it.feed.id == feedId }?.let { return it.feed.displayTitle }
        }
        state.unfiledFeeds.firstOrNull { it.feed.id == feedId }?.let { return it.feed.displayTitle }
        if (state.diagnosticsSheet?.feed?.id == feedId) return state.diagnosticsSheet.feed.displayTitle
        if (state.editFeedSheet?.feed?.id == feedId) return state.editFeedSheet.feed.displayTitle
        return ""
    }

    private fun resolveCollisionTarget(
        feed: Feed,
        feedsByCanonicalUrl: Map<String, Feed>,
    ): Feed? {
        if (feed.lastErrorCode != FeedErrorCode.REDIRECT_COLLISION) return null
        val targetUrl = feed.lastErrorDetail?.takeIf { it.isNotBlank() } ?: return null
        return feedsByCanonicalUrl[targetUrl]?.takeIf { it.id != feed.id }
    }

    private fun nextMessageId(): Long {
        nextMessageId += 1L
        return nextMessageId
    }
}
