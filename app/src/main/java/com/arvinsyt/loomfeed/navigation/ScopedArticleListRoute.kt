package com.arvinsyt.loomfeed.navigation

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LocalTalkBackEnabled
import com.arvinsyt.loomfeed.core.designsystem.resolveAccessibleSnackbarDuration
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.SearchScope
import com.arvinsyt.loomfeed.core.ui.ArticleContextMenuSheet
import com.arvinsyt.loomfeed.core.ui.MarkAllAsReadDialog
import com.arvinsyt.loomfeed.core.ui.openExternalLink
import com.arvinsyt.loomfeed.core.ui.shareArticle
import com.arvinsyt.loomfeed.di.loomfeedViewModelFactory
import com.arvinsyt.loomfeed.feature.feed.FeedScreen
import com.arvinsyt.loomfeed.feature.feed.FeedSnackbarMessage
import com.arvinsyt.loomfeed.feature.feed.FeedUiState
import com.arvinsyt.loomfeed.feature.feed.FeedViewModel
import com.arvinsyt.loomfeed.feature.feed.formatFeedSnackbarActionLabel
import com.arvinsyt.loomfeed.feature.feed.formatFeedSnackbarMessage
import com.arvinsyt.loomfeed.feature.subscriptions.SubscriptionsSnackbarMessage
import com.arvinsyt.loomfeed.feature.subscriptions.formatSubscriptionsSnackbarMessage

@Composable
internal fun FeedSnackbarEffect(
    snackbarHostState: SnackbarHostState,
    message: FeedSnackbarMessage?,
    onUndoMarkAsRead: (Long, Long) -> Unit,
    onMessageShown: (Long) -> Unit,
    onViewFailingFeeds: () -> Unit = {},
    enabled: Boolean = true,
) {
    val messageText = message?.let { formatFeedSnackbarMessage(it) }
    val actionLabel = message?.let { formatFeedSnackbarActionLabel(it) }
    val talkBackEnabled = LocalTalkBackEnabled.current
    LaunchedEffect(enabled, message?.id) {
        if (enabled && message != null && messageText != null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = messageText,
                actionLabel = actionLabel,
                duration = resolveAccessibleSnackbarDuration(
                    hasAction = actionLabel != null,
                    talkBackEnabled = talkBackEnabled,
                ),
            )
            when {
                result == SnackbarResult.ActionPerformed &&
                    message is FeedSnackbarMessage.MarkedReadWithUndo -> {
                    onUndoMarkAsRead(message.articleId, message.id)
                }

                result == SnackbarResult.ActionPerformed &&
                    message is FeedSnackbarMessage.SyncPartialFailure -> {
                    onMessageShown(message.id)
                    onViewFailingFeeds()
                }

                else -> {
                    onMessageShown(message.id)
                }
            }
        }
    }
}

@Composable
internal fun SimpleSnackbarEffect(
    snackbarHostState: SnackbarHostState,
    messageId: Long?,
    messageText: String?,
    onMessageShown: (Long) -> Unit,
    enabled: Boolean = true,
) {
    val talkBackEnabled = LocalTalkBackEnabled.current
    LaunchedEffect(enabled, messageId) {
        if (enabled && messageId != null && messageText != null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = messageText,
                duration = resolveAccessibleSnackbarDuration(
                    hasAction = false,
                    talkBackEnabled = talkBackEnabled,
                ),
            )
            onMessageShown(messageId)
        }
    }
}

internal fun buildFeedAppCallbacks(
    viewModel: FeedViewModel,
    context: Context,
    customTabToolbarColor: Int,
    preferCustomTabs: Boolean = true,
    onImportOpmlClick: () -> Unit = {},
): FeedAppCallbacks = FeedAppCallbacks(
    onSelectFilter = viewModel::selectFilter,
    onManualSync = viewModel::onManualSync,
    onOpenAddFeedSheet = viewModel::openAddFeedSheet,
    onDismissAddFeedSheet = viewModel::dismissAddFeedSheet,
    onAddFeedUrlChanged = viewModel::onAddFeedUrlChanged,
    onSelectAddFeedFolder = viewModel::onAddFeedFolderSelected,
    onDiscoverFeeds = viewModel::discoverFeeds,
    onToggleDiscoveredCandidate = viewModel::toggleDiscoveredCandidate,
    onSubscribeSelectedFeeds = viewModel::subscribeSelectedFeeds,
    onImportOpmlClick = onImportOpmlClick,
    onArticleClick = viewModel::onArticleClick,
    onArticleLongPress = viewModel::onArticleLongPress,
    onSwipeToggleRead = viewModel::toggleArticleReadStatus,
    onSwipeToggleStarred = viewModel::toggleArticleStarredStatus,
    onUndoMarkAsRead = viewModel::onUndoMarkAsRead,
    onContextToggleRead = viewModel::onContextToggleRead,
    onContextToggleStarred = viewModel::onContextToggleStarred,
    onDismissArticleContextMenu = viewModel::dismissArticleContextMenu,
    onShareArticle = { article ->
        viewModel.dismissArticleContextMenu()
        shareArticle(context, article.title, article.canonicalLink)
    },
    onOpenOriginalArticle = { article ->
        viewModel.dismissArticleContextMenu()
        article.canonicalLink?.let { url ->
            openExternalLink(
                context = context,
                url = url,
                toolbarColor = customTabToolbarColor,
                preferCustomTabs = preferCustomTabs,
            )
        }
    },
    onOpenMarkAllAsRead = viewModel::openMarkAllAsReadDialog,
    onConfirmMarkAllAsRead = viewModel::confirmMarkAllAsRead,
    onDismissMarkAllAsRead = viewModel::dismissMarkAllAsReadDialog,
    onMessageShown = viewModel::onMessageShown,
)

@Composable
internal fun ScopedArticleListRoute(
    scope: ArticleListScope,
    nowEpochMillis: Long,
    preferCustomTabs: Boolean = true,
    onNavigateBack: () -> Unit,
    onEditFeed: (Feed) -> Unit,
    onViewFailingFeeds: () -> Unit = {},
    onOpenArticle: (Long, ReaderQueueSource) -> Unit = { _, _ -> },
    onOpenSearch: (SearchScope) -> Unit = {},
    pendingSubscriptionsMessage: SubscriptionsSnackbarMessage?,
    onSubscriptionsMessageShown: (Long) -> Unit,
) {
    val context = LocalContext.current
    val customTabToolbarColor = MaterialTheme.colorScheme.surface.toArgb()
    val scopedViewModel: FeedViewModel = viewModel(
        factory = loomfeedViewModelFactory { container ->
            FeedViewModel(
                feedRepository = container.feedRepository,
                clock = container.clock,
                scope = scope,
            )
        },
    )
    val uiState by scopedViewModel.uiState.collectAsStateWithLifecycle()
    val articles = scopedViewModel.articles.collectAsLazyPagingItems()

    LaunchedEffect(uiState.isInitialLoadComplete, uiState.scopeExists) {
        if (uiState.isInitialLoadComplete && !uiState.scopeExists) {
            onNavigateBack()
        }
    }

    val callbacks = remember(scopedViewModel, context, customTabToolbarColor, preferCustomTabs) {
        buildFeedAppCallbacks(scopedViewModel, context, customTabToolbarColor, preferCustomTabs)
    }

    ScopedArticleListContent(
        uiState = uiState,
        articles = articles,
        nowEpochMillis = nowEpochMillis,
        callbacks = callbacks,
        onNavigateBack = onNavigateBack,
        onEditFeed = onEditFeed,
        onViewFailingFeeds = onViewFailingFeeds,
        onOpenArticle = onOpenArticle,
        onOpenSearch = onOpenSearch,
        pendingSubscriptionsMessage = pendingSubscriptionsMessage,
        onSubscriptionsMessageShown = onSubscriptionsMessageShown,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScopedArticleListContent(
    uiState: FeedUiState,
    articles: LazyPagingItems<ArticleListItem>,
    nowEpochMillis: Long,
    callbacks: FeedAppCallbacks,
    onNavigateBack: () -> Unit,
    onEditFeed: (Feed) -> Unit,
    onViewFailingFeeds: () -> Unit = {},
    onOpenArticle: (Long, ReaderQueueSource) -> Unit = { _, _ -> },
    onOpenSearch: (SearchScope) -> Unit = {},
    pendingSubscriptionsMessage: SubscriptionsSnackbarMessage? = null,
    onSubscriptionsMessageShown: (Long) -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }

    FeedSnackbarEffect(
        snackbarHostState = snackbarHostState,
        message = uiState.pendingMessage,
        onUndoMarkAsRead = callbacks.onUndoMarkAsRead,
        onMessageShown = callbacks.onMessageShown,
        onViewFailingFeeds = onViewFailingFeeds,
    )

    SimpleSnackbarEffect(
        snackbarHostState = snackbarHostState,
        messageId = pendingSubscriptionsMessage?.id,
        messageText = pendingSubscriptionsMessage?.let { formatSubscriptionsSnackbarMessage(it) },
        onMessageShown = onSubscriptionsMessageShown,
        enabled = uiState.scopeExists,
    )

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = uiState.scopeTitle.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.cd_navigate_back),
                        )
                    }
                },
                actions = {
                    if (uiState.totalCount > 0) {
                        val searchScope = when (val currentScope = uiState.scope) {
                            ArticleListScope.All -> SearchScope.All
                            is ArticleListScope.Folder -> SearchScope.Folder(currentScope.folderId)
                            is ArticleListScope.Feed -> SearchScope.Feed(currentScope.feedId)
                        }
                        IconButton(onClick = { onOpenSearch(searchScope) }) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_search),
                                contentDescription = stringResource(R.string.cd_search),
                            )
                        }
                    }
                    IconButton(
                        onClick = callbacks.onOpenMarkAllAsRead,
                        enabled = uiState.unreadCount > 0,
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_done_all),
                            contentDescription = stringResource(R.string.cd_mark_all_as_read),
                        )
                    }
                    uiState.scopeFeed?.let { feed ->
                        IconButton(onClick = { onEditFeed(feed) }) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_edit),
                                contentDescription = stringResource(R.string.cd_edit_feed),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        FeedScreen(
            uiState = uiState,
            articles = articles,
            nowEpochMillis = nowEpochMillis,
            onSelectFilter = callbacks.onSelectFilter,
            onManualSync = callbacks.onManualSync,
            onAddFeedClick = {},
            onImportOpmlClick = {},
            onArticleClick = { article ->
                callbacks.onArticleClick(article)
                val queueSource = when (val currentScope = uiState.scope) {
                    ArticleListScope.All -> ReaderQueueSource.AllArticles(uiState.selectedFilter)
                    is ArticleListScope.Folder -> ReaderQueueSource.FolderArticles(
                        folderId = currentScope.folderId,
                        filter = uiState.selectedFilter,
                    )
                    is ArticleListScope.Feed -> ReaderQueueSource.FeedArticles(
                        feedId = currentScope.feedId,
                        filter = uiState.selectedFilter,
                    )
                }
                onOpenArticle(article.id, queueSource)
            },
            onArticleLongPress = callbacks.onArticleLongPress,
            onSwipeToggleRead = callbacks.onSwipeToggleRead,
            onSwipeToggleStarred = callbacks.onSwipeToggleStarred,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        )
    }

    val contextMenuArticle = uiState.contextMenuArticle
    if (contextMenuArticle != null) {
        ArticleContextMenuSheet(
            article = contextMenuArticle,
            onToggleRead = callbacks.onContextToggleRead,
            onToggleStarred = callbacks.onContextToggleStarred,
            onShare = { callbacks.onShareArticle(contextMenuArticle) },
            onOpenOriginal = { callbacks.onOpenOriginalArticle(contextMenuArticle) },
            onDismissRequest = callbacks.onDismissArticleContextMenu,
        )
    }

    val markAllDialog = uiState.markAllAsReadDialog
    if (markAllDialog != null) {
        MarkAllAsReadDialog(
            unreadCount = markAllDialog.unreadCountSnapshot,
            onConfirm = callbacks.onConfirmMarkAllAsRead,
            onDismissRequest = callbacks.onDismissMarkAllAsRead,
        )
    }
}
