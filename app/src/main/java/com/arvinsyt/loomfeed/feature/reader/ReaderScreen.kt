package com.arvinsyt.loomfeed.feature.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LocalReduceMotion
import com.arvinsyt.loomfeed.core.designsystem.LocalTalkBackEnabled
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedScreenPreviews
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.designsystem.resolveAccessibleSnackbarDuration
import com.arvinsyt.loomfeed.core.feed.ArticleBodyBlock
import com.arvinsyt.loomfeed.core.feed.ArticleBodyParser
import com.arvinsyt.loomfeed.core.feed.RichText
import com.arvinsyt.loomfeed.core.feed.UrlNormalizer
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.GalleryImage
import com.arvinsyt.loomfeed.core.model.ReaderArticle
import com.arvinsyt.loomfeed.core.model.ReaderFontFamily
import com.arvinsyt.loomfeed.core.model.ReaderQueueItem
import com.arvinsyt.loomfeed.core.model.ReaderThemeOption
import com.arvinsyt.loomfeed.core.ui.ArticleImageContextMenuSheet
import com.arvinsyt.loomfeed.core.ui.DetachedUnstarConfirmDialog
import com.arvinsyt.loomfeed.core.ui.FeedFaviconOrMonogram
import com.arvinsyt.loomfeed.core.ui.FullscreenImageViewerDialog
import com.arvinsyt.loomfeed.core.ui.ReaderTypographyBottomSheet
import com.arvinsyt.loomfeed.core.ui.formatRelativeTime
import com.arvinsyt.loomfeed.core.ui.insertUrlSoftBreaks
import com.arvinsyt.loomfeed.core.ui.toComposeFontFamily
import kotlin.math.roundToInt

@Immutable
data class ReaderScreenCallbacks(
    val onNavigateBack: () -> Unit = {},
    val onToggleReadStatus: () -> Unit = {},
    val onToggleStarred: () -> Unit = {},
    val onOpenTypographySheet: () -> Unit = {},
    val onDismissTypographySheet: () -> Unit = {},
    val onSelectFontSizeSp: (Int) -> Unit = {},
    val onSelectLineHeight: (Float) -> Unit = {},
    val onSelectFontFamily: (ReaderFontFamily) -> Unit = {},
    val onSelectThemeOption: (ReaderThemeOption) -> Unit = {},
    val onReadingPositionChanged: (Int, Float) -> Unit = { _, _ -> },
    val onCancelPendingReadingProgress: () -> Unit = {},
    val onReachedReadingBoundary: () -> Unit = {},
    val onFlushReadingProgress: () -> Unit = {},
    val onShareArticle: (ReaderArticle) -> Unit = {},
    val onOpenLink: (String) -> Unit = {},
    val onOpenFootnote: (String) -> Unit = {},
    val onDismissFootnote: () -> Unit = {},
    val onNavigatePrevious: () -> Unit = {},
    val onNavigateNext: () -> Unit = {},
    val onCodeCopied: () -> Unit = {},
    val onOpenComplexTable: (ArticleBodyBlock.ComplexTable) -> Unit = {},
    val onDismissComplexTable: () -> Unit = {},
    val onOpenImage: (Int) -> Unit = {},
    val onDismissImageViewer: () -> Unit = {},
    val onLongPressImage: (GalleryImage) -> Unit = {},
    val onDismissImageContextMenu: () -> Unit = {},
    val onViewContextMenuImage: () -> Unit = {},
    val onSaveImage: (String) -> Unit = {},
    val onShareImage: (String) -> Unit = {},
    val onConfirmUnstarDetached: () -> Unit = {},
    val onDismissUnstarDetached: () -> Unit = {},
    val onMessageShown: (Long) -> Unit = {},
    val onViewerMessageShown: (Long) -> Unit = {},
)

private data class ScrollProgressSnapshot(
    val isScrolling: Boolean,
    val firstVisibleItemIndex: Int,
    val firstVisibleItemScrollOffset: Int,
    val firstVisibleItemSize: Int,
    val isAtTop: Boolean,
    val isAtEnd: Boolean,
)

private data class TypographyAnchor(
    val itemIndex: Int = 0,
    val offsetFraction: Float = 0f,
) {
    val hasPosition: Boolean
        get() = itemIndex > 0 || offsetFraction > 0f
}

private data class ReaderTypographyConfig(
    val fontSizeSp: Int,
    val lineHeight: Float,
    val fontFamily: ReaderFontFamily,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReaderScreen(
    uiState: ReaderUiState,
    nowEpochMillis: Long,
    callbacks: ReaderScreenCallbacks,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    val talkBackEnabled = LocalTalkBackEnabled.current
    val colorScheme = MaterialTheme.colorScheme
    val motionScheme = MaterialTheme.motionScheme
    val snackbarHostState = remember { SnackbarHostState() }
    val currentCallbacks by rememberUpdatedState(callbacks)

    LaunchedEffect(uiState.shouldNavigateBack) {
        if (uiState.shouldNavigateBack) {
            currentCallbacks.onNavigateBack()
        }
    }

    val isViewerOpen = uiState.activeImageViewerIndex != null && uiState.galleryImages.isNotEmpty()
    val messageText = uiState.pendingMessage?.let { formatReaderSnackbarMessage(it) }
    LaunchedEffect(uiState.pendingMessage?.id, isViewerOpen) {
        val message = uiState.pendingMessage
        if (!isViewerOpen && message != null && messageText != null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = messageText,
                duration = resolveAccessibleSnackbarDuration(
                    hasAction = false,
                    talkBackEnabled = talkBackEnabled,
                ),
            )
            currentCallbacks.onMessageShown(message.id)
        }
    }

    val activeArticle = uiState.article
    val listState = key(activeArticle?.id) { rememberLazyListState() }
    val hostView = LocalView.current
    val readerBodyFocusRequester = remember(activeArticle?.id) { FocusRequester() }
    val blockFocusRequesters = remember(activeArticle?.id) { mutableMapOf<Int, FocusRequester>() }
    var lastFootnoteBlockIndex by remember(activeArticle?.id) { mutableStateOf<Int?>(null) }
    var hadActiveFootnote by remember(activeArticle?.id) { mutableStateOf(false) }

    LaunchedEffect(activeArticle?.id, uiState.activeFootnote) {
        if (uiState.activeFootnote != null) {
            hadActiveFootnote = true
        } else if (hadActiveFootnote) {
            hadActiveFootnote = false
            // Wait for the dismissed ModalBottomSheet dialog window to return window focus to the host Activity
            var waitedFrames = 0
            while (!hostView.hasWindowFocus() && waitedFrames < WINDOW_FOCUS_WAIT_MAX_FRAMES) {
                withFrameNanos { }
                waitedFrames += 1
            }
            withFrameNanos { }
            val targetRequester = lastFootnoteBlockIndex?.let { blockFocusRequesters[it] }
            lastFootnoteBlockIndex = null
            val focusedBlock = targetRequester != null && runCatching {
                targetRequester.requestFocus()
                true
            }.getOrDefault(false)
            if (!focusedBlock) {
                runCatching { readerBodyFocusRequester.requestFocus() }
            }
        }
    }
    val isScrolledAway by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > TOP_BAR_ELEVATE_OFFSET_PX
        }
    }
    val isAtTop by remember(listState) {
        derivedStateOf { listState.isAtReaderTop() }
    }
    val isAtEnd by remember(listState) {
        derivedStateOf { listState.isAtReaderEnd() }
    }

    val hideThresholdPx = with(density) { TOOLBAR_HIDE_SCROLL_THRESHOLD.toPx() }
    val revealThresholdPx = with(density) { TOOLBAR_REVEAL_SCROLL_THRESHOLD.toPx() }
    val toolbarTracker = remember(activeArticle?.id, hideThresholdPx, revealThresholdPx) {
        ReaderToolbarScrollTracker(
            hideThresholdPx = hideThresholdPx,
            revealThresholdPx = revealThresholdPx,
        )
    }
    var toolbarVisible by remember(activeArticle?.id) { mutableStateOf(true) }

    LaunchedEffect(activeArticle?.id, isAtTop, isAtEnd, talkBackEnabled) {
        toolbarVisible = toolbarTracker.onBoundaryChanged(
            atTop = isAtTop,
            atEnd = isAtEnd,
            talkBackEnabled = talkBackEnabled,
        )
    }

    val currentIsAtTop by rememberUpdatedState(isAtTop)
    val currentIsAtEnd by rememberUpdatedState(isAtEnd)
    val currentTalkBackEnabled by rememberUpdatedState(talkBackEnabled)
    val toolbarNestedScrollConnection = remember(toolbarTracker) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (consumed.y != 0f) {
                    toolbarVisible = toolbarTracker.onVerticalScrollDelta(
                        contentDeltaDownPx = -consumed.y,
                        atTop = currentIsAtTop,
                        atEnd = currentIsAtEnd,
                        talkBackEnabled = currentTalkBackEnabled,
                    )
                }
                return Offset.Zero
            }
        }
    }

    // Reading Progress silent restore & live typography anchor preservation
    var restoredBodyKey by remember(activeArticle?.id) { mutableStateOf<String?>(null) }
    var hasUserScrolled by remember(activeArticle?.id, activeArticle?.bodyHtml) { mutableStateOf(false) }
    var isRestoringOrAdjusting by remember(activeArticle?.id) { mutableStateOf(false) }
    var latestAnchor by remember(activeArticle?.id) { mutableStateOf(TypographyAnchor()) }

    val currentTypography = ReaderTypographyConfig(
        fontSizeSp = uiState.readerFontSizeSp,
        lineHeight = uiState.readerLineHeight,
        fontFamily = uiState.readerFontFamily,
    )
    var settledTypography by remember(activeArticle?.id) { mutableStateOf(currentTypography) }

    LaunchedEffect(activeArticle?.id, activeArticle?.bodyHtml, uiState.parsedBody, uiState.isParsingBody) {
        val article = activeArticle ?: return@LaunchedEffect
        val parsed = uiState.parsedBody ?: return@LaunchedEffect
        if (uiState.isParsingBody) return@LaunchedEffect
        val bodyKey = article.bodyHtml
        if (restoredBodyKey == bodyKey) return@LaunchedEffect

        val previousRestoredKey = restoredBodyKey
        val blocks = parsed.blocks
        val saved = article.readingProgress
        if (saved.hasSavedPosition && blocks.isNotEmpty()) {
            isRestoringOrAdjusting = true
            try {
                val targetLazyIndex = (1 + saved.blockIndex).coerceIn(1, blocks.size)
                listState.scrollToItem(targetLazyIndex, 0)
                if (saved.blockOffsetFraction > 0f) {
                    withFrameNanos { }
                    val measuredHeight = listState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.index == targetLazyIndex }
                        ?.size ?: 0
                    if (measuredHeight > 0) {
                        val pixelOffset = (measuredHeight * saved.blockOffsetFraction)
                            .roundToInt()
                            .coerceIn(0, measuredHeight)
                        listState.scrollToItem(targetLazyIndex, pixelOffset)
                    }
                }
                latestAnchor = TypographyAnchor(
                    itemIndex = targetLazyIndex,
                    offsetFraction = saved.blockOffsetFraction,
                )
            } finally {
                isRestoringOrAdjusting = false
            }
        } else if (previousRestoredKey != null && previousRestoredKey != bodyKey) {
            // Sync replaced the open article's Body and reset progress: return cleanly to top
            isRestoringOrAdjusting = true
            try {
                listState.scrollToItem(0, 0)
                latestAnchor = TypographyAnchor()
            } finally {
                isRestoringOrAdjusting = false
            }
        }
        restoredBodyKey = bodyKey
    }

    val currentTypographyState by rememberUpdatedState(currentTypography)
    LaunchedEffect(listState, activeArticle?.id) {
        snapshotFlow {
            val index = listState.firstVisibleItemIndex
            val offset = listState.firstVisibleItemScrollOffset
            val size = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.index == index }
                ?.size ?: 0
            Triple(index, offset, size)
        }.collect { (index, offset, size) ->
            // Ignore layout shifts occurring during programmatic restore or typography transitions
            if (!isRestoringOrAdjusting && currentTypographyState == settledTypography) {
                latestAnchor = TypographyAnchor(
                    itemIndex = index,
                    offsetFraction = if (size > 0) {
                        (offset.toFloat() / size.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    },
                )
            }
        }
    }

    LaunchedEffect(currentTypography, activeArticle?.id) {
        if (currentTypography == settledTypography) return@LaunchedEffect
        val anchor = latestAnchor
        if (anchor.hasPosition) {
            isRestoringOrAdjusting = true
            try {
                withFrameNanos { }
                var itemInfo = listState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.index == anchor.itemIndex }
                if (itemInfo == null) {
                    // Shrinking typography in a tall block may have shifted LazyColumn past anchor;
                    // scroll back to bring anchor into view so its new height can be measured accurately.
                    listState.scrollToItem(anchor.itemIndex, 0)
                    withFrameNanos { }
                    itemInfo = listState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.index == anchor.itemIndex }
                }
                val newSize = itemInfo?.size ?: 0
                val targetOffset = if (newSize > 0) {
                    (newSize * anchor.offsetFraction).roundToInt().coerceIn(0, newSize)
                } else {
                    0
                }
                listState.scrollToItem(anchor.itemIndex, targetOffset)
                latestAnchor = anchor
            } finally {
                isRestoringOrAdjusting = false
                settledTypography = currentTypography
            }
        } else {
            settledTypography = currentTypography
        }
    }

    LaunchedEffect(listState, activeArticle?.id, activeArticle?.bodyHtml, uiState.parsedBody, uiState.isParsingBody) {
        val article = activeArticle ?: return@LaunchedEffect
        val blocks = uiState.parsedBody?.blocks.orEmpty()
        if (blocks.isEmpty() || uiState.isParsingBody) return@LaunchedEffect

        snapshotFlow {
            val isScrolling = listState.isScrollInProgress
            val firstIndex = listState.firstVisibleItemIndex
            val firstOffset = listState.firstVisibleItemScrollOffset
            val firstSize = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.index == firstIndex }
                ?.size ?: 0
            ScrollProgressSnapshot(
                isScrolling = isScrolling,
                firstVisibleItemIndex = firstIndex,
                firstVisibleItemScrollOffset = firstOffset,
                firstVisibleItemSize = firstSize,
                isAtTop = listState.isAtReaderTop(),
                isAtEnd = listState.isAtReaderEnd(),
            )
        }.collect { snap ->
            if (restoredBodyKey != article.bodyHtml || isRestoringOrAdjusting) {
                return@collect
            }
            if (snap.isScrolling) {
                hasUserScrolled = true
            }
            if (!hasUserScrolled) return@collect

            val pastEndBlock = snap.firstVisibleItemIndex > blocks.size
            when {
                snap.isAtTop || snap.isAtEnd || pastEndBlock -> {
                    currentCallbacks.onReachedReadingBoundary()
                }

                snap.firstVisibleItemIndex == 0 -> {
                    currentCallbacks.onCancelPendingReadingProgress()
                }

                else -> {
                    val blockIndex = (snap.firstVisibleItemIndex - 1).coerceIn(0, blocks.lastIndex)
                    val fraction = if (snap.firstVisibleItemSize > 0) {
                        (snap.firstVisibleItemScrollOffset.toFloat() / snap.firstVisibleItemSize.toFloat())
                            .coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    currentCallbacks.onReadingPositionChanged(blockIndex, fraction)
                }
            }
        }
    }

    DisposableEffect(activeArticle?.id) {
        onDispose {
            currentCallbacks.onFlushReadingProgress()
        }
    }

    val animatedSurfaceColor by animateColorAsState(
        targetValue = colorScheme.surface,
        animationSpec = if (reduceMotion) snap() else motionScheme.slowEffectsSpec(),
        label = "readerThemeSurface",
    )
    val topBarContainerColor by animateColorAsState(
        targetValue = if (isScrolledAway) {
            colorScheme.surfaceContainer
        } else {
            Color.Transparent
        },
        animationSpec = if (reduceMotion) snap() else motionScheme.fastEffectsSpec(),
        label = "readerTopBarColor",
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = animatedSurfaceColor,
        topBar = {
            TopAppBar(
                title = {
                    if (activeArticle != null) {
                        Text(
                            text = activeArticle.feedDisplayTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            callbacks.onFlushReadingProgress()
                            callbacks.onNavigateBack()
                        },
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.cd_navigate_back),
                        )
                    }
                },
                actions = {
                    if (activeArticle != null) {
                        IconButton(onClick = { callbacks.onShareArticle(activeArticle) }) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_share),
                                contentDescription = stringResource(R.string.action_share_article),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = topBarContainerColor,
                    scrolledContainerColor = colorScheme.surfaceContainer,
                ),
            )
        },
    ) { innerPadding ->
        if (activeArticle == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
            return@Scaffold
        }

        val resolvedFontFamily = uiState.readerFontFamily.toComposeFontFamily()
        val bodyTextStyle = MaterialTheme.typography.bodyLarge.copy(
            fontFamily = resolvedFontFamily,
            fontSize = uiState.readerFontSizeSp.sp,
            lineHeight = (uiState.readerFontSizeSp * uiState.readerLineHeight).sp,
            letterSpacing = 0.sp,
        )
        val blocks = uiState.parsedBody?.blocks.orEmpty()
        val hasRenderableBlocks = blocks.isNotEmpty()
        val fallbackSummary = activeArticle.summary.trim()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .nestedScroll(toolbarNestedScrollConnection),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag(READER_BODY_FOCUS_TARGET_TAG)
                    .focusRequester(readerBodyFocusRequester)
                    .focusable()
                    .pointerInput(toolbarTracker) {
                        val touchSlop = viewConfiguration.touchSlop
                        val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis
                        awaitEachGesture {
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Final,
                            )
                            val downTime = down.uptimeMillis
                            val up = waitForUpOrCancellation(pass = PointerEventPass.Final)
                            if (up != null &&
                                !up.isConsumed &&
                                (up.uptimeMillis - downTime) < longPressTimeoutMs &&
                                (up.position - down.position).getDistance() < touchSlop
                            ) {
                                toolbarVisible = toolbarTracker.onTapBlankArea()
                            }
                        }
                    },
                contentPadding = PaddingValues(
                    top = 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 104.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "header_${activeArticle.id}") {
                    PaperJournalHeader(
                        article = activeArticle,
                        nowEpochMillis = nowEpochMillis,
                        titleFontFamily = resolvedFontFamily,
                        modifier = Modifier.padding(horizontal = READER_HORIZONTAL_MARGIN),
                    )
                }

                if (hasRenderableBlocks) {
                    itemsIndexed(
                        items = blocks,
                        key = { index, _ -> "block_${activeArticle.id}_$index" },
                    ) { blockIndex, block ->
                        val blockRequester = remember(activeArticle.id, blockIndex) {
                            blockFocusRequesters.getOrPut(blockIndex) { FocusRequester() }
                        }
                        ArticleBodyBlockView(
                            block = block,
                            bodyTextStyle = bodyTextStyle,
                            onOpenLink = callbacks.onOpenLink,
                            onOpenFootnote = { footnoteId ->
                                lastFootnoteBlockIndex = blockIndex
                                callbacks.onOpenFootnote(footnoteId)
                            },
                            onCodeCopied = callbacks.onCodeCopied,
                            onOpenComplexTable = callbacks.onOpenComplexTable,
                            onOpenImage = callbacks.onOpenImage,
                            onLongPressImage = { imageBlock -> callbacks.onLongPressImage(imageBlock.toGalleryImage()) },
                            modifier = Modifier
                                .padding(horizontal = READER_HORIZONTAL_MARGIN)
                                .focusRequester(blockRequester)
                                .focusable(),
                        )
                    }
                } else if (!uiState.isParsingBody) {
                    if (fallbackSummary.isNotEmpty()) {
                        item(key = "summary_fallback_${activeArticle.id}") {
                            ArticleBodyBlockView(
                                block = ArticleBodyBlock.ParagraphGroup(listOf(RichText(fallbackSummary))),
                                bodyTextStyle = bodyTextStyle,
                                onOpenLink = callbacks.onOpenLink,
                                onOpenFootnote = callbacks.onOpenFootnote,
                                onCodeCopied = callbacks.onCodeCopied,
                                onOpenComplexTable = {},
                                onOpenImage = {},
                                onLongPressImage = {},
                                modifier = Modifier.padding(horizontal = READER_HORIZONTAL_MARGIN),
                            )
                        }
                    } else {
                        item(key = "empty_body_${activeArticle.id}") {
                            EmptyBodyNoticeCard(
                                modifier = Modifier.padding(horizontal = READER_HORIZONTAL_MARGIN),
                            )
                        }
                    }
                }

                item(key = "end_zone_${activeArticle.id}") {
                    ArticleEndZone(
                        canonicalLink = activeArticle.canonicalLink,
                        previousArticle = uiState.previousArticle,
                        nextArticle = uiState.nextArticle,
                        onOpenLink = callbacks.onOpenLink,
                        onNavigatePrevious = callbacks.onNavigatePrevious,
                        onNavigateNext = callbacks.onNavigateNext,
                        modifier = Modifier.padding(horizontal = READER_HORIZONTAL_MARGIN),
                    )
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = if (toolbarVisible) 88.dp else 16.dp),
            )

            AnimatedVisibility(
                visible = toolbarVisible,
                enter = if (reduceMotion) {
                    EnterTransition.None
                } else {
                    slideInVertically(animationSpec = motionScheme.defaultSpatialSpec()) { it * 2 } +
                        fadeIn(animationSpec = motionScheme.defaultEffectsSpec())
                },
                exit = if (reduceMotion) {
                    ExitTransition.None
                } else {
                    slideOutVertically(animationSpec = motionScheme.defaultSpatialSpec()) { it * 2 } +
                        fadeOut(animationSpec = motionScheme.defaultEffectsSpec())
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            ) {
                ReaderImmersiveFloatingToolbar(
                    articleId = activeArticle.id,
                    isRead = activeArticle.isRead,
                    isStarred = activeArticle.isStarred,
                    isTypographySheetOpen = uiState.isTypographySheetOpen,
                    originalUrl = activeArticle.canonicalLink?.trim()?.takeIf { it.isNotEmpty() },
                    onToggleReadStatus = callbacks.onToggleReadStatus,
                    onToggleStarred = callbacks.onToggleStarred,
                    onOpenTypographySheet = callbacks.onOpenTypographySheet,
                    onOpenOriginal = { url -> callbacks.onOpenLink(url) },
                )
            }
        }
    }

    if (uiState.isTypographySheetOpen && activeArticle != null) {
        ReaderTypographyBottomSheet(
            fontSizeSp = uiState.readerFontSizeSp,
            lineHeight = uiState.readerLineHeight,
            fontFamily = uiState.readerFontFamily,
            activeThemeOption = uiState.activeThemeOption,
            onSelectFontSizeSp = callbacks.onSelectFontSizeSp,
            onSelectLineHeight = callbacks.onSelectLineHeight,
            onSelectFontFamily = callbacks.onSelectFontFamily,
            onSelectThemeOption = callbacks.onSelectThemeOption,
            onDismissRequest = callbacks.onDismissTypographySheet,
        )
    }

    val activeFootnote = uiState.activeFootnote
    if (activeFootnote != null) {
        FootnotePreviewBottomSheet(
            footnote = activeFootnote,
            onOpenLink = callbacks.onOpenLink,
            onDismissRequest = callbacks.onDismissFootnote,
        )
    }

    val activeComplexTable = uiState.activeComplexTable
    if (activeComplexTable != null && activeArticle != null) {
        ComplexTableSandboxDialog(
            table = activeComplexTable,
            articleBaseUrl = activeArticle.canonicalLink ?: activeArticle.feedSiteUrl,
            knownFootnoteIds = uiState.parsedBody?.footnotes?.keys.orEmpty(),
            onOpenLink = callbacks.onOpenLink,
            onOpenFootnote = { footnoteId ->
                callbacks.onDismissComplexTable()
                callbacks.onOpenFootnote(footnoteId)
            },
            onDismissRequest = callbacks.onDismissComplexTable,
        )
    }

    val activeImageViewerIndex = uiState.activeImageViewerIndex
    if (activeImageViewerIndex != null && uiState.galleryImages.isNotEmpty()) {
        val viewerMessage = uiState.viewerMessage
        val viewerMessageText = viewerMessage?.let { formatReaderSnackbarMessage(it) }
        FullscreenImageViewerDialog(
            images = uiState.galleryImages,
            initialIndex = activeImageViewerIndex,
            snackbarMessageId = viewerMessage?.id,
            snackbarMessageText = viewerMessageText,
            onSnackbarMessageShown = callbacks.onViewerMessageShown,
            onOpenLink = callbacks.onOpenLink,
            onSaveImage = callbacks.onSaveImage,
            onShareImage = callbacks.onShareImage,
            onDismissRequest = callbacks.onDismissImageViewer,
        )
    }

    val contextMenuImage = uiState.contextMenuImage
    if (contextMenuImage != null) {
        ArticleImageContextMenuSheet(
            image = contextMenuImage,
            onViewImage = callbacks.onViewContextMenuImage,
            onOpenAssociatedLink = { url ->
                callbacks.onDismissImageContextMenu()
                callbacks.onOpenLink(url)
            },
            onSaveImage = { callbacks.onSaveImage(contextMenuImage.imageUrl) },
            onShareImage = { callbacks.onShareImage(contextMenuImage.imageUrl) },
            onDismissRequest = callbacks.onDismissImageContextMenu,
        )
    }

    if (uiState.showDetachedUnstarDialog) {
        DetachedUnstarConfirmDialog(
            onConfirm = callbacks.onConfirmUnstarDetached,
            onDismissRequest = callbacks.onDismissUnstarDetached,
        )
    }
}

private fun LazyListState.isAtReaderTop(): Boolean =
    firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset <= TOP_BAR_ELEVATE_OFFSET_PX

private fun LazyListState.isAtReaderEnd(): Boolean {
    val info = layoutInfo
    val total = info.totalItemsCount
    if (total <= 1) return true
    val lastVisible = info.visibleItemsInfo.lastOrNull()
    return lastVisible != null && lastVisible.index >= total - 1 && !canScrollForward
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PaperJournalHeader(
    article: ReaderArticle,
    nowEpochMillis: Long,
    titleFontFamily: FontFamily,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = colorScheme.surfaceContainerLow,
            contentColor = colorScheme.onSurface,
        ) {
            Row(
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, end = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FeedFaviconOrMonogram(
                    faviconUrl = article.feedFaviconUrl,
                    feedDisplayTitle = article.feedDisplayTitle,
                )
                Text(
                    text = article.feedDisplayTitle,
                    style = typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (article.isDetached) {
                    Surface(
                        shape = DetachedChipShape,
                        color = colorScheme.surfaceContainerHigh,
                        contentColor = colorScheme.onSurfaceVariant,
                    ) {
                        Text(
                            text = stringResource(R.string.label_detached_feed),
                            style = typography.labelSmall,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = insertUrlSoftBreaks(article.title),
            style = typography.headlineSmallEmphasized.copy(fontFamily = titleFontFamily),
            color = colorScheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { heading() },
        )

        Spacer(modifier = Modifier.height(12.dp))

        val formattedDate = formatRelativeTime(
            timestampEpochMillis = article.effectiveDateEpochMillis,
            nowEpochMillis = nowEpochMillis,
        )
        val byline = buildString {
            val author = article.author?.trim().orEmpty()
            if (author.isNotEmpty()) {
                append(author)
                append(" · ")
            }
            append(formattedDate)
        }
        Text(
            text = byline,
            style = typography.labelMedium,
            color = colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(18.dp))

        Box(
            modifier = Modifier
                .width(36.dp)
                .height(2.5.dp)
                .clip(CircleShape)
                .background(colorScheme.primary.copy(alpha = 0.55f)),
        )
    }
}

@Composable
private fun EmptyBodyNoticeCard(
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.reader_empty_body_title),
                style = MaterialTheme.typography.titleSmall,
                color = colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.reader_empty_body_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ArticleEndZone(
    canonicalLink: String?,
    previousArticle: ReaderQueueItem?,
    nextArticle: ReaderQueueItem?,
    onOpenLink: (String) -> Unit,
    onNavigatePrevious: () -> Unit,
    onNavigateNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val normalizedLink = canonicalLink?.trim()?.takeIf { it.isNotEmpty() }
    val displayHost = remember(normalizedLink) { UrlNormalizer.extractDisplayHost(normalizedLink) }
    val hasNeighbors = previousArticle != null || nextArticle != null

    if (normalizedLink == null && !hasNeighbors) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = colorScheme.outlineVariant,
        )

        if (normalizedLink != null) {
            FilledTonalButton(
                onClick = { onOpenLink(normalizedLink) },
                shape = EndZoneButtonShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_open_in_browser),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (displayHost != null) {
                        stringResource(
                            R.string.reader_open_original_with_host,
                            insertUrlSoftBreaks(displayHost),
                        )
                    } else {
                        stringResource(R.string.reader_open_original)
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (hasNeighbors) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ArticleNeighborCard(
                    kicker = stringResource(R.string.reader_prev_article),
                    title = previousArticle?.title ?: stringResource(R.string.reader_first_article_hint),
                    enabled = previousArticle != null,
                    isNext = false,
                    onClick = onNavigatePrevious,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                ArticleNeighborCard(
                    kicker = stringResource(R.string.reader_next_article),
                    title = nextArticle?.title ?: stringResource(R.string.reader_last_article_hint),
                    enabled = nextArticle != null,
                    isNext = true,
                    onClick = onNavigateNext,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun ArticleNeighborCard(
    kicker: String,
    title: String,
    enabled: Boolean,
    isNext: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val containerColor = if (enabled) {
        colorScheme.surfaceContainerLow
    } else {
        colorScheme.surfaceContainerLowest
    }
    val kickerColor = if (enabled) colorScheme.primary else colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    val titleColor = if (enabled) colorScheme.onSurface else colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    val horizontalAlignment = if (isNext) Alignment.End else Alignment.Start
    val textAlign = if (isNext) TextAlign.End else TextAlign.Start

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = EndZoneButtonShape,
        color = containerColor,
        modifier = modifier.heightIn(min = 76.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalAlignment = horizontalAlignment,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!isNext) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_arrow_back),
                        contentDescription = null,
                        tint = kickerColor,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = kicker,
                    style = MaterialTheme.typography.labelSmall,
                    color = kickerColor,
                    maxLines = 1,
                )
                if (isNext) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_arrow_forward),
                        contentDescription = null,
                        tint = kickerColor,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Text(
                text = insertUrlSoftBreaks(title),
                style = MaterialTheme.typography.titleSmall,
                color = titleColor,
                textAlign = textAlign,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun formatReaderSnackbarMessage(message: ReaderSnackbarMessage): String = when (message) {
    is ReaderSnackbarMessage.CodeCopied -> stringResource(R.string.reader_snackbar_code_copied)
    is ReaderSnackbarMessage.DetachedArticleRemoved -> stringResource(R.string.snackbar_detached_article_removed)
    is ReaderSnackbarMessage.ImageSaved -> stringResource(R.string.snackbar_image_saved)
    is ReaderSnackbarMessage.ImageCacheMiss -> stringResource(R.string.snackbar_image_cache_miss)
    is ReaderSnackbarMessage.ImageSaveFailed -> stringResource(R.string.snackbar_image_save_failed)
    is ReaderSnackbarMessage.ImageSavePermissionDenied ->
        stringResource(R.string.snackbar_image_save_permission_denied)
    is ReaderSnackbarMessage.ImageShareFailed -> stringResource(R.string.snackbar_image_share_failed)
}

private val READER_HORIZONTAL_MARGIN = 20.dp
private val TOOLBAR_HIDE_SCROLL_THRESHOLD = 46.dp
private val TOOLBAR_REVEAL_SCROLL_THRESHOLD = 24.dp
private const val TOP_BAR_ELEVATE_OFFSET_PX = 16
private val DetachedChipShape = RoundedCornerShape(6.dp)
private val EndZoneButtonShape = RoundedCornerShape(16.dp)
private const val WINDOW_FOCUS_WAIT_MAX_FRAMES = 30
internal const val READER_BODY_FOCUS_TARGET_TAG = "reader_body_focus_target"

@LoomfeedScreenPreviews
@Composable
private fun ReaderScreenPreview() {
    val nowMs = 1_767_000_000_000L
    val bodyHtml = """
        <h2>纸感书刊排版基线</h2>
        <p>纯本地离线阅读器在 20sp 正文字号与极端系统字号下保持零截断，长链接 https://loomfeed.example.org/2026/01/02/typography-scale-check?mode=strict 也能平滑软断行。</p>
        <pre><code class="language-kotlin">val motion = MaterialTheme.motionScheme</code></pre>
    """.trimIndent()
    val parsed = ArticleBodyParser.parseSync(bodyHtml, baseUrl = "https://loomfeed.example.org/posts/1")
    val article = ReaderArticle(
        article = Article(
            id = 1L,
            feedId = 10L,
            canonicalLink = "https://loomfeed.example.org/posts/1",
            contentFingerprint = "preview-fp",
            title = "纸感书刊阅读体验与无障碍弹性布局",
            author = "林墨",
            summary = "探讨离线阅读器的排版细节。",
            bodyHtml = bodyHtml,
            bodyPlainText = "纸感书刊排版基线",
            fetchedAtEpochMillis = nowMs - 20 * 60_000L,
            effectiveDateEpochMillis = nowMs - 20 * 60_000L,
            isRead = true,
            isStarred = true,
        ),
        feedDisplayTitle = "织物周刊",
        feedFaviconUrl = null,
        feedSiteUrl = "https://loomfeed.example.org",
    )
    LoomfeedTheme(useDynamicColor = false) {
        ReaderScreen(
            uiState = ReaderUiState(
                article = article,
                parsedBody = parsed,
                isParsingBody = false,
                readerFontSizeSp = 20,
                nextArticle = ReaderQueueItem(2L, "下一篇：本地 FTS5 检索优化"),
            ),
            nowEpochMillis = nowMs,
            callbacks = ReaderScreenCallbacks(),
        )
    }
}
