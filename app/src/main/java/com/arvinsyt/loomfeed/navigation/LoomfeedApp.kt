package com.arvinsyt.loomfeed.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.ui.AddFeedModalBottomSheet
import com.arvinsyt.loomfeed.core.ui.ArticleContextMenuSheet
import com.arvinsyt.loomfeed.core.ui.DetachedUnstarConfirmDialog
import com.arvinsyt.loomfeed.core.ui.MarkAllAsReadDialog
import com.arvinsyt.loomfeed.core.ui.openArticleInBrowser
import com.arvinsyt.loomfeed.core.ui.shareArticle
import com.arvinsyt.loomfeed.di.LoomfeedApplication
import com.arvinsyt.loomfeed.di.loomfeedViewModelFactory
import com.arvinsyt.loomfeed.feature.feed.FeedScreen
import com.arvinsyt.loomfeed.feature.feed.FeedSnackbarMessage
import com.arvinsyt.loomfeed.feature.feed.FeedUiState
import com.arvinsyt.loomfeed.feature.feed.FeedViewModel
import com.arvinsyt.loomfeed.feature.feed.formatFeedSnackbarActionLabel
import com.arvinsyt.loomfeed.feature.feed.formatFeedSnackbarMessage
import com.arvinsyt.loomfeed.feature.starred.StarredScreen
import com.arvinsyt.loomfeed.feature.starred.StarredUiState
import com.arvinsyt.loomfeed.feature.starred.StarredViewModel
import com.arvinsyt.loomfeed.feature.starred.formatStarredSnackbarMessage
import com.arvinsyt.loomfeed.feature.subscriptions.DeleteFolderConfirmDialog
import com.arvinsyt.loomfeed.feature.subscriptions.EditFeedModalBottomSheet
import com.arvinsyt.loomfeed.feature.subscriptions.FolderDirectorySection
import com.arvinsyt.loomfeed.feature.subscriptions.FolderEditorDialog
import com.arvinsyt.loomfeed.feature.subscriptions.SubscriptionsScreen
import com.arvinsyt.loomfeed.feature.subscriptions.SubscriptionsUiState
import com.arvinsyt.loomfeed.feature.subscriptions.SubscriptionsViewModel
import com.arvinsyt.loomfeed.feature.subscriptions.formatSubscriptionsSnackbarMessage
import kotlinx.coroutines.flow.flowOf

private const val PREVIEW_NOW_EPOCH_MILLIS = 1_767_000_000_000L

@Immutable
internal data class FeedAppCallbacks(
    val onSelectFilter: (FeedFilter) -> Unit = {},
    val onManualSync: () -> Unit = {},
    val onOpenAddFeedSheet: () -> Unit = {},
    val onDismissAddFeedSheet: () -> Unit = {},
    val onAddFeedUrlChanged: (String) -> Unit = {},
    val onSelectAddFeedFolder: (Long?) -> Unit = {},
    val onDiscoverFeeds: () -> Unit = {},
    val onToggleDiscoveredCandidate: (String) -> Unit = {},
    val onSubscribeSelectedFeeds: () -> Unit = {},
    val onImportOpmlClick: () -> Unit = {},
    val onArticleClick: (ArticleListItem) -> Unit = {},
    val onArticleLongPress: (ArticleListItem) -> Unit = {},
    val onSwipeToggleRead: (ArticleListItem) -> Unit = {},
    val onSwipeToggleStarred: (ArticleListItem) -> Unit = {},
    val onUndoMarkAsRead: (Long, Long) -> Unit = { _, _ -> },
    val onContextToggleRead: () -> Unit = {},
    val onContextToggleStarred: () -> Unit = {},
    val onDismissArticleContextMenu: () -> Unit = {},
    val onShareArticle: (ArticleListItem) -> Unit = {},
    val onOpenOriginalArticle: (ArticleListItem) -> Unit = {},
    val onOpenMarkAllAsRead: () -> Unit = {},
    val onConfirmMarkAllAsRead: () -> Unit = {},
    val onDismissMarkAllAsRead: () -> Unit = {},
    val onMessageShown: (Long) -> Unit = {},
)

@Immutable
internal data class StarredAppCallbacks(
    val onArticleClick: (ArticleListItem) -> Unit = {},
    val onArticleLongPress: (ArticleListItem) -> Unit = {},
    val onSwipeToggleRead: (ArticleListItem) -> Unit = {},
    val onSwipeToggleStarred: (ArticleListItem) -> Unit = {},
    val onContextToggleRead: () -> Unit = {},
    val onContextToggleStarred: () -> Unit = {},
    val onDismissArticleContextMenu: () -> Unit = {},
    val onConfirmUnstarDetached: () -> Unit = {},
    val onDismissUnstarDetached: () -> Unit = {},
    val onShareArticle: (ArticleListItem) -> Unit = {},
    val onOpenOriginalArticle: (ArticleListItem) -> Unit = {},
    val onMessageShown: (Long) -> Unit = {},
)

@Immutable
internal data class SubscriptionsAppCallbacks(
    val onOpenCreateFolder: () -> Unit = {},
    val onOpenRenameFolder: (Folder) -> Unit = {},
    val onFolderNameChanged: (String) -> Unit = {},
    val onSubmitFolderEditor: () -> Unit = {},
    val onDismissFolderEditor: () -> Unit = {},
    val onOpenDeleteFolder: (FolderDirectorySection) -> Unit = {},
    val onConfirmDeleteFolder: () -> Unit = {},
    val onDismissDeleteFolder: () -> Unit = {},
    val onOpenEditFeed: (Feed) -> Unit = {},
    val onEditFeedCustomTitleChanged: (String) -> Unit = {},
    val onEditFeedFolderSelected: (Long?) -> Unit = {},
    val onSaveFeedEdits: () -> Unit = {},
    val onRetrySyncFeed: (Feed) -> Unit = {},
    val onRequestUnsubscribeFeed: () -> Unit = {},
    val onDismissUnsubscribeConfirm: () -> Unit = {},
    val onConfirmUnsubscribeFeed: () -> Unit = {},
    val onDismissEditFeedSheet: () -> Unit = {},
    val onMessageShown: (Long) -> Unit = {},
)

@Composable
fun LoomfeedApp(
    modifier: Modifier = Modifier,
) {
    if (LocalInspectionMode.current) {
        val emptyItems = flowOf(PagingData.empty<ArticleListItem>()).collectAsLazyPagingItems()
        LoomfeedAppContent(
            feedUiState = FeedUiState(),
            feedArticles = emptyItems,
            nowEpochMillis = PREVIEW_NOW_EPOCH_MILLIS,
            callbacks = FeedAppCallbacks(),
            modifier = modifier,
        )
        return
    }

    val context = LocalContext.current
    val clock = remember(context) {
        (context.applicationContext as LoomfeedApplication).appContainer.clock
    }
    val feedViewModel: FeedViewModel = viewModel(
        factory = loomfeedViewModelFactory { container ->
            FeedViewModel(
                feedRepository = container.feedRepository,
                clock = container.clock,
                scope = ArticleListScope.All,
            )
        },
    )
    val starredViewModel: StarredViewModel = viewModel(
        factory = loomfeedViewModelFactory { container ->
            StarredViewModel(feedRepository = container.feedRepository)
        },
    )
    val subscriptionsViewModel: SubscriptionsViewModel = viewModel(
        factory = loomfeedViewModelFactory { container ->
            SubscriptionsViewModel(feedRepository = container.feedRepository)
        },
    )

    val feedUiState by feedViewModel.uiState.collectAsStateWithLifecycle()
    val feedArticles = feedViewModel.articles.collectAsLazyPagingItems()
    val starredUiState by starredViewModel.uiState.collectAsStateWithLifecycle()
    val starredArticles = starredViewModel.articles.collectAsLazyPagingItems()
    val subscriptionsUiState by subscriptionsViewModel.uiState.collectAsStateWithLifecycle()
    val customTabToolbarColor = MaterialTheme.colorScheme.surface.toArgb()

    LoomfeedAppContent(
        feedUiState = feedUiState,
        feedArticles = feedArticles,
        nowEpochMillis = clock.now().toEpochMilli(),
        callbacks = FeedAppCallbacks(
            onSelectFilter = feedViewModel::selectFilter,
            onManualSync = feedViewModel::onManualSync,
            onOpenAddFeedSheet = { feedViewModel.openAddFeedSheet() },
            onDismissAddFeedSheet = feedViewModel::dismissAddFeedSheet,
            onAddFeedUrlChanged = feedViewModel::onAddFeedUrlChanged,
            onSelectAddFeedFolder = feedViewModel::onAddFeedFolderSelected,
            onDiscoverFeeds = feedViewModel::discoverFeeds,
            onToggleDiscoveredCandidate = feedViewModel::toggleDiscoveredCandidate,
            onSubscribeSelectedFeeds = feedViewModel::subscribeSelectedFeeds,
            onImportOpmlClick = feedViewModel::onImportOpmlClick,
            onArticleClick = feedViewModel::onArticleClick,
            onArticleLongPress = feedViewModel::onArticleLongPress,
            onSwipeToggleRead = feedViewModel::toggleArticleReadStatus,
            onSwipeToggleStarred = feedViewModel::toggleArticleStarredStatus,
            onUndoMarkAsRead = feedViewModel::onUndoMarkAsRead,
            onContextToggleRead = feedViewModel::onContextToggleRead,
            onContextToggleStarred = feedViewModel::onContextToggleStarred,
            onDismissArticleContextMenu = feedViewModel::dismissArticleContextMenu,
            onShareArticle = { article ->
                feedViewModel.dismissArticleContextMenu()
                shareArticle(context, article.title, article.canonicalLink)
            },
            onOpenOriginalArticle = { article ->
                feedViewModel.dismissArticleContextMenu()
                article.canonicalLink?.let { url ->
                    openArticleInBrowser(context, url, customTabToolbarColor)
                }
            },
            onOpenMarkAllAsRead = feedViewModel::openMarkAllAsReadDialog,
            onConfirmMarkAllAsRead = feedViewModel::confirmMarkAllAsRead,
            onDismissMarkAllAsRead = feedViewModel::dismissMarkAllAsReadDialog,
            onMessageShown = feedViewModel::onMessageShown,
        ),
        starredUiState = starredUiState,
        starredArticles = starredArticles,
        starredCallbacks = StarredAppCallbacks(
            onArticleClick = starredViewModel::onArticleClick,
            onArticleLongPress = starredViewModel::onArticleLongPress,
            onSwipeToggleRead = starredViewModel::toggleArticleReadStatus,
            onSwipeToggleStarred = starredViewModel::requestToggleStarred,
            onContextToggleRead = starredViewModel::onContextToggleRead,
            onContextToggleStarred = starredViewModel::onContextToggleStarred,
            onDismissArticleContextMenu = starredViewModel::dismissArticleContextMenu,
            onConfirmUnstarDetached = starredViewModel::confirmUnstarDetachedArticle,
            onDismissUnstarDetached = starredViewModel::dismissDetachedUnstarDialog,
            onShareArticle = { article ->
                starredViewModel.dismissArticleContextMenu()
                shareArticle(context, article.title, article.canonicalLink)
            },
            onOpenOriginalArticle = { article ->
                starredViewModel.dismissArticleContextMenu()
                article.canonicalLink?.let { url ->
                    openArticleInBrowser(context, url, customTabToolbarColor)
                }
            },
            onMessageShown = starredViewModel::onMessageShown,
        ),
        subscriptionsUiState = subscriptionsUiState,
        subscriptionsCallbacks = SubscriptionsAppCallbacks(
            onOpenCreateFolder = subscriptionsViewModel::openCreateFolderDialog,
            onOpenRenameFolder = subscriptionsViewModel::openRenameFolderDialog,
            onFolderNameChanged = subscriptionsViewModel::onFolderNameInputChanged,
            onSubmitFolderEditor = subscriptionsViewModel::submitFolderEditor,
            onDismissFolderEditor = subscriptionsViewModel::dismissFolderEditorDialog,
            onOpenDeleteFolder = subscriptionsViewModel::openDeleteFolderDialog,
            onConfirmDeleteFolder = subscriptionsViewModel::confirmDeleteFolder,
            onDismissDeleteFolder = subscriptionsViewModel::dismissDeleteFolderDialog,
            onOpenEditFeed = subscriptionsViewModel::openEditFeedSheet,
            onEditFeedCustomTitleChanged = subscriptionsViewModel::onEditFeedCustomTitleChanged,
            onEditFeedFolderSelected = subscriptionsViewModel::onEditFeedFolderSelected,
            onSaveFeedEdits = subscriptionsViewModel::saveFeedEdits,
            onRetrySyncFeed = subscriptionsViewModel::retrySyncFeed,
            onRequestUnsubscribeFeed = subscriptionsViewModel::requestUnsubscribeFeed,
            onDismissUnsubscribeConfirm = subscriptionsViewModel::dismissUnsubscribeConfirm,
            onConfirmUnsubscribeFeed = subscriptionsViewModel::confirmUnsubscribeFeed,
            onDismissEditFeedSheet = subscriptionsViewModel::dismissEditFeedSheet,
            onMessageShown = subscriptionsViewModel::onMessageShown,
        ),
        scopedArticlesRoute = { scope, onNavigateBack ->
            ScopedArticleListRoute(
                scope = scope,
                nowEpochMillis = clock.now().toEpochMilli(),
                onNavigateBack = onNavigateBack,
                onEditFeed = subscriptionsViewModel::openEditFeedSheet,
            )
        },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LoomfeedAppContent(
    feedUiState: FeedUiState,
    feedArticles: LazyPagingItems<ArticleListItem>,
    nowEpochMillis: Long,
    callbacks: FeedAppCallbacks,
    modifier: Modifier = Modifier,
    starredUiState: StarredUiState = StarredUiState(),
    starredArticles: LazyPagingItems<ArticleListItem>? = null,
    starredCallbacks: StarredAppCallbacks = StarredAppCallbacks(),
    subscriptionsUiState: SubscriptionsUiState = SubscriptionsUiState(),
    subscriptionsCallbacks: SubscriptionsAppCallbacks = SubscriptionsAppCallbacks(),
    scopedArticlesRoute: (@Composable (ArticleListScope, () -> Unit) -> Unit)? = null,
) {
    val resolvedStarredArticles = starredArticles
        ?: remember { flowOf(PagingData.empty<ArticleListItem>()) }.collectAsLazyPagingItems()

    var currentTab by rememberSaveable { mutableStateOf(TopLevelTab.FEED) }
    val feedBackStack = rememberNavBackStack(LoomfeedDestination.Feed)
    val starredBackStack = rememberNavBackStack(LoomfeedDestination.Starred)
    val subscriptionsBackStack = rememberNavBackStack(LoomfeedDestination.Subscriptions)
    val tabBackStacks: Map<TopLevelTab, NavBackStack<NavKey>> = remember(
        feedBackStack,
        starredBackStack,
        subscriptionsBackStack,
    ) {
        mapOf(
            TopLevelTab.FEED to feedBackStack,
            TopLevelTab.STARRED to starredBackStack,
            TopLevelTab.SUBSCRIPTIONS to subscriptionsBackStack,
        )
    }

    val activeStack = tabBackStacks.getValue(currentTab)
    val isTopLevelRoute = activeStack.size <= 1

    val snackbarHostState = remember { SnackbarHostState() }

    val pendingFeedMessage = feedUiState.pendingMessage
    val pendingFeedMessageText = pendingFeedMessage?.let { formatFeedSnackbarMessage(it) }
    val pendingFeedActionLabel = pendingFeedMessage?.let { formatFeedSnackbarActionLabel(it) }
    LaunchedEffect(pendingFeedMessage?.id) {
        if (pendingFeedMessage != null && pendingFeedMessageText != null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = pendingFeedMessageText,
                actionLabel = pendingFeedActionLabel,
                duration = SnackbarDuration.Short,
            )
            if (
                result == SnackbarResult.ActionPerformed &&
                pendingFeedMessage is FeedSnackbarMessage.MarkedReadWithUndo
            ) {
                callbacks.onUndoMarkAsRead(pendingFeedMessage.articleId, pendingFeedMessage.id)
            } else {
                callbacks.onMessageShown(pendingFeedMessage.id)
            }
        }
    }

    val pendingStarredMessage = starredUiState.pendingMessage
    val pendingStarredMessageText = pendingStarredMessage?.let { formatStarredSnackbarMessage(it) }
    LaunchedEffect(pendingStarredMessage?.id) {
        if (pendingStarredMessage != null && pendingStarredMessageText != null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = pendingStarredMessageText,
                duration = SnackbarDuration.Short,
            )
            starredCallbacks.onMessageShown(pendingStarredMessage.id)
        }
    }

    val pendingSubsMessage = subscriptionsUiState.pendingMessage
    val pendingSubsMessageText = pendingSubsMessage?.let { formatSubscriptionsSnackbarMessage(it) }
    LaunchedEffect(pendingSubsMessage?.id) {
        if (pendingSubsMessage != null && pendingSubsMessageText != null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = pendingSubsMessageText,
                duration = SnackbarDuration.Short,
            )
            subscriptionsCallbacks.onMessageShown(pendingSubsMessage.id)
        }
    }

    val popActiveStack: () -> Unit = {
        val stack = tabBackStacks.getValue(currentTab)
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
        }
    }

    val decorators = listOf(
        rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
        rememberViewModelStoreNavEntryDecorator(),
    )
    val provider = entryProvider<NavKey> {
        entry<LoomfeedDestination.Feed> {
            FeedScreen(
                uiState = feedUiState,
                articles = feedArticles,
                nowEpochMillis = nowEpochMillis,
                onSelectFilter = callbacks.onSelectFilter,
                onManualSync = callbacks.onManualSync,
                onAddFeedClick = callbacks.onOpenAddFeedSheet,
                onImportOpmlClick = callbacks.onImportOpmlClick,
                onArticleClick = callbacks.onArticleClick,
                onArticleLongPress = callbacks.onArticleLongPress,
                onSwipeToggleRead = callbacks.onSwipeToggleRead,
                onSwipeToggleStarred = callbacks.onSwipeToggleStarred,
            )
        }
        entry<LoomfeedDestination.Starred> {
            StarredScreen(
                uiState = starredUiState,
                articles = resolvedStarredArticles,
                nowEpochMillis = nowEpochMillis,
                onArticleClick = starredCallbacks.onArticleClick,
                onArticleLongPress = starredCallbacks.onArticleLongPress,
                onSwipeToggleRead = starredCallbacks.onSwipeToggleRead,
                onSwipeToggleStarred = starredCallbacks.onSwipeToggleStarred,
            )
        }
        entry<LoomfeedDestination.Subscriptions> {
            SubscriptionsScreen(
                uiState = subscriptionsUiState,
                onAddFeedClick = callbacks.onOpenAddFeedSheet,
                onImportOpmlClick = callbacks.onImportOpmlClick,
                onFolderClick = { folder ->
                    subscriptionsBackStack.add(LoomfeedDestination.FolderArticles(folder.id))
                },
                onRenameFolderClick = subscriptionsCallbacks.onOpenRenameFolder,
                onDeleteFolderClick = subscriptionsCallbacks.onOpenDeleteFolder,
                onFeedClick = { feed ->
                    subscriptionsBackStack.add(LoomfeedDestination.FeedArticles(feed.id))
                },
                onEditFeedClick = subscriptionsCallbacks.onOpenEditFeed,
            )
        }
        entry<LoomfeedDestination.FolderArticles> { key ->
            scopedArticlesRoute?.invoke(ArticleListScope.Folder(key.folderId), popActiveStack)
        }
        entry<LoomfeedDestination.FeedArticles> { key ->
            scopedArticlesRoute?.invoke(ArticleListScope.Feed(key.feedId), popActiveStack)
        }
    }

    val decoratedEntriesByTab: Map<TopLevelTab, List<NavEntry<NavKey>>> =
        tabBackStacks.mapValues { (_, stack) ->
            rememberDecoratedNavEntries(
                backStack = stack,
                entryDecorators = decorators,
                entryProvider = provider,
            )
        }

    val activeEntries: List<NavEntry<NavKey>> = buildList {
        if (currentTab != TopLevelTab.FEED) {
            addAll(decoratedEntriesByTab.getValue(TopLevelTab.FEED))
        }
        addAll(decoratedEntriesByTab.getValue(currentTab))
    }

    val motionScheme = MaterialTheme.motionScheme
    val tabCrossfade: () -> ContentTransform = {
        fadeIn(motionScheme.defaultEffectsSpec()) togetherWith
            fadeOut(motionScheme.defaultEffectsSpec())
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            if (isTopLevelRoute) {
                MediumFlexibleTopAppBar(
                    title = {
                        Text(text = stringResource(currentTab.labelRes))
                    },
                    actions = {
                        if (currentTab == TopLevelTab.FEED && feedUiState.hasActiveFeeds) {
                            IconButton(
                                onClick = callbacks.onOpenMarkAllAsRead,
                                enabled = feedUiState.unreadCount > 0,
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_done_all),
                                    contentDescription = stringResource(R.string.cd_mark_all_as_read),
                                )
                            }
                        }
                        if (currentTab == TopLevelTab.FEED) {
                            IconButton(onClick = callbacks.onOpenAddFeedSheet) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_add),
                                    contentDescription = stringResource(R.string.cd_add_feed),
                                )
                            }
                        }
                        if (currentTab == TopLevelTab.SUBSCRIPTIONS) {
                            IconButton(onClick = subscriptionsCallbacks.onOpenCreateFolder) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_create_new_folder),
                                    contentDescription = stringResource(R.string.cd_create_folder),
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                )
            }
        },
        snackbarHost = {
            if (isTopLevelRoute) {
                SnackbarHost(hostState = snackbarHostState)
            }
        },
        bottomBar = {
            if (isTopLevelRoute) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    TopLevelTab.entries.forEach { tab ->
                        val selected = tab == currentTab
                        val label = stringResource(tab.labelRes)
                        NavigationBarItem(
                            selected = selected,
                            onClick = { currentTab = tab },
                            icon = {
                                if (tab == TopLevelTab.FEED && feedUiState.unreadCount > 0) {
                                    val badgeLabel = if (feedUiState.unreadCount > 99) {
                                        stringResource(R.string.badge_overflow_99)
                                    } else {
                                        feedUiState.unreadCount.toString()
                                    }
                                    BadgedBox(
                                        badge = {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.primary,
                                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                            ) {
                                                Text(text = badgeLabel)
                                            }
                                        },
                                    ) {
                                        Icon(
                                            painter = painterResource(
                                                id = if (selected) tab.selectedIconRes else tab.unselectedIconRes,
                                            ),
                                            contentDescription = null,
                                        )
                                    }
                                } else {
                                    Icon(
                                        painter = painterResource(
                                            id = if (selected) tab.selectedIconRes else tab.unselectedIconRes,
                                        ),
                                        contentDescription = null,
                                    )
                                }
                            },
                            label = {
                                Text(text = label)
                            },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavDisplay(
            entries = activeEntries,
            onBack = {
                val stack = tabBackStacks.getValue(currentTab)
                if (stack.size > 1) {
                    stack.removeAt(stack.lastIndex)
                } else if (currentTab != TopLevelTab.FEED) {
                    currentTab = TopLevelTab.FEED
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            transitionSpec = { tabCrossfade() },
            popTransitionSpec = { tabCrossfade() },
            predictivePopTransitionSpec = { tabCrossfade() },
        )
    }

    if (feedUiState.addFeedSheet.isOpen) {
        AddFeedModalBottomSheet(
            state = feedUiState.addFeedSheet,
            folders = feedUiState.folders,
            onUrlInputChange = callbacks.onAddFeedUrlChanged,
            onSelectFolder = callbacks.onSelectAddFeedFolder,
            onDiscover = callbacks.onDiscoverFeeds,
            onToggleCandidate = callbacks.onToggleDiscoveredCandidate,
            onSubscribeSelected = callbacks.onSubscribeSelectedFeeds,
            onDismissRequest = callbacks.onDismissAddFeedSheet,
        )
    }

    val contextMenuArticle = feedUiState.contextMenuArticle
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

    val starredContextArticle = starredUiState.contextMenuArticle
    if (starredContextArticle != null) {
        ArticleContextMenuSheet(
            article = starredContextArticle,
            onToggleRead = starredCallbacks.onContextToggleRead,
            onToggleStarred = starredCallbacks.onContextToggleStarred,
            onShare = { starredCallbacks.onShareArticle(starredContextArticle) },
            onOpenOriginal = { starredCallbacks.onOpenOriginalArticle(starredContextArticle) },
            onDismissRequest = starredCallbacks.onDismissArticleContextMenu,
        )
    }

    if (starredUiState.pendingDetachedUnstarArticle != null) {
        DetachedUnstarConfirmDialog(
            onConfirm = starredCallbacks.onConfirmUnstarDetached,
            onDismissRequest = starredCallbacks.onDismissUnstarDetached,
        )
    }

    val markAllDialog = feedUiState.markAllAsReadDialog
    if (markAllDialog != null) {
        MarkAllAsReadDialog(
            unreadCount = markAllDialog.unreadCountSnapshot,
            onConfirm = callbacks.onConfirmMarkAllAsRead,
            onDismissRequest = callbacks.onDismissMarkAllAsRead,
        )
    }

    val folderEditorDialog = subscriptionsUiState.folderEditorDialog
    if (folderEditorDialog != null) {
        FolderEditorDialog(
            state = folderEditorDialog,
            onNameChange = subscriptionsCallbacks.onFolderNameChanged,
            onConfirm = subscriptionsCallbacks.onSubmitFolderEditor,
            onDismissRequest = subscriptionsCallbacks.onDismissFolderEditor,
        )
    }

    val deleteFolderDialog = subscriptionsUiState.deleteFolderDialog
    if (deleteFolderDialog != null) {
        DeleteFolderConfirmDialog(
            state = deleteFolderDialog,
            onConfirm = subscriptionsCallbacks.onConfirmDeleteFolder,
            onDismissRequest = subscriptionsCallbacks.onDismissDeleteFolder,
        )
    }

    val editFeedSheet = subscriptionsUiState.editFeedSheet
    if (editFeedSheet != null) {
        EditFeedModalBottomSheet(
            state = editFeedSheet,
            folders = subscriptionsUiState.folders,
            isRetrying = editFeedSheet.feed.id in subscriptionsUiState.inFlightFeedIds,
            onCustomTitleChange = subscriptionsCallbacks.onEditFeedCustomTitleChanged,
            onSelectFolder = subscriptionsCallbacks.onEditFeedFolderSelected,
            onSave = subscriptionsCallbacks.onSaveFeedEdits,
            onRetrySync = { subscriptionsCallbacks.onRetrySyncFeed(editFeedSheet.feed) },
            onRequestUnsubscribe = subscriptionsCallbacks.onRequestUnsubscribeFeed,
            onDismissUnsubscribeConfirm = subscriptionsCallbacks.onDismissUnsubscribeConfirm,
            onConfirmUnsubscribe = subscriptionsCallbacks.onConfirmUnsubscribeFeed,
            onDismissRequest = subscriptionsCallbacks.onDismissEditFeedSheet,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScopedArticleListRoute(
    scope: ArticleListScope,
    nowEpochMillis: Long,
    onNavigateBack: () -> Unit,
    onEditFeed: (Feed) -> Unit,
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

    ScopedArticleListContent(
        uiState = uiState,
        articles = articles,
        nowEpochMillis = nowEpochMillis,
        onNavigateBack = onNavigateBack,
        onEditFeed = onEditFeed,
        onSelectFilter = scopedViewModel::selectFilter,
        onManualSync = scopedViewModel::onManualSync,
        onArticleClick = scopedViewModel::onArticleClick,
        onArticleLongPress = scopedViewModel::onArticleLongPress,
        onSwipeToggleRead = scopedViewModel::toggleArticleReadStatus,
        onSwipeToggleStarred = scopedViewModel::toggleArticleStarredStatus,
        onUndoMarkAsRead = scopedViewModel::onUndoMarkAsRead,
        onContextToggleRead = scopedViewModel::onContextToggleRead,
        onContextToggleStarred = scopedViewModel::onContextToggleStarred,
        onDismissArticleContextMenu = scopedViewModel::dismissArticleContextMenu,
        onShareArticle = { article ->
            scopedViewModel.dismissArticleContextMenu()
            shareArticle(context, article.title, article.canonicalLink)
        },
        onOpenOriginalArticle = { article ->
            scopedViewModel.dismissArticleContextMenu()
            article.canonicalLink?.let { url ->
                openArticleInBrowser(context, url, customTabToolbarColor)
            }
        },
        onOpenMarkAllAsRead = scopedViewModel::openMarkAllAsReadDialog,
        onConfirmMarkAllAsRead = scopedViewModel::confirmMarkAllAsRead,
        onDismissMarkAllAsRead = scopedViewModel::dismissMarkAllAsReadDialog,
        onMessageShown = scopedViewModel::onMessageShown,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScopedArticleListContent(
    uiState: FeedUiState,
    articles: LazyPagingItems<ArticleListItem>,
    nowEpochMillis: Long,
    onNavigateBack: () -> Unit,
    onEditFeed: (Feed) -> Unit,
    onSelectFilter: (FeedFilter) -> Unit,
    onManualSync: () -> Unit,
    onArticleClick: (ArticleListItem) -> Unit,
    onArticleLongPress: (ArticleListItem) -> Unit,
    onSwipeToggleRead: (ArticleListItem) -> Unit,
    onSwipeToggleStarred: (ArticleListItem) -> Unit,
    onUndoMarkAsRead: (Long, Long) -> Unit,
    onContextToggleRead: () -> Unit,
    onContextToggleStarred: () -> Unit,
    onDismissArticleContextMenu: () -> Unit,
    onShareArticle: (ArticleListItem) -> Unit,
    onOpenOriginalArticle: (ArticleListItem) -> Unit,
    onOpenMarkAllAsRead: () -> Unit,
    onConfirmMarkAllAsRead: () -> Unit,
    onDismissMarkAllAsRead: () -> Unit,
    onMessageShown: (Long) -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val pendingMessage = uiState.pendingMessage
    val pendingMessageText = pendingMessage?.let { formatFeedSnackbarMessage(it) }
    val pendingActionLabel = pendingMessage?.let { formatFeedSnackbarActionLabel(it) }
    LaunchedEffect(pendingMessage?.id) {
        if (pendingMessage != null && pendingMessageText != null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = pendingMessageText,
                actionLabel = pendingActionLabel,
                duration = SnackbarDuration.Short,
            )
            if (
                result == SnackbarResult.ActionPerformed &&
                pendingMessage is FeedSnackbarMessage.MarkedReadWithUndo
            ) {
                onUndoMarkAsRead(pendingMessage.articleId, pendingMessage.id)
            } else {
                onMessageShown(pendingMessage.id)
            }
        }
    }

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
                    IconButton(
                        onClick = onOpenMarkAllAsRead,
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
            onSelectFilter = onSelectFilter,
            onManualSync = onManualSync,
            onAddFeedClick = {},
            onImportOpmlClick = {},
            onArticleClick = onArticleClick,
            onArticleLongPress = onArticleLongPress,
            onSwipeToggleRead = onSwipeToggleRead,
            onSwipeToggleStarred = onSwipeToggleStarred,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        )
    }

    val contextMenuArticle = uiState.contextMenuArticle
    if (contextMenuArticle != null) {
        ArticleContextMenuSheet(
            article = contextMenuArticle,
            onToggleRead = onContextToggleRead,
            onToggleStarred = onContextToggleStarred,
            onShare = { onShareArticle(contextMenuArticle) },
            onOpenOriginal = { onOpenOriginalArticle(contextMenuArticle) },
            onDismissRequest = onDismissArticleContextMenu,
        )
    }

    val markAllDialog = uiState.markAllAsReadDialog
    if (markAllDialog != null) {
        MarkAllAsReadDialog(
            unreadCount = markAllDialog.unreadCountSnapshot,
            onConfirm = onConfirmMarkAllAsRead,
            onDismissRequest = onDismissMarkAllAsRead,
        )
    }
}
