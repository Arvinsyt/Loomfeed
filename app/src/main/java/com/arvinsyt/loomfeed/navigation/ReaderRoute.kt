package com.arvinsyt.loomfeed.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.ui.rememberArticleLinkOpener
import com.arvinsyt.loomfeed.core.ui.shareArticle
import com.arvinsyt.loomfeed.di.loomfeedViewModelFactory
import com.arvinsyt.loomfeed.feature.reader.ReaderScreen
import com.arvinsyt.loomfeed.feature.reader.ReaderViewModel

@Composable
internal fun ReaderRoute(
    initialArticleId: Long,
    queueSource: ReaderQueueSource,
    nowEpochMillis: Long,
    onNavigateBack: () -> Unit,
    onArticleAutoMarkedRead: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val linkOpener = rememberArticleLinkOpener(preferCustomTabs = true)
    val readerViewModel: ReaderViewModel = viewModel(
        factory = loomfeedViewModelFactory { container ->
            ReaderViewModel(
                initialArticleId = initialArticleId,
                queueSource = queueSource,
                feedRepository = container.feedRepository,
                articleBodyParser = container.articleBodyParser,
                articleImageExporter = container.articleImageExporter,
                onArticleAutoMarkedRead = onArticleAutoMarkedRead,
            )
        },
    )
    val uiState by readerViewModel.uiState.collectAsStateWithLifecycle()

    ReaderScreen(
        uiState = uiState,
        nowEpochMillis = nowEpochMillis,
        onNavigateBack = onNavigateBack,
        onToggleStarred = readerViewModel::requestToggleStarred,
        onShareArticle = { article ->
            shareArticle(context, article.title, article.canonicalLink)
        },
        onOpenLink = linkOpener::openLink,
        onOpenFootnote = readerViewModel::openFootnote,
        onDismissFootnote = readerViewModel::dismissFootnote,
        onNavigatePrevious = readerViewModel::navigateToPrevious,
        onNavigateNext = readerViewModel::navigateToNext,
        onCodeCopied = readerViewModel::onCodeCopied,
        onOpenComplexTable = readerViewModel::openComplexTable,
        onDismissComplexTable = readerViewModel::dismissComplexTable,
        onOpenImage = readerViewModel::openImageViewer,
        onDismissImageViewer = readerViewModel::dismissImageViewer,
        onLongPressImage = readerViewModel::openImageContextMenu,
        onDismissImageContextMenu = readerViewModel::dismissImageContextMenu,
        onViewContextMenuImage = readerViewModel::viewContextMenuImage,
        onSaveImage = readerViewModel::saveImage,
        onShareImage = readerViewModel::shareImage,
        onConfirmUnstarDetached = readerViewModel::confirmUnstarDetachedArticle,
        onDismissUnstarDetached = readerViewModel::dismissDetachedUnstarDialog,
        onMessageShown = readerViewModel::onMessageShown,
        onViewerMessageShown = readerViewModel::onViewerMessageShown,
    )
}
