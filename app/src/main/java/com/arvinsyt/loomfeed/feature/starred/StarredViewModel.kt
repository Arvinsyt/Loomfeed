package com.arvinsyt.loomfeed.feature.starred

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
sealed interface StarredSnackbarMessage {
    val id: Long

    @Immutable
    data class DetachedArticleRemoved(
        override val id: Long,
    ) : StarredSnackbarMessage
}

@Immutable
data class StarredUiState(
    val isInitialLoadComplete: Boolean = true,
    val starredCount: Int = 0,
    val contextMenuArticle: ArticleListItem? = null,
    val pendingDetachedUnstarArticle: ArticleListItem? = null,
    val pendingMessage: StarredSnackbarMessage? = null,
) {
    val hasStarredArticles: Boolean
        get() = starredCount > 0
}

private data class LocalStarredInteractionState(
    val contextMenuArticle: ArticleListItem? = null,
    val pendingDetachedUnstarArticle: ArticleListItem? = null,
    val pendingMessage: StarredSnackbarMessage? = null,
)

class StarredViewModel(
    private val feedRepository: FeedRepository,
) : ViewModel() {

    private var nextMessageId = 0L
    private val localState = MutableStateFlow(LocalStarredInteractionState())

    val articles: Flow<PagingData<ArticleListItem>> = feedRepository
        .observePagedStarredArticles()
        .cachedIn(viewModelScope)

    val uiState: StateFlow<StarredUiState> = combine(
        localState,
        feedRepository.observeStarredCount(),
    ) { local, starredCount ->
        StarredUiState(
            isInitialLoadComplete = true,
            starredCount = starredCount,
            contextMenuArticle = local.contextMenuArticle,
            pendingDetachedUnstarArticle = local.pendingDetachedUnstarArticle,
            pendingMessage = local.pendingMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = StarredUiState(isInitialLoadComplete = false),
    )

    fun onArticleClick(article: ArticleListItem) {
        if (article.isRead) return
        viewModelScope.launch {
            feedRepository.setArticleReadStatus(article.id, isRead = true)
        }
    }

    fun toggleArticleReadStatus(article: ArticleListItem) {
        viewModelScope.launch {
            feedRepository.setArticleReadStatus(article.id, isRead = !article.isRead)
        }
    }

    fun requestToggleStarred(article: ArticleListItem) {
        if (article.isStarred && article.isDetached) {
            localState.update { it.copy(pendingDetachedUnstarArticle = article) }
            return
        }
        viewModelScope.launch {
            feedRepository.setArticleStarredStatus(article.id, isStarred = !article.isStarred)
        }
    }

    fun dismissDetachedUnstarDialog() {
        localState.update { it.copy(pendingDetachedUnstarArticle = null) }
    }

    fun confirmUnstarDetachedArticle() {
        val target = localState.value.pendingDetachedUnstarArticle ?: return
        localState.update { it.copy(pendingDetachedUnstarArticle = null) }
        viewModelScope.launch {
            val deleted = feedRepository.deleteDetachedArticle(target.id)
            if (deleted) {
                localState.update {
                    it.copy(
                        pendingMessage = StarredSnackbarMessage.DetachedArticleRemoved(
                            id = nextMessageId(),
                        ),
                    )
                }
            }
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
        requestToggleStarred(article)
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
