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
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.ui.AddFeedModalBottomSheet
import com.arvinsyt.loomfeed.core.ui.ArticleContextMenuSheet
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
import com.arvinsyt.loomfeed.feature.subscriptions.SubscriptionsScreen
import kotlinx.coroutines.flow.flowOf

private const val PREVIEW_NOW_EPOCH_MILLIS = 1_767_000_000_000L

@Immutable
internal data class FeedAppCallbacks(
    val onSelectFilter: (FeedFilter) -> Unit = {},
    val onManualSync: () -> Unit = {},
    val onOpenAddFeedSheet: () -> Unit = {},
    val onDismissAddFeedSheet: () -> Unit = {},
    val onAddFeedUrlChanged: (String) -> Unit = {},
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
            )
        },
    )
    val feedUiState by feedViewModel.uiState.collectAsStateWithLifecycle()
    val feedArticles = feedViewModel.articles.collectAsLazyPagingItems()
    val customTabToolbarColor = MaterialTheme.colorScheme.surface.toArgb()

    LoomfeedAppContent(
        feedUiState = feedUiState,
        feedArticles = feedArticles,
        nowEpochMillis = clock.now().toEpochMilli(),
        callbacks = FeedAppCallbacks(
            onSelectFilter = feedViewModel::selectFilter,
            onManualSync = feedViewModel::onManualSync,
            onOpenAddFeedSheet = feedViewModel::openAddFeedSheet,
            onDismissAddFeedSheet = feedViewModel::dismissAddFeedSheet,
            onAddFeedUrlChanged = feedViewModel::onAddFeedUrlChanged,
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
) {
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

    val snackbarHostState = remember { SnackbarHostState() }
    val pendingMessage = feedUiState.pendingMessage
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
                callbacks.onUndoMarkAsRead(pendingMessage.articleId, pendingMessage.id)
            } else {
                callbacks.onMessageShown(pendingMessage.id)
            }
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
            StarredScreen()
        }
        entry<LoomfeedDestination.Subscriptions> {
            SubscriptionsScreen(
                onAddFeedClick = callbacks.onOpenAddFeedSheet,
                onImportOpmlClick = callbacks.onImportOpmlClick,
            )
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
                    if (currentTab == TopLevelTab.FEED || currentTab == TopLevelTab.SUBSCRIPTIONS) {
                        IconButton(onClick = callbacks.onOpenAddFeedSheet) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_add),
                                contentDescription = stringResource(R.string.cd_add_feed),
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
        bottomBar = {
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
        },
    ) { innerPadding ->
        NavDisplay(
            entries = activeEntries,
            onBack = {
                val activeStack = tabBackStacks.getValue(currentTab)
                if (activeStack.size > 1) {
                    activeStack.removeAt(activeStack.lastIndex)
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
            onUrlInputChange = callbacks.onAddFeedUrlChanged,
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

    val markAllDialog = feedUiState.markAllAsReadDialog
    if (markAllDialog != null) {
        MarkAllAsReadDialog(
            unreadCount = markAllDialog.unreadCountSnapshot,
            onConfirm = callbacks.onConfirmMarkAllAsRead,
            onDismissRequest = callbacks.onDismissMarkAllAsRead,
        )
    }
}
