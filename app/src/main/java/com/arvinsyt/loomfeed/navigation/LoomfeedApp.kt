package com.arvinsyt.loomfeed.navigation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import com.arvinsyt.loomfeed.core.designsystem.LocalReduceMotion
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleListScope
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.model.OpmlTransferUiState
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.SearchScope
import com.arvinsyt.loomfeed.core.model.UserPreferences
import com.arvinsyt.loomfeed.core.ui.AddFeedModalBottomSheet
import com.arvinsyt.loomfeed.core.ui.ArticleContextMenuSheet
import com.arvinsyt.loomfeed.core.ui.DetachedUnstarConfirmDialog
import com.arvinsyt.loomfeed.core.ui.ImageLoadingPolicy
import com.arvinsyt.loomfeed.core.ui.LocalFaviconImageLoader
import com.arvinsyt.loomfeed.core.ui.LocalImageLoadingPolicy
import com.arvinsyt.loomfeed.core.ui.MarkAllAsReadDialog
import com.arvinsyt.loomfeed.core.ui.OpmlInitialSyncProgressBar
import com.arvinsyt.loomfeed.core.ui.OpmlTransferDialogsHost
import com.arvinsyt.loomfeed.core.ui.openExternalLink
import com.arvinsyt.loomfeed.core.ui.shareArticle
import com.arvinsyt.loomfeed.di.LoomfeedApplication
import com.arvinsyt.loomfeed.di.loomfeedViewModelFactory
import com.arvinsyt.loomfeed.feature.feed.FeedScreen
import com.arvinsyt.loomfeed.feature.feed.FeedUiState
import com.arvinsyt.loomfeed.feature.feed.FeedViewModel
import com.arvinsyt.loomfeed.feature.starred.StarredScreen
import com.arvinsyt.loomfeed.feature.starred.StarredUiState
import com.arvinsyt.loomfeed.feature.starred.StarredViewModel
import com.arvinsyt.loomfeed.feature.starred.formatStarredSnackbarMessage
import com.arvinsyt.loomfeed.feature.subscriptions.DeleteFolderConfirmDialog
import com.arvinsyt.loomfeed.feature.subscriptions.EditFeedModalBottomSheet
import com.arvinsyt.loomfeed.feature.subscriptions.FeedDiagnosticsModalBottomSheet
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
    val onRequestUnsubscribeFeed: () -> Unit = {},
    val onDismissUnsubscribeConfirm: () -> Unit = {},
    val onConfirmUnsubscribeFeed: () -> Unit = {},
    val onDismissEditFeedSheet: () -> Unit = {},
    val onOpenFeedDiagnostics: (Long) -> Unit = {},
    val onDismissFeedDiagnostics: () -> Unit = {},
    val onRetryFeed: (Long) -> Unit = {},
    val onRequestUnsubscribeDiagnosticFeed: () -> Unit = {},
    val onDismissDiagnosticUnsubscribeConfirm: () -> Unit = {},
    val onConfirmUnsubscribeDiagnosticFeed: () -> Unit = {},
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
    val application = remember(context) {
        context.applicationContext as LoomfeedApplication
    }
    val appContainer = application.appContainer
    val clock = appContainer.clock
    val userPreferences by appContainer.userPreferencesRepository.preferences
        .collectAsStateWithLifecycle(initialValue = UserPreferences())
    val networkStatus by appContainer.networkMonitor.status
        .collectAsStateWithLifecycle(initialValue = appContainer.networkMonitor.currentStatus())
    val imageLoadingPolicy = remember(userPreferences.loadImagesWifiOnly, networkStatus) {
        ImageLoadingPolicy(
            loadImagesWifiOnly = userPreferences.loadImagesWifiOnly,
            networkStatus = networkStatus,
        )
    }
    val preferCustomTabs = userPreferences.openLinksInCustomTabs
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
    val opmlTransferState by appContainer.opmlTransferCoordinator.transferState
        .collectAsStateWithLifecycle()
    val importOpmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val resolver = context.contentResolver
            appContainer.opmlTransferCoordinator.startImport {
                resolver.openInputStream(uri)
            }
        }
    }
    val customTabToolbarColor = MaterialTheme.colorScheme.surface.toArgb()
    val feedCallbacks = remember(
        feedViewModel,
        context,
        customTabToolbarColor,
        preferCustomTabs,
        importOpmlLauncher,
    ) {
        buildFeedAppCallbacks(
            viewModel = feedViewModel,
            context = context,
            customTabToolbarColor = customTabToolbarColor,
            preferCustomTabs = preferCustomTabs,
            onImportOpmlClick = { importOpmlLauncher.launch(arrayOf("*/*")) },
        )
    }

    CompositionLocalProvider(
        LocalImageLoadingPolicy provides imageLoadingPolicy,
        LocalFaviconImageLoader provides application.faviconImageLoader,
    ) {
        LoomfeedAppContent(
            feedUiState = feedUiState,
            feedArticles = feedArticles,
            nowEpochMillis = clock.now().toEpochMilli(),
            callbacks = feedCallbacks,
            opmlTransferState = opmlTransferState,
            onDismissOpmlImportSummary = appContainer.opmlTransferCoordinator::dismissImportSummary,
            onDismissOpmlImportError = appContainer.opmlTransferCoordinator::dismissImportError,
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
                        openExternalLink(
                            context = context,
                            url = url,
                            toolbarColor = customTabToolbarColor,
                            preferCustomTabs = preferCustomTabs,
                        )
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
                onRequestUnsubscribeFeed = subscriptionsViewModel::requestUnsubscribeFeed,
                onDismissUnsubscribeConfirm = subscriptionsViewModel::dismissUnsubscribeConfirm,
                onConfirmUnsubscribeFeed = subscriptionsViewModel::confirmUnsubscribeFeed,
                onDismissEditFeedSheet = subscriptionsViewModel::dismissEditFeedSheet,
                onOpenFeedDiagnostics = subscriptionsViewModel::openFeedDiagnostics,
                onDismissFeedDiagnostics = subscriptionsViewModel::dismissFeedDiagnostics,
                onRetryFeed = subscriptionsViewModel::retryFeed,
                onRequestUnsubscribeDiagnosticFeed = subscriptionsViewModel::requestUnsubscribeDiagnosticFeed,
                onDismissDiagnosticUnsubscribeConfirm = subscriptionsViewModel::dismissDiagnosticUnsubscribeConfirm,
                onConfirmUnsubscribeDiagnosticFeed = subscriptionsViewModel::confirmUnsubscribeDiagnosticFeed,
                onMessageShown = subscriptionsViewModel::onMessageShown,
            ),
            scopedArticlesRoute = { scope, onNavigateBack, onViewFailingFeeds, onOpenArticle, onOpenSearch ->
                ScopedArticleListRoute(
                    scope = scope,
                    nowEpochMillis = clock.now().toEpochMilli(),
                    preferCustomTabs = preferCustomTabs,
                    onNavigateBack = onNavigateBack,
                    onEditFeed = subscriptionsViewModel::openEditFeedSheet,
                    onViewFailingFeeds = onViewFailingFeeds,
                    onOpenArticle = onOpenArticle,
                    onOpenSearch = onOpenSearch,
                    pendingSubscriptionsMessage = subscriptionsUiState.pendingMessage,
                    onSubscriptionsMessageShown = subscriptionsViewModel::onMessageShown,
                )
            },
            readerRoute = { initialArticleId, queueSource, onNavigateBack ->
                ReaderRoute(
                    initialArticleId = initialArticleId,
                    queueSource = queueSource,
                    nowEpochMillis = clock.now().toEpochMilli(),
                    onNavigateBack = onNavigateBack,
                    onArticleAutoMarkedRead = { readArticleId ->
                        if (queueSource is ReaderQueueSource.AllArticles) {
                            feedViewModel.retainReadArticle(readArticleId)
                        }
                    },
                )
            },
            searchRoute = { scope, onNavigateBack, onOpenArticle ->
                SearchRoute(
                    initialScope = scope,
                    nowEpochMillis = clock.now().toEpochMilli(),
                    onNavigateBack = onNavigateBack,
                    onOpenArticle = onOpenArticle,
                )
            },
            settingsRoute = { onNavigateBack ->
                SettingsRoute(
                    clock = clock,
                    onImportOpmlClick = { importOpmlLauncher.launch(arrayOf("*/*")) },
                    suggestedOpmlExportFileName = appContainer.opmlTransferCoordinator::suggestedExportFileName,
                    onNavigateBack = onNavigateBack,
                )
            },
            modifier = modifier,
        )
    }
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
    opmlTransferState: OpmlTransferUiState = OpmlTransferUiState(),
    onDismissOpmlImportSummary: () -> Unit = {},
    onDismissOpmlImportError: () -> Unit = {},
    scopedArticlesRoute: (
        @Composable (
            scope: ArticleListScope,
            onNavigateBack: () -> Unit,
            onViewFailingFeeds: () -> Unit,
            onOpenArticle: (Long, ReaderQueueSource) -> Unit,
            onOpenSearch: (SearchScope) -> Unit,
        ) -> Unit
    )? = null,
    readerRoute: (
        @Composable (
            initialArticleId: Long,
            queueSource: ReaderQueueSource,
            onNavigateBack: () -> Unit,
        ) -> Unit
    )? = null,
    searchRoute: (
        @Composable (
            scope: SearchScope,
            onNavigateBack: () -> Unit,
            onOpenArticle: (Long, ReaderQueueSource) -> Unit,
        ) -> Unit
    )? = null,
    settingsRoute: (
        @Composable (
            onNavigateBack: () -> Unit,
        ) -> Unit
    )? = null,
) {
    val resolvedStarredArticles = starredArticles
        ?: remember { flowOf(PagingData.empty<ArticleListItem>()) }.collectAsLazyPagingItems()

    var currentTab by rememberSaveable { mutableStateOf(TopLevelTab.FEED) }
    var focusFailingSectionRequestId by rememberSaveable { mutableIntStateOf(0) }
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

    val navigateToFailingSubscriptions: () -> Unit = {
        while (subscriptionsBackStack.size > 1) {
            subscriptionsBackStack.removeAt(subscriptionsBackStack.lastIndex)
        }
        currentTab = TopLevelTab.SUBSCRIPTIONS
        focusFailingSectionRequestId += 1
    }

    val navigateToFeedArticles: (Feed) -> Unit = { targetFeed ->
        currentTab = TopLevelTab.SUBSCRIPTIONS
        val target = LoomfeedDestination.FeedArticles(targetFeed.id)
        if (subscriptionsBackStack.lastOrNull() != target) {
            subscriptionsBackStack.add(target)
        }
    }

    val activeStack = tabBackStacks.getValue(currentTab)
    val isTopLevelRoute = activeStack.size <= 1
    val snackbarHostState = remember { SnackbarHostState() }

    FeedSnackbarEffect(
        snackbarHostState = snackbarHostState,
        message = feedUiState.pendingMessage,
        onUndoMarkAsRead = callbacks.onUndoMarkAsRead,
        onMessageShown = callbacks.onMessageShown,
        onViewFailingFeeds = navigateToFailingSubscriptions,
        enabled = isTopLevelRoute,
    )
    SimpleSnackbarEffect(
        snackbarHostState = snackbarHostState,
        messageId = starredUiState.pendingMessage?.id,
        messageText = starredUiState.pendingMessage?.let { formatStarredSnackbarMessage(it) },
        onMessageShown = starredCallbacks.onMessageShown,
        enabled = isTopLevelRoute,
    )
    SimpleSnackbarEffect(
        snackbarHostState = snackbarHostState,
        messageId = subscriptionsUiState.pendingMessage?.id,
        messageText = subscriptionsUiState.pendingMessage?.let { formatSubscriptionsSnackbarMessage(it) },
        onMessageShown = subscriptionsCallbacks.onMessageShown,
        enabled = isTopLevelRoute,
    )

    val popActiveStack: () -> Unit = {
        val stack = tabBackStacks.getValue(currentTab)
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
        }
    }

    val openArticleInTab: (TopLevelTab, Long, ReaderQueueSource) -> Unit = { tab, articleId, queueSource ->
        if (readerRoute != null) {
            val target = LoomfeedDestination.ArticleReader(
                initialArticleId = articleId,
                queueSource = queueSource,
            )
            val stack = tabBackStacks.getValue(tab)
            if (stack.lastOrNull() != target) {
                stack.add(target)
            }
        }
    }

    val openSearchInTab: (TopLevelTab, SearchScope) -> Unit = { tab, scope ->
        if (searchRoute != null) {
            val target = LoomfeedDestination.Search(scope)
            val stack = tabBackStacks.getValue(tab)
            if (stack.lastOrNull() != target) {
                stack.add(target)
            }
        }
    }

    val openSettingsFromSubscriptions: () -> Unit = {
        if (settingsRoute != null &&
            subscriptionsBackStack.lastOrNull() != LoomfeedDestination.Settings
        ) {
            subscriptionsBackStack.add(LoomfeedDestination.Settings)
        }
    }

    val decorators = listOf(
        rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
        rememberViewModelStoreNavEntryDecorator(),
    )
    val provider = entryProvider<NavKey> {
        entry<LoomfeedDestination.Feed>(
            metadata = navTierMetadata(LoomfeedDestination.Feed::class),
        ) {
            TopLevelTabScaffold(
                tab = TopLevelTab.FEED,
                currentTab = currentTab,
                onSelectTab = { currentTab = it },
                feedUiState = feedUiState,
                starredUiState = starredUiState,
                opmlTransferState = opmlTransferState,
                snackbarHostState = snackbarHostState,
                callbacks = callbacks,
                subscriptionsCallbacks = subscriptionsCallbacks,
                onOpenSearch = openSearchInTab,
                onOpenSettings = openSettingsFromSubscriptions,
            ) {
                FeedScreen(
                    uiState = feedUiState,
                    articles = feedArticles,
                    nowEpochMillis = nowEpochMillis,
                    onSelectFilter = callbacks.onSelectFilter,
                    onManualSync = callbacks.onManualSync,
                    onAddFeedClick = callbacks.onOpenAddFeedSheet,
                    onImportOpmlClick = callbacks.onImportOpmlClick,
                    onArticleClick = { article ->
                        callbacks.onArticleClick(article)
                        openArticleInTab(
                            TopLevelTab.FEED,
                            article.id,
                            ReaderQueueSource.AllArticles(feedUiState.selectedFilter),
                        )
                    },
                    onArticleLongPress = callbacks.onArticleLongPress,
                    onSwipeToggleRead = callbacks.onSwipeToggleRead,
                    onSwipeToggleStarred = callbacks.onSwipeToggleStarred,
                )
            }
        }
        entry<LoomfeedDestination.Starred>(
            metadata = navTierMetadata(LoomfeedDestination.Starred::class),
        ) {
            TopLevelTabScaffold(
                tab = TopLevelTab.STARRED,
                currentTab = currentTab,
                onSelectTab = { currentTab = it },
                feedUiState = feedUiState,
                starredUiState = starredUiState,
                opmlTransferState = opmlTransferState,
                snackbarHostState = snackbarHostState,
                callbacks = callbacks,
                subscriptionsCallbacks = subscriptionsCallbacks,
                onOpenSearch = openSearchInTab,
                onOpenSettings = openSettingsFromSubscriptions,
            ) {
                StarredScreen(
                    uiState = starredUiState,
                    articles = resolvedStarredArticles,
                    nowEpochMillis = nowEpochMillis,
                    onArticleClick = { article ->
                        starredCallbacks.onArticleClick(article)
                        openArticleInTab(
                            TopLevelTab.STARRED,
                            article.id,
                            ReaderQueueSource.StarredArticles,
                        )
                    },
                    onArticleLongPress = starredCallbacks.onArticleLongPress,
                    onSwipeToggleRead = starredCallbacks.onSwipeToggleRead,
                    onSwipeToggleStarred = starredCallbacks.onSwipeToggleStarred,
                )
            }
        }
        entry<LoomfeedDestination.Subscriptions>(
            metadata = navTierMetadata(LoomfeedDestination.Subscriptions::class),
        ) {
            TopLevelTabScaffold(
                tab = TopLevelTab.SUBSCRIPTIONS,
                currentTab = currentTab,
                onSelectTab = { currentTab = it },
                feedUiState = feedUiState,
                starredUiState = starredUiState,
                opmlTransferState = opmlTransferState,
                snackbarHostState = snackbarHostState,
                callbacks = callbacks,
                subscriptionsCallbacks = subscriptionsCallbacks,
                onOpenSearch = openSearchInTab,
                onOpenSettings = openSettingsFromSubscriptions,
            ) {
                SubscriptionsScreen(
                    uiState = subscriptionsUiState,
                    onAddFeedClick = callbacks.onOpenAddFeedSheet,
                    onImportOpmlClick = callbacks.onImportOpmlClick,
                    onFolderClick = { folder ->
                        val target = LoomfeedDestination.FolderArticles(folder.id)
                        if (subscriptionsBackStack.lastOrNull() != target) {
                            subscriptionsBackStack.add(target)
                        }
                    },
                    onRenameFolderClick = subscriptionsCallbacks.onOpenRenameFolder,
                    onDeleteFolderClick = subscriptionsCallbacks.onOpenDeleteFolder,
                    onFeedClick = navigateToFeedArticles,
                    onEditFeedClick = subscriptionsCallbacks.onOpenEditFeed,
                    focusFailingSectionRequestId = focusFailingSectionRequestId,
                    onFocusFailingSectionConsumed = { focusFailingSectionRequestId = 0 },
                    onOpenFeedDiagnostics = { feed -> subscriptionsCallbacks.onOpenFeedDiagnostics(feed.id) },
                    onRetryFeed = { feed -> subscriptionsCallbacks.onRetryFeed(feed.id) },
                )
            }
        }
        entry<LoomfeedDestination.FolderArticles>(
            metadata = navTierMetadata(LoomfeedDestination.FolderArticles::class),
        ) { key ->
            scopedArticlesRoute?.invoke(
                ArticleListScope.Folder(key.folderId),
                popActiveStack,
                navigateToFailingSubscriptions,
                { articleId, queueSource ->
                    openArticleInTab(TopLevelTab.SUBSCRIPTIONS, articleId, queueSource)
                },
                { searchScope ->
                    openSearchInTab(TopLevelTab.SUBSCRIPTIONS, searchScope)
                },
            )
        }
        entry<LoomfeedDestination.FeedArticles>(
            metadata = navTierMetadata(LoomfeedDestination.FeedArticles::class),
        ) { key ->
            scopedArticlesRoute?.invoke(
                ArticleListScope.Feed(key.feedId),
                popActiveStack,
                navigateToFailingSubscriptions,
                { articleId, queueSource ->
                    openArticleInTab(TopLevelTab.SUBSCRIPTIONS, articleId, queueSource)
                },
                { searchScope ->
                    openSearchInTab(TopLevelTab.SUBSCRIPTIONS, searchScope)
                },
            )
        }
        entry<LoomfeedDestination.ArticleReader>(
            metadata = navTierMetadata(LoomfeedDestination.ArticleReader::class),
        ) { key ->
            readerRoute?.invoke(
                key.initialArticleId,
                key.queueSource,
                popActiveStack,
            )
        }
        entry<LoomfeedDestination.Search>(
            metadata = navTierMetadata(LoomfeedDestination.Search::class),
        ) { key ->
            searchRoute?.invoke(
                key.scope,
                popActiveStack,
            ) { articleId, queueSource ->
                openArticleInTab(currentTab, articleId, queueSource)
            }
        }
        entry<LoomfeedDestination.Settings>(
            metadata = navTierMetadata(LoomfeedDestination.Settings::class),
        ) {
            settingsRoute?.invoke(popActiveStack)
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
    val reduceMotion = LocalReduceMotion.current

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
        modifier = modifier.fillMaxSize(),
        transitionSpec = {
            buildNavPushTransition(
                targetTier = targetState.destinationTier(),
                motionScheme = motionScheme,
                reduceMotion = reduceMotion,
            )
        },
        popTransitionSpec = {
            buildNavPopTransition(
                initialTier = initialState.destinationTier(),
                motionScheme = motionScheme,
                reduceMotion = reduceMotion,
            )
        },
        predictivePopTransitionSpec = { swipeEdge ->
            buildNavPredictivePopTransition(
                initialTier = initialState.destinationTier(),
                swipeEdge = swipeEdge,
                motionScheme = motionScheme,
                reduceMotion = reduceMotion,
            )
        },
    )

    LoomfeedModalHost(
        feedUiState = feedUiState,
        callbacks = callbacks,
        starredUiState = starredUiState,
        starredCallbacks = starredCallbacks,
        subscriptionsUiState = subscriptionsUiState,
        subscriptionsCallbacks = subscriptionsCallbacks,
        opmlTransferState = opmlTransferState,
        onDismissOpmlImportSummary = onDismissOpmlImportSummary,
        onDismissOpmlImportError = onDismissOpmlImportError,
        nowEpochMillis = nowEpochMillis,
        onJumpToCollisionTarget = { targetFeed ->
            subscriptionsCallbacks.onDismissFeedDiagnostics()
            navigateToFeedArticles(targetFeed)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TopLevelTabScaffold(
    tab: TopLevelTab,
    currentTab: TopLevelTab,
    onSelectTab: (TopLevelTab) -> Unit,
    feedUiState: FeedUiState,
    starredUiState: StarredUiState,
    opmlTransferState: OpmlTransferUiState,
    snackbarHostState: SnackbarHostState,
    callbacks: FeedAppCallbacks,
    subscriptionsCallbacks: SubscriptionsAppCallbacks,
    onOpenSearch: (TopLevelTab, SearchScope) -> Unit,
    onOpenSettings: () -> Unit,
    content: @Composable () -> Unit,
) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            MediumFlexibleTopAppBar(
                title = {
                    Text(
                        text = stringResource(tab.labelRes),
                        modifier = Modifier.semantics { heading() },
                    )
                },
                actions = {
                    if (tab == TopLevelTab.FEED && feedUiState.canSearch) {
                        IconButton(
                            onClick = { onOpenSearch(TopLevelTab.FEED, SearchScope.All) },
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_search),
                                contentDescription = stringResource(R.string.cd_search),
                            )
                        }
                    }
                    if (tab == TopLevelTab.FEED && feedUiState.hasActiveFeeds) {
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
                    if (tab == TopLevelTab.FEED) {
                        IconButton(onClick = callbacks.onOpenAddFeedSheet) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_add),
                                contentDescription = stringResource(R.string.cd_add_feed),
                            )
                        }
                    }
                    if (tab == TopLevelTab.STARRED && starredUiState.hasStarredArticles) {
                        IconButton(
                            onClick = { onOpenSearch(TopLevelTab.STARRED, SearchScope.Starred) },
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_search),
                                contentDescription = stringResource(R.string.cd_search),
                            )
                        }
                    }
                    if (tab == TopLevelTab.SUBSCRIPTIONS) {
                        IconButton(onClick = subscriptionsCallbacks.onOpenCreateFolder) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_create_new_folder),
                                contentDescription = stringResource(R.string.cd_create_folder),
                            )
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_settings),
                                contentDescription = stringResource(R.string.cd_open_settings),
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
        snackbarHost = {
            if (tab == currentTab) {
                SnackbarHost(hostState = snackbarHostState)
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                TopLevelTab.entries.forEach { destinationTab ->
                    val selected = destinationTab == tab
                    val label = stringResource(destinationTab.labelRes)
                    NavigationBarItem(
                        selected = selected,
                        onClick = { onSelectTab(destinationTab) },
                        icon = {
                            if (destinationTab == TopLevelTab.FEED && feedUiState.unreadCount > 0) {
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
                                            id = if (selected) {
                                                destinationTab.selectedIconRes
                                            } else {
                                                destinationTab.unselectedIconRes
                                            },
                                        ),
                                        contentDescription = null,
                                    )
                                }
                            } else {
                                Icon(
                                    painter = painterResource(
                                        id = if (selected) {
                                            destinationTab.selectedIconRes
                                        } else {
                                            destinationTab.unselectedIconRes
                                        },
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
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val initialSync = opmlTransferState.initialSyncState
            if (initialSync != null) {
                OpmlInitialSyncProgressBar(state = initialSync)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun LoomfeedModalHost(
    feedUiState: FeedUiState,
    callbacks: FeedAppCallbacks,
    starredUiState: StarredUiState,
    starredCallbacks: StarredAppCallbacks,
    subscriptionsUiState: SubscriptionsUiState,
    subscriptionsCallbacks: SubscriptionsAppCallbacks,
    opmlTransferState: OpmlTransferUiState,
    onDismissOpmlImportSummary: () -> Unit,
    onDismissOpmlImportError: () -> Unit,
    nowEpochMillis: Long,
    onJumpToCollisionTarget: (Feed) -> Unit,
) {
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
            onCustomTitleChange = subscriptionsCallbacks.onEditFeedCustomTitleChanged,
            onSelectFolder = subscriptionsCallbacks.onEditFeedFolderSelected,
            onSave = subscriptionsCallbacks.onSaveFeedEdits,
            onRequestUnsubscribe = subscriptionsCallbacks.onRequestUnsubscribeFeed,
            onDismissUnsubscribeConfirm = subscriptionsCallbacks.onDismissUnsubscribeConfirm,
            onConfirmUnsubscribe = subscriptionsCallbacks.onConfirmUnsubscribeFeed,
            onDismissRequest = subscriptionsCallbacks.onDismissEditFeedSheet,
        )
    }

    val diagnosticsSheet = subscriptionsUiState.diagnosticsSheet
    if (diagnosticsSheet != null) {
        FeedDiagnosticsModalBottomSheet(
            state = diagnosticsSheet,
            isRetrying = diagnosticsSheet.feed.id in subscriptionsUiState.inFlightFeedIds,
            nowEpochMillis = nowEpochMillis,
            onRetry = { subscriptionsCallbacks.onRetryFeed(diagnosticsSheet.feed.id) },
            onJumpToCollisionTarget = onJumpToCollisionTarget,
            onRequestUnsubscribe = subscriptionsCallbacks.onRequestUnsubscribeDiagnosticFeed,
            onDismissUnsubscribeConfirm = subscriptionsCallbacks.onDismissDiagnosticUnsubscribeConfirm,
            onConfirmUnsubscribe = subscriptionsCallbacks.onConfirmUnsubscribeDiagnosticFeed,
            onOpenEditFeed = { targetFeed ->
                subscriptionsCallbacks.onDismissFeedDiagnostics()
                subscriptionsCallbacks.onOpenEditFeed(targetFeed)
            },
            onDismissRequest = subscriptionsCallbacks.onDismissFeedDiagnostics,
        )
    }

    OpmlTransferDialogsHost(
        state = opmlTransferState,
        onDismissSummary = onDismissOpmlImportSummary,
        onDismissError = onDismissOpmlImportError,
    )
}
