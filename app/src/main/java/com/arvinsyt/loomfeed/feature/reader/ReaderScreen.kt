package com.arvinsyt.loomfeed.feature.reader

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.feed.ArticleBodyBlock
import com.arvinsyt.loomfeed.core.feed.RichText
import com.arvinsyt.loomfeed.core.feed.UrlNormalizer
import com.arvinsyt.loomfeed.core.model.GalleryImage
import com.arvinsyt.loomfeed.core.model.ReaderArticle
import com.arvinsyt.loomfeed.core.model.ReaderQueueItem
import com.arvinsyt.loomfeed.core.ui.ArticleImageContextMenuSheet
import com.arvinsyt.loomfeed.core.ui.DetachedUnstarConfirmDialog
import com.arvinsyt.loomfeed.core.ui.FeedFaviconOrMonogram
import com.arvinsyt.loomfeed.core.ui.FullscreenImageViewerDialog
import com.arvinsyt.loomfeed.core.ui.formatRelativeTime

@Immutable
data class ReaderScreenCallbacks(
    val onNavigateBack: () -> Unit = {},
    val onToggleStarred: () -> Unit = {},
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReaderScreen(
    uiState: ReaderUiState,
    nowEpochMillis: Long,
    callbacks: ReaderScreenCallbacks,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val motionScheme = MaterialTheme.motionScheme
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.shouldNavigateBack) {
        if (uiState.shouldNavigateBack) {
            callbacks.onNavigateBack()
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
                duration = SnackbarDuration.Short,
            )
            callbacks.onMessageShown(message.id)
        }
    }

    val activeArticle = uiState.article
    val listState = key(activeArticle?.id) { rememberLazyListState() }
    val isScrolledAway by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > TOP_BAR_ELEVATE_OFFSET_PX
        }
    }
    val topBarContainerColor by animateColorAsState(
        targetValue = if (isScrolledAway) {
            colorScheme.surfaceContainer
        } else {
            Color.Transparent
        },
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "readerTopBarColor",
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colorScheme.surface,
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
                    IconButton(onClick = callbacks.onNavigateBack) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.cd_navigate_back),
                        )
                    }
                },
                actions = {
                    if (activeArticle != null) {
                        IconButton(onClick = callbacks.onToggleStarred) {
                            Icon(
                                painter = painterResource(
                                    id = if (activeArticle.isStarred) {
                                        R.drawable.ic_nav_starred_filled
                                    } else {
                                        R.drawable.ic_nav_starred_outlined
                                    },
                                ),
                                contentDescription = stringResource(
                                    if (activeArticle.isStarred) R.string.action_unstar else R.string.action_star,
                                ),
                                tint = if (activeArticle.isStarred) {
                                    colorScheme.tertiary
                                } else {
                                    colorScheme.onSurfaceVariant
                                },
                            )
                        }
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
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        if (activeArticle == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
            return@Scaffold
        }

        val bodyTextStyle = MaterialTheme.typography.bodyLarge
        val blocks = uiState.parsedBody?.blocks.orEmpty()
        val hasRenderableBlocks = blocks.isNotEmpty()
        val fallbackSummary = activeArticle.summary.trim()

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "header_${activeArticle.id}") {
                PaperJournalHeader(
                    article = activeArticle,
                    nowEpochMillis = nowEpochMillis,
                    modifier = Modifier.padding(horizontal = READER_HORIZONTAL_MARGIN),
                )
            }

            if (hasRenderableBlocks) {
                itemsIndexed(
                    items = blocks,
                    key = { index, _ -> "block_${activeArticle.id}_$index" },
                ) { _, block ->
                    ArticleBodyBlockView(
                        block = block,
                        bodyTextStyle = bodyTextStyle,
                        onOpenLink = callbacks.onOpenLink,
                        onOpenFootnote = callbacks.onOpenFootnote,
                        onCodeCopied = callbacks.onCodeCopied,
                        onOpenComplexTable = callbacks.onOpenComplexTable,
                        onOpenImage = callbacks.onOpenImage,
                        onLongPressImage = { imageBlock -> callbacks.onLongPressImage(imageBlock.toGalleryImage()) },
                        modifier = Modifier.padding(horizontal = READER_HORIZONTAL_MARGIN),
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PaperJournalHeader(
    article: ReaderArticle,
    nowEpochMillis: Long,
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
            text = article.title,
            style = typography.headlineSmallEmphasized,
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
                        stringResource(R.string.reader_open_original_with_host, displayHost)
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
                text = title,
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
private const val TOP_BAR_ELEVATE_OFFSET_PX = 16
private val DetachedChipShape = RoundedCornerShape(6.dp)
private val EndZoneButtonShape = RoundedCornerShape(16.dp)
