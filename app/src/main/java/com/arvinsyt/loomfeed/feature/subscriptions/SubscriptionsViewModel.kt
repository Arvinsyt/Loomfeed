package com.arvinsyt.loomfeed.feature.subscriptions

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDirectoryItem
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
    data class FeedSyncRetriedSuccess(
        override val id: Long,
        val displayTitle: String,
    ) : SubscriptionsSnackbarMessage

    @Immutable
    data class FeedSyncRetriedFailed(
        override val id: Long,
        val displayTitle: String,
    ) : SubscriptionsSnackbarMessage

    @Immutable
    data class OfflineRetryBlocked(
        override val id: Long,
    ) : SubscriptionsSnackbarMessage
}

@Immutable
data class SubscriptionsUiState(
    val isInitialLoadComplete: Boolean = true,
    val folders: List<Folder> = emptyList(),
    val folderSections: List<FolderDirectorySection> = emptyList(),
    val unfiledFeeds: List<FeedDirectoryItem> = emptyList(),
    val inFlightFeedIds: Set<Long> = emptySet(),
    val folderEditorDialog: FolderEditorDialogState? = null,
    val deleteFolderDialog: DeleteFolderDialogState? = null,
    val editFeedSheet: EditFeedSheetState? = null,
    val pendingMessage: SubscriptionsSnackbarMessage? = null,
) {
    val hasAnyDirectoryContent: Boolean
        get() = folderSections.isNotEmpty() || unfiledFeeds.isNotEmpty()
}

private data class LocalSubscriptionsInteractionState(
    val folderEditorDialog: FolderEditorDialogState? = null,
    val deleteFolderDialog: DeleteFolderDialogState? = null,
    val editFeedSheet: EditFeedSheetState? = null,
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
    ) { local, folders, feedsWithCounts, inFlightFeedIds ->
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
        SubscriptionsUiState(
            isInitialLoadComplete = true,
            folders = folders,
            folderSections = sections,
            unfiledFeeds = unfiled,
            inFlightFeedIds = inFlightFeedIds,
            folderEditorDialog = local.folderEditorDialog,
            deleteFolderDialog = local.deleteFolderDialog,
            editFeedSheet = editSheet,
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
        val sheet = localState.value.editFeedSheet ?: return
        if (sheet.isSubmitting) return

        viewModelScope.launch {
            localState.update { current ->
                current.copy(editFeedSheet = current.editFeedSheet?.copy(isSubmitting = true))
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

                    UpdateFeedResult.FolderNotFound,
                    null,
                    -> {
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
        val displayTitle = sheet.feed.displayTitle

        viewModelScope.launch {
            localState.update { current ->
                current.copy(
                    editFeedSheet = current.editFeedSheet?.copy(
                        isSubmitting = true,
                        showUnsubscribeConfirm = false,
                    ),
                )
            }
            var unsubscribed = false
            try {
                unsubscribed = feedRepository.unsubscribeFeed(sheet.feed.id)
            } finally {
                localState.update { current ->
                    current.copy(
                        editFeedSheet = null,
                        pendingMessage = if (unsubscribed) {
                            SubscriptionsSnackbarMessage.FeedUnsubscribed(
                                id = nextMessageId(),
                                displayTitle = displayTitle,
                            )
                        } else {
                            current.pendingMessage
                        },
                    )
                }
            }
        }
    }

    fun retrySyncFeed(feed: Feed) {
        viewModelScope.launch {
            val result = feedRepository.syncFeed(feed.id)
            val message = when (result) {
                is SyncSingleResult.Offline -> SubscriptionsSnackbarMessage.OfflineRetryBlocked(nextMessageId())
                is SyncSingleResult.Updated,
                is SyncSingleResult.NotModified,
                -> SubscriptionsSnackbarMessage.FeedSyncRetriedSuccess(
                    id = nextMessageId(),
                    displayTitle = feed.displayTitle,
                )

                is SyncSingleResult.Failed -> SubscriptionsSnackbarMessage.FeedSyncRetriedFailed(
                    id = nextMessageId(),
                    displayTitle = feed.displayTitle,
                )

                is SyncSingleResult.NotFound -> null
            }
            if (message != null) {
                localState.update { it.copy(pendingMessage = message) }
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

    private fun nextMessageId(): Long {
        nextMessageId += 1L
        return nextMessageId
    }
}
