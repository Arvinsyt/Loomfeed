package com.arvinsyt.loomfeed.feature.reader

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.feed.ArticleBodyParser
import com.arvinsyt.loomfeed.core.feed.ArticleFootnote
import com.arvinsyt.loomfeed.core.feed.ParsedArticleBody
import com.arvinsyt.loomfeed.core.model.ReaderArticle
import com.arvinsyt.loomfeed.core.model.ReaderQueueItem
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
sealed interface ReaderSnackbarMessage {
    val id: Long

    @Immutable
    data class CodeCopied(
        override val id: Long,
    ) : ReaderSnackbarMessage

    @Immutable
    data class DetachedArticleRemoved(
        override val id: Long,
    ) : ReaderSnackbarMessage

    @Immutable
    data class ComplexTableNoOriginalLink(
        override val id: Long,
    ) : ReaderSnackbarMessage
}

@Immutable
data class ReaderUiState(
    val article: ReaderArticle? = null,
    val parsedBody: ParsedArticleBody? = null,
    val isParsingBody: Boolean = false,
    val previousArticle: ReaderQueueItem? = null,
    val nextArticle: ReaderQueueItem? = null,
    val activeFootnote: ArticleFootnote? = null,
    val showDetachedUnstarDialog: Boolean = false,
    val shouldNavigateBack: Boolean = false,
    val pendingMessage: ReaderSnackbarMessage? = null,
)

private data class LocalReaderState(
    val article: ReaderArticle? = null,
    val parsedBody: ParsedArticleBody? = null,
    val isParsingBody: Boolean = false,
    val activeFootnote: ArticleFootnote? = null,
    val showDetachedUnstarDialog: Boolean = false,
    val shouldNavigateBack: Boolean = false,
    val pendingMessage: ReaderSnackbarMessage? = null,
)

private data class ParsedBodyKey(
    val articleId: Long,
    val bodyHtml: String,
    val baseUrl: String?,
)

private enum class NavigationDirection {
    PREVIOUS,
    NEXT,
}

private data class PendingNavigationOrigin(
    val originArticleId: Long,
    val direction: NavigationDirection,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModel(
    private val initialArticleId: Long,
    private val queueSource: ReaderQueueSource,
    private val feedRepository: FeedRepository,
    private val articleBodyParser: ArticleBodyParser,
    private val onArticleAutoMarkedRead: (Long) -> Unit = {},
) : ViewModel() {

    private var nextMessageId = 0L
    private var parseJob: Job? = null
    private var lastParsedKey: ParsedBodyKey? = null
    private var pendingNavigation: PendingNavigationOrigin? = null
    private val autoMarkedReadIds = mutableSetOf<Long>()

    private val currentArticleId = MutableStateFlow(initialArticleId)
    private val queueSnapshot = MutableStateFlow<List<ReaderQueueItem>?>(null)
    private val localState = MutableStateFlow(LocalReaderState())

    val uiState: StateFlow<ReaderUiState> = combine(
        localState,
        currentArticleId,
        queueSnapshot,
    ) { local, activeId, queue ->
        val resolvedQueue = queue.orEmpty()
        val currentIndex = resolvedQueue.indexOfFirst { it.articleId == activeId }
        val previous = if (currentIndex > 0) resolvedQueue[currentIndex - 1] else null
        val next = if (currentIndex >= 0 && currentIndex + 1 < resolvedQueue.size) {
            resolvedQueue[currentIndex + 1]
        } else {
            null
        }
        val activeArticle = local.article
        val showDetachedDialog = local.showDetachedUnstarDialog &&
            activeArticle != null &&
            activeArticle.isDetached &&
            activeArticle.isStarred

        ReaderUiState(
            article = activeArticle,
            parsedBody = local.parsedBody,
            isParsingBody = local.isParsingBody,
            previousArticle = previous,
            nextArticle = next,
            activeFootnote = local.activeFootnote,
            showDetachedUnstarDialog = showDetachedDialog,
            shouldNavigateBack = local.shouldNavigateBack,
            pendingMessage = local.pendingMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ReaderUiState(),
    )

    init {
        viewModelScope.launch {
            val loadedQueue = feedRepository.getReaderQueue(
                source = queueSource,
                anchorArticleId = initialArticleId,
            )
            queueSnapshot.value = loadedQueue
        }

        viewModelScope.launch {
            currentArticleId
                .flatMapLatest { articleId ->
                    feedRepository.observeReaderArticle(articleId).map { articleId to it }
                }
                .collect { (observedId, article) ->
                    if (observedId != currentArticleId.value) return@collect
                    if (article != null) {
                        onArticleLoaded(article)
                    } else {
                        onCurrentArticleMissing(observedId)
                    }
                }
        }
    }

    private fun onArticleLoaded(article: ReaderArticle) {
        pendingNavigation = null
        if (autoMarkedReadIds.add(article.id) && !article.isRead) {
            onArticleAutoMarkedRead(article.id)
            viewModelScope.launch {
                feedRepository.setArticleReadStatus(article.id, isRead = true)
            }
        }

        queueSnapshot.update { existing ->
            existing?.map { item ->
                if (item.articleId == article.id && item.title != article.title) {
                    item.copy(title = article.title)
                } else {
                    item
                }
            }
        }

        val parseBaseUrl = article.canonicalLink ?: article.feedSiteUrl
        val key = ParsedBodyKey(
            articleId = article.id,
            bodyHtml = article.bodyHtml,
            baseUrl = parseBaseUrl,
        )
        val needsReparse = lastParsedKey != key || localState.value.parsedBody == null
        localState.update { current ->
            val articleChanged = current.article?.id != article.id
            current.copy(
                article = article,
                parsedBody = if (articleChanged) null else current.parsedBody,
                isParsingBody = needsReparse,
                activeFootnote = if (articleChanged) null else current.activeFootnote,
                showDetachedUnstarDialog = if (articleChanged) false else current.showDetachedUnstarDialog,
            )
        }

        if (needsReparse) {
            lastParsedKey = key
            parseJob?.cancel()
            parseJob = viewModelScope.launch {
                var parsedResult: ParsedArticleBody? = null
                try {
                    parsedResult = articleBodyParser.parse(
                        articleId = article.id,
                        bodyHtml = article.bodyHtml,
                        baseUrl = parseBaseUrl,
                    )
                } finally {
                    if (currentArticleId.value == article.id && lastParsedKey == key) {
                        localState.update { current ->
                            val resolvedBody = parsedResult ?: current.parsedBody
                            val refreshedFootnote = current.activeFootnote?.id?.let { id ->
                                resolvedBody?.footnotes?.get(id)
                            }
                            current.copy(
                                parsedBody = resolvedBody,
                                isParsingBody = false,
                                activeFootnote = refreshedFootnote,
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun onCurrentArticleMissing(missingId: Long) {
        val currentQueue = queueSnapshot.filterNotNull().first()
        val removedIndex = currentQueue.indexOfFirst { it.articleId == missingId }
        val remainingQueue = currentQueue.filterNot { it.articleId == missingId }
        queueSnapshot.value = remainingQueue
        parseJob?.cancel()
        lastParsedKey = null

        val navigation = pendingNavigation
        val candidateTarget = when (navigation?.direction) {
            NavigationDirection.PREVIOUS -> {
                if (removedIndex > 0) remainingQueue.getOrNull(removedIndex - 1) else null
            }

            NavigationDirection.NEXT, null -> {
                if (removedIndex >= 0 && removedIndex < remainingQueue.size) {
                    remainingQueue[removedIndex]
                } else {
                    null
                }
            }
        }

        val fallbackOrigin = navigation?.originArticleId
            ?.takeIf { originId -> remainingQueue.any { it.articleId == originId } }
        val nextTargetId = candidateTarget?.articleId ?: fallbackOrigin

        if (nextTargetId != null) {
            if (candidateTarget == null) {
                pendingNavigation = null
            }
            localState.update { current ->
                current.copy(
                    parsedBody = null,
                    isParsingBody = true,
                    activeFootnote = null,
                    showDetachedUnstarDialog = false,
                )
            }
            currentArticleId.value = nextTargetId
        } else {
            pendingNavigation = null
            localState.update { current ->
                current.copy(
                    article = null,
                    parsedBody = null,
                    isParsingBody = false,
                    activeFootnote = null,
                    showDetachedUnstarDialog = false,
                    shouldNavigateBack = true,
                )
            }
        }
    }

    fun navigateToPrevious() {
        val previous = uiState.value.previousArticle ?: return
        switchToArticle(
            targetArticleId = previous.articleId,
            direction = NavigationDirection.PREVIOUS,
        )
    }

    fun navigateToNext() {
        val next = uiState.value.nextArticle ?: return
        switchToArticle(
            targetArticleId = next.articleId,
            direction = NavigationDirection.NEXT,
        )
    }

    private fun switchToArticle(
        targetArticleId: Long,
        direction: NavigationDirection,
    ) {
        if (targetArticleId == currentArticleId.value) return
        val originId = localState.value.article?.id ?: currentArticleId.value
        pendingNavigation = PendingNavigationOrigin(
            originArticleId = originId,
            direction = direction,
        )
        parseJob?.cancel()
        lastParsedKey = null
        localState.update { current ->
            current.copy(
                activeFootnote = null,
                showDetachedUnstarDialog = false,
            )
        }
        currentArticleId.value = targetArticleId
    }

    fun openFootnote(footnoteId: String) {
        val footnote = localState.value.parsedBody?.footnotes?.get(footnoteId) ?: return
        localState.update { it.copy(activeFootnote = footnote) }
    }

    fun dismissFootnote() {
        localState.update { it.copy(activeFootnote = null) }
    }

    fun requestToggleStarred() {
        val current = uiState.value.article ?: return
        if (current.isDetached && current.isStarred) {
            localState.update { it.copy(showDetachedUnstarDialog = true) }
            return
        }
        viewModelScope.launch {
            feedRepository.setArticleStarredStatus(current.id, isStarred = !current.isStarred)
        }
    }

    fun dismissDetachedUnstarDialog() {
        localState.update { it.copy(showDetachedUnstarDialog = false) }
    }

    fun confirmUnstarDetachedArticle() {
        val currentUi = uiState.value
        if (!currentUi.showDetachedUnstarDialog) return
        val target = currentUi.article ?: return
        localState.update { it.copy(showDetachedUnstarDialog = false) }
        viewModelScope.launch {
            val deleted = feedRepository.deleteDetachedArticle(target.id)
            if (deleted) {
                localState.update {
                    it.copy(
                        pendingMessage = ReaderSnackbarMessage.DetachedArticleRemoved(
                            id = nextMessageId(),
                        ),
                    )
                }
            }
        }
    }

    fun onCodeCopied() {
        localState.update {
            it.copy(pendingMessage = ReaderSnackbarMessage.CodeCopied(nextMessageId()))
        }
    }

    fun onComplexTableWithoutOriginalLink() {
        localState.update {
            it.copy(pendingMessage = ReaderSnackbarMessage.ComplexTableNoOriginalLink(nextMessageId()))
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
