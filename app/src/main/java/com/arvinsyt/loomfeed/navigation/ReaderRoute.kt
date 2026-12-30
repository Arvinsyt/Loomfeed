package com.arvinsyt.loomfeed.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.ui.rememberArticleLinkOpener
import com.arvinsyt.loomfeed.core.ui.shareArticle
import com.arvinsyt.loomfeed.di.loomfeedViewModelFactory
import com.arvinsyt.loomfeed.feature.reader.ReaderScreen
import com.arvinsyt.loomfeed.feature.reader.ReaderScreenCallbacks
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
    val readerViewModel: ReaderViewModel = viewModel(
        factory = loomfeedViewModelFactory { container ->
            ReaderViewModel(
                initialArticleId = initialArticleId,
                queueSource = queueSource,
                feedRepository = container.feedRepository,
                userPreferencesRepository = container.userPreferencesRepository,
                articleBodyParser = container.articleBodyParser,
                articleImageExporter = container.articleImageExporter,
                dispatcherProvider = container.dispatcherProvider,
                onArticleAutoMarkedRead = onArticleAutoMarkedRead,
            )
        },
    )
    val uiState by readerViewModel.uiState.collectAsStateWithLifecycle()
    val linkOpener = rememberArticleLinkOpener(preferCustomTabs = uiState.openLinksInCustomTabs)

    var pendingSaveImageUrl by remember { mutableStateOf<String?>(null) }
    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val url = pendingSaveImageUrl
        pendingSaveImageUrl = null
        if (granted && url != null) {
            readerViewModel.saveImage(url)
        } else if (!granted) {
            readerViewModel.onSaveImagePermissionDenied()
        }
    }

    val requestSaveImage: (String) -> Unit = { imageUrl ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            readerViewModel.saveImage(imageUrl)
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                readerViewModel.saveImage(imageUrl)
            } else {
                pendingSaveImageUrl = imageUrl
                storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
    }

    val callbacks = remember(readerViewModel, context, linkOpener, onNavigateBack, requestSaveImage) {
        ReaderScreenCallbacks(
            onNavigateBack = onNavigateBack,
            onToggleReadStatus = readerViewModel::toggleReadStatus,
            onToggleStarred = readerViewModel::requestToggleStarred,
            onOpenTypographySheet = readerViewModel::openTypographySheet,
            onDismissTypographySheet = readerViewModel::dismissTypographySheet,
            onSelectFontSizeSp = readerViewModel::setReaderFontSizeSp,
            onSelectLineHeight = readerViewModel::setReaderLineHeight,
            onSelectFontFamily = readerViewModel::setReaderFontFamily,
            onSelectThemeOption = readerViewModel::selectReaderThemeOption,
            onReadingPositionChanged = readerViewModel::onReadingPositionChanged,
            onCancelPendingReadingProgress = readerViewModel::onCancelPendingReadingProgress,
            onReachedReadingBoundary = readerViewModel::onReachedReadingBoundary,
            onFlushReadingProgress = readerViewModel::flushPendingReadingProgress,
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
            onSaveImage = requestSaveImage,
            onShareImage = readerViewModel::shareImage,
            onConfirmUnstarDetached = readerViewModel::confirmUnstarDetachedArticle,
            onDismissUnstarDetached = readerViewModel::dismissDetachedUnstarDialog,
            onMessageShown = readerViewModel::onMessageShown,
            onViewerMessageShown = readerViewModel::onViewerMessageShown,
        )
    }

    ReaderScreen(
        uiState = uiState,
        nowEpochMillis = nowEpochMillis,
        callbacks = callbacks,
    )
}
