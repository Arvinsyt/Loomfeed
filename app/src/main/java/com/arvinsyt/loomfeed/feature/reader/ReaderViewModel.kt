package com.arvinsyt.loomfeed.feature.reader

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.data.UserPreferencesRepository
import com.arvinsyt.loomfeed.core.feed.ArticleBodyBlock
import com.arvinsyt.loomfeed.core.feed.ArticleBodyParser
import com.arvinsyt.loomfeed.core.feed.ArticleFootnote
import com.arvinsyt.loomfeed.core.feed.ParsedArticleBody
import com.arvinsyt.loomfeed.core.model.ArticleImageExporter
import com.arvinsyt.loomfeed.core.model.DispatcherProvider
import com.arvinsyt.loomfeed.core.model.GalleryImage
import com.arvinsyt.loomfeed.core.model.ImageSaveResult
import com.arvinsyt.loomfeed.core.model.ImageShareResult
import com.arvinsyt.loomfeed.core.model.ReaderArticle
import com.arvinsyt.loomfeed.core.model.ReaderFontFamily
import com.arvinsyt.loomfeed.core.model.ReaderQueueItem
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.ReaderThemeOption
import com.arvinsyt.loomfeed.core.model.ReadingProgress
import com.arvinsyt.loomfeed.core.model.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    data class ImageSaved(
        override val id: Long,
    ) : ReaderSnackbarMessage

    @Immutable
    data class ImageCacheMiss(
        override val id: Long,
    ) : ReaderSnackbarMessage

    @Immutable
    data class ImageSaveFailed(
        override val id: Long,
    ) : ReaderSnackbarMessage

    @Immutable
    data class ImageSavePermissionDenied(
        override val id: Long,
    ) : ReaderSnackbarMessage

    @Immutable
    data class ImageShareFailed(
        override val id: Long,
    ) : ReaderSnackbarMessage
}

@Immutable
data class ReaderUiState(
    val article: ReaderArticle? = null,
    val parsedBody: ParsedArticleBody? = null,
    val galleryImages: List<GalleryImage> = emptyList(),
    val isParsingBody: Boolean = false,
    val previousArticle: ReaderQueueItem? = null,
    val nextArticle: ReaderQueueItem? = null,
    val activeFootnote: ArticleFootnote? = null,
    val activeComplexTable: ArticleBodyBlock.ComplexTable? = null,
    val activeImageViewerIndex: Int? = null,
    val contextMenuImage: GalleryImage? = null,
    val isTypographySheetOpen: Boolean = false,
    val readerFontSizeSp: Int = UserPreferences.DEFAULT_READER_FONT_SIZE_SP,
    val readerLineHeight: Float = UserPreferences.DEFAULT_READER_LINE_HEIGHT,
    val readerFontFamily: ReaderFontFamily = ReaderFontFamily.SANS,
    val activeThemeOption: ReaderThemeOption = ReaderThemeOption.SYSTEM,
    val openLinksInCustomTabs: Boolean = true,
    val showDetachedUnstarDialog: Boolean = false,
    val shouldNavigateBack: Boolean = false,
    val pendingMessage: ReaderSnackbarMessage? = null,
    val viewerMessage: ReaderSnackbarMessage? = null,
)

private data class LocalReaderState(
    val article: ReaderArticle? = null,
    val parsedBody: ParsedArticleBody? = null,
    val isParsingBody: Boolean = false,
    val activeFootnote: ArticleFootnote? = null,
    val activeComplexTable: ArticleBodyBlock.ComplexTable? = null,
    val activeImageViewerIndex: Int? = null,
    val contextMenuImage: GalleryImage? = null,
    val isTypographySheetOpen: Boolean = false,
    val showDetachedUnstarDialog: Boolean = false,
    val shouldNavigateBack: Boolean = false,
    val pendingMessage: ReaderSnackbarMessage? = null,
    val viewerMessage: ReaderSnackbarMessage? = null,
) {
    fun clearOverlays(): LocalReaderState = copy(
        activeFootnote = null,
        activeComplexTable = null,
        activeImageViewerIndex = null,
        contextMenuImage = null,
        isTypographySheetOpen = false,
        viewerMessage = null,
        showDetachedUnstarDialog = false,
    )
}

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

private data class PendingReadingProgress(
    val articleId: Long,
    val progress: ReadingProgress,
    val generation: Long,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModel(
    private val initialArticleId: Long,
    private val queueSource: ReaderQueueSource,
    private val feedRepository: FeedRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val articleBodyParser: ArticleBodyParser,
    private val articleImageExporter: ArticleImageExporter,
    private val dispatcherProvider: DispatcherProvider,
    private val onArticleAutoMarkedRead: (Long) -> Unit = {},
) : ViewModel() {

    private var nextMessageId = 0L
    private var parseJob: Job? = null
    private var progressSaveJob: Job? = null
    private val progressGenerations = mutableMapOf<Long, Long>()
    private var pendingProgressUpdate: PendingReadingProgress? = null
    private var hasNonZeroOrPendingProgress = false
    private val progressWriteMutex = Mutex()
    private val progressPersistenceScope = CoroutineScope(SupervisorJob() + dispatcherProvider.io)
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
        userPreferencesRepository.preferences,
    ) { local, activeId, queue, prefs ->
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
        val gallery = local.parsedBody?.galleryImages.orEmpty().map { it.toGalleryImage() }
        val validatedViewerIndex = local.activeImageViewerIndex
            ?.takeIf { gallery.isNotEmpty() }
            ?.coerceIn(0, gallery.lastIndex)
        val validatedComplexTable = local.activeComplexTable?.takeIf { openTable ->
            local.parsedBody?.blocks.orEmpty().containsComplexTable(openTable)
        }
        val validatedContextImage = local.contextMenuImage?.let { menuImage ->
            gallery.getOrNull(menuImage.galleryIndex)
                ?.takeIf { it.imageUrl == menuImage.imageUrl }
                ?: gallery.firstOrNull { it.imageUrl == menuImage.imageUrl }
        }

        ReaderUiState(
            article = activeArticle,
            parsedBody = local.parsedBody,
            galleryImages = gallery,
            isParsingBody = local.isParsingBody,
            previousArticle = previous,
            nextArticle = next,
            activeFootnote = local.activeFootnote,
            activeComplexTable = validatedComplexTable,
            activeImageViewerIndex = validatedViewerIndex,
            contextMenuImage = validatedContextImage,
            isTypographySheetOpen = local.isTypographySheetOpen && activeArticle != null,
            readerFontSizeSp = prefs.readerFontSizeSp,
            readerLineHeight = prefs.readerLineHeight,
            readerFontFamily = prefs.readerFontFamily,
            activeThemeOption = prefs.activeReaderThemeOption,
            openLinksInCustomTabs = prefs.openLinksInCustomTabs,
            showDetachedUnstarDialog = showDetachedDialog,
            shouldNavigateBack = local.shouldNavigateBack,
            pendingMessage = local.pendingMessage,
            viewerMessage = if (validatedViewerIndex != null) local.viewerMessage else null,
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
        val previousArticle = localState.value.article
        if (previousArticle != null &&
            previousArticle.id == article.id &&
            previousArticle.bodyHtml != article.bodyHtml
        ) {
            nextGenerationFor(article.id)
            cancelPendingReadingProgressInternal()
            hasNonZeroOrPendingProgress = false
        } else if (previousArticle?.id != article.id) {
            hasNonZeroOrPendingProgress = article.readingProgress.hasSavedPosition
        }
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
            val base = if (articleChanged) current.clearOverlays() else current
            base.copy(
                article = article,
                parsedBody = if (articleChanged) null else current.parsedBody,
                isParsingBody = needsReparse,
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
        nextGenerationFor(missingId)
        cancelPendingReadingProgressInternal()
        hasNonZeroOrPendingProgress = false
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
                current.clearOverlays().copy(
                    parsedBody = null,
                    isParsingBody = true,
                )
            }
            currentArticleId.value = nextTargetId
        } else {
            pendingNavigation = null
            localState.update { current ->
                current.clearOverlays().copy(
                    article = null,
                    parsedBody = null,
                    isParsingBody = false,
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
        flushPendingReadingProgress()
        val originId = localState.value.article?.id ?: currentArticleId.value
        pendingNavigation = PendingNavigationOrigin(
            originArticleId = originId,
            direction = direction,
        )
        parseJob?.cancel()
        lastParsedKey = null
        localState.update { it.clearOverlays() }
        currentArticleId.value = targetArticleId
    }

    fun openFootnote(footnoteId: String) {
        val footnote = localState.value.parsedBody?.footnotes?.get(footnoteId) ?: return
        localState.update { it.copy(activeFootnote = footnote) }
    }

    fun dismissFootnote() {
        localState.update { it.copy(activeFootnote = null) }
    }

    fun openComplexTable(table: ArticleBodyBlock.ComplexTable) {
        localState.update { it.copy(activeComplexTable = table) }
    }

    fun dismissComplexTable() {
        localState.update { it.copy(activeComplexTable = null) }
    }

    fun openImageViewer(galleryIndex: Int) {
        val gallerySize = uiState.value.galleryImages.size
        if (gallerySize == 0 || galleryIndex < 0) return
        localState.update {
            it.copy(
                activeImageViewerIndex = galleryIndex.coerceIn(0, gallerySize - 1),
                contextMenuImage = null,
            )
        }
    }

    fun dismissImageViewer() {
        localState.update {
            it.copy(
                activeImageViewerIndex = null,
                viewerMessage = null,
            )
        }
    }

    fun openImageContextMenu(image: GalleryImage) {
        localState.update { it.copy(contextMenuImage = image) }
    }

    fun dismissImageContextMenu() {
        localState.update { it.copy(contextMenuImage = null) }
    }

    fun viewContextMenuImage() {
        val target = uiState.value.contextMenuImage ?: return
        openImageViewer(target.galleryIndex)
    }

    fun saveImage(imageUrl: String) {
        localState.update { it.copy(contextMenuImage = null) }
        viewModelScope.launch {
            val message = when (articleImageExporter.saveImageToGallery(imageUrl)) {
                is ImageSaveResult.Saved -> ReaderSnackbarMessage.ImageSaved(nextMessageId())
                ImageSaveResult.CacheMiss -> ReaderSnackbarMessage.ImageCacheMiss(nextMessageId())
                ImageSaveResult.Failed -> ReaderSnackbarMessage.ImageSaveFailed(nextMessageId())
            }
            emitImageFeedbackMessage(message)
        }
    }

    fun onSaveImagePermissionDenied() {
        localState.update { it.copy(contextMenuImage = null) }
        emitImageFeedbackMessage(ReaderSnackbarMessage.ImageSavePermissionDenied(nextMessageId()))
    }

    fun shareImage(imageUrl: String) {
        localState.update { it.copy(contextMenuImage = null) }
        viewModelScope.launch {
            val message = when (articleImageExporter.shareImage(imageUrl)) {
                ImageShareResult.Launched -> null
                ImageShareResult.CacheMiss -> ReaderSnackbarMessage.ImageCacheMiss(nextMessageId())
                ImageShareResult.Failed -> ReaderSnackbarMessage.ImageShareFailed(nextMessageId())
            }
            if (message != null) {
                emitImageFeedbackMessage(message)
            }
        }
    }

    private fun emitImageFeedbackMessage(message: ReaderSnackbarMessage) {
        val viewerIsVisible = uiState.value.activeImageViewerIndex != null
        localState.update { current ->
            if (viewerIsVisible) {
                current.copy(viewerMessage = message)
            } else {
                current.copy(pendingMessage = message)
            }
        }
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

    fun toggleReadStatus() {
        val current = uiState.value.article ?: return
        viewModelScope.launch {
            feedRepository.setArticleReadStatus(current.id, isRead = !current.isRead)
        }
    }

    fun openTypographySheet() {
        if (localState.value.article == null) return
        localState.update { it.copy(isTypographySheetOpen = true) }
    }

    fun dismissTypographySheet() {
        localState.update { it.copy(isTypographySheetOpen = false) }
    }

    fun setReaderFontSizeSp(fontSizeSp: Int) {
        viewModelScope.launch {
            userPreferencesRepository.setReaderFontSizeSp(fontSizeSp)
        }
    }

    fun setReaderLineHeight(lineHeight: Float) {
        viewModelScope.launch {
            userPreferencesRepository.setReaderLineHeight(lineHeight)
        }
    }

    fun setReaderFontFamily(fontFamily: ReaderFontFamily) {
        viewModelScope.launch {
            userPreferencesRepository.setReaderFontFamily(fontFamily)
        }
    }

    fun selectReaderThemeOption(option: ReaderThemeOption) {
        viewModelScope.launch {
            userPreferencesRepository.selectReaderThemeOption(option)
        }
    }

    fun onReadingPositionChanged(
        blockIndex: Int,
        blockOffsetFraction: Float,
    ) {
        val articleId = localState.value.article?.id ?: return
        val normalized = ReadingProgress(
            blockIndex = blockIndex,
            blockOffsetFraction = blockOffsetFraction,
        ).normalized()
        val generation = nextGenerationFor(articleId)
        pendingProgressUpdate = PendingReadingProgress(
            articleId = articleId,
            progress = normalized,
            generation = generation,
        )
        hasNonZeroOrPendingProgress = hasNonZeroOrPendingProgress || normalized.hasSavedPosition
        progressSaveJob?.cancel()
        progressSaveJob = viewModelScope.launch {
            delay(READING_PROGRESS_DEBOUNCE_MS)
            persistPendingProgress(expectedArticleId = articleId, expectedGeneration = generation)
        }
    }

    fun onCancelPendingReadingProgress() {
        val pending = pendingProgressUpdate ?: return
        val currentId = localState.value.article?.id ?: return
        if (pending.articleId != currentId) return
        nextGenerationFor(currentId)
        cancelPendingReadingProgressInternal()
        hasNonZeroOrPendingProgress = localState.value.article?.readingProgress?.hasSavedPosition == true
    }

    fun onReachedReadingBoundary() {
        val article = localState.value.article ?: return
        val shouldClear = article.readingProgress.hasSavedPosition || hasNonZeroOrPendingProgress
        val generation = nextGenerationFor(article.id)
        cancelPendingReadingProgressInternal()
        hasNonZeroOrPendingProgress = false
        if (shouldClear) {
            enqueueSerializedProgressWrite(
                articleId = article.id,
                progress = ReadingProgress.ZERO,
                generation = generation,
            )
        }
    }

    fun flushPendingReadingProgress() {
        val pending = pendingProgressUpdate ?: return
        cancelPendingReadingProgressInternal()
        enqueueSerializedProgressWrite(
            articleId = pending.articleId,
            progress = pending.progress,
            generation = pending.generation,
        )
    }

    override fun onCleared() {
        flushPendingReadingProgress()
        super.onCleared()
    }

    private fun persistPendingProgress(
        expectedArticleId: Long,
        expectedGeneration: Long,
    ) {
        val pending = pendingProgressUpdate ?: return
        if (pending.articleId != expectedArticleId || pending.generation != expectedGeneration) return
        pendingProgressUpdate = null
        enqueueSerializedProgressWrite(
            articleId = pending.articleId,
            progress = pending.progress,
            generation = pending.generation,
        )
    }

    private fun enqueueSerializedProgressWrite(
        articleId: Long,
        progress: ReadingProgress,
        generation: Long,
    ) {
        progressPersistenceScope.launch {
            progressWriteMutex.withLock {
                val latestGeneration = synchronized(progressGenerations) {
                    progressGenerations[articleId] ?: 0L
                }
                if (generation != latestGeneration && progress.hasSavedPosition) {
                    return@withLock
                }
                feedRepository.updateArticleReadingProgress(articleId, progress)
            }
        }
    }

    private fun nextGenerationFor(articleId: Long): Long = synchronized(progressGenerations) {
        val next = (progressGenerations[articleId] ?: 0L) + 1L
        progressGenerations[articleId] = next
        next
    }

    private fun cancelPendingReadingProgressInternal() {
        progressSaveJob?.cancel()
        progressSaveJob = null
        pendingProgressUpdate = null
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

    fun onMessageShown(id: Long) {
        localState.update { current ->
            if (current.pendingMessage?.id == id) {
                current.copy(pendingMessage = null)
            } else {
                current
            }
        }
    }

    fun onViewerMessageShown(id: Long) {
        localState.update { current ->
            if (current.viewerMessage?.id == id) {
                current.copy(viewerMessage = null)
            } else {
                current
            }
        }
    }

    private fun nextMessageId(): Long {
        nextMessageId += 1L
        return nextMessageId
    }

    private companion object {
        const val READING_PROGRESS_DEBOUNCE_MS = 500L
    }
}

internal fun ArticleBodyBlock.ImageBlock.toGalleryImage(): GalleryImage = GalleryImage(
    imageUrl = imageUrl,
    alt = alt,
    caption = caption,
    linkUrl = linkUrl,
    galleryIndex = galleryIndex,
)

private fun List<ArticleBodyBlock>.containsComplexTable(
    target: ArticleBodyBlock.ComplexTable,
): Boolean = any { block ->
    when (block) {
        is ArticleBodyBlock.ComplexTable -> block == target
        is ArticleBodyBlock.Blockquote -> block.blocks.containsComplexTable(target)
        else -> false
    }
}
