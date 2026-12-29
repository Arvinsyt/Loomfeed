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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import com.arvinsyt.loomfeed.di.LoomfeedApplication
import com.arvinsyt.loomfeed.di.loomfeedViewModelFactory
import com.arvinsyt.loomfeed.feature.feed.FeedScreen
import com.arvinsyt.loomfeed.feature.feed.FeedSnackbarKind
import com.arvinsyt.loomfeed.feature.feed.FeedSnackbarMessage
import com.arvinsyt.loomfeed.feature.feed.FeedUiState
import com.arvinsyt.loomfeed.feature.feed.FeedViewModel
import com.arvinsyt.loomfeed.feature.starred.StarredScreen
import com.arvinsyt.loomfeed.feature.subscriptions.SubscriptionsScreen
import kotlinx.coroutines.flow.flowOf

@Composable
fun LoomfeedApp(
    modifier: Modifier = Modifier,
) {
    if (LocalInspectionMode.current) {
        val emptyItems = flowOf(PagingData.empty<ArticleListItem>()).collectAsLazyPagingItems()
        LoomfeedAppContent(
            feedUiState = FeedUiState(),
            feedArticles = emptyItems,
            nowEpochMillis = System.currentTimeMillis(),
            onSelectFilter = {},
            onPullToRefresh = {},
            onOpenAddFeedSheet = {},
            onDismissAddFeedSheet = {},
            onAddFeedUrlChanged = {},
            onSubmitAddFeed = {},
            onImportOpmlClick = {},
            onArticleClick = {},
            onMessageShown = {},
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

    LoomfeedAppContent(
        feedUiState = feedUiState,
        feedArticles = feedArticles,
        nowEpochMillis = clock.now().toEpochMilli(),
        onSelectFilter = feedViewModel::selectFilter,
        onPullToRefresh = feedViewModel::onPullToRefresh,
        onOpenAddFeedSheet = feedViewModel::openAddFeedSheet,
        onDismissAddFeedSheet = feedViewModel::dismissAddFeedSheet,
        onAddFeedUrlChanged = feedViewModel::onAddFeedUrlChanged,
        onSubmitAddFeed = feedViewModel::submitAddFeed,
        onImportOpmlClick = feedViewModel::onImportOpmlClick,
        onArticleClick = {},
        onMessageShown = feedViewModel::onMessageShown,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LoomfeedAppContent(
    feedUiState: FeedUiState,
    feedArticles: LazyPagingItems<ArticleListItem>,
    nowEpochMillis: Long,
    onSelectFilter: (FeedFilter) -> Unit,
    onPullToRefresh: () -> Unit,
    onOpenAddFeedSheet: () -> Unit,
    onDismissAddFeedSheet: () -> Unit,
    onAddFeedUrlChanged: (String) -> Unit,
    onSubmitAddFeed: () -> Unit,
    onImportOpmlClick: () -> Unit,
    onArticleClick: (Long) -> Unit,
    onMessageShown: (Long) -> Unit,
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
    val pendingMessageText = pendingMessage?.let { formatSnackbarMessage(it) }
    LaunchedEffect(pendingMessage?.id) {
        if (pendingMessage != null && pendingMessageText != null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(pendingMessageText)
            onMessageShown(pendingMessage.id)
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
                onSelectFilter = onSelectFilter,
                onPullToRefresh = onPullToRefresh,
                onAddFeedClick = onOpenAddFeedSheet,
                onImportOpmlClick = onImportOpmlClick,
                onArticleClick = onArticleClick,
            )
        }
        entry<LoomfeedDestination.Starred> {
            StarredScreen()
        }
        entry<LoomfeedDestination.Subscriptions> {
            SubscriptionsScreen(
                onAddFeedClick = onOpenAddFeedSheet,
                onImportOpmlClick = onImportOpmlClick,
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
                    if (currentTab == TopLevelTab.FEED || currentTab == TopLevelTab.SUBSCRIPTIONS) {
                        IconButton(onClick = onOpenAddFeedSheet) {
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

    if (feedUiState.isAddFeedSheetOpen) {
        AddFeedModalBottomSheet(
            urlInput = feedUiState.addFeedUrlInput,
            isSubmitting = feedUiState.isSubmittingFeed,
            errorCode = feedUiState.addFeedError,
            errorDetail = feedUiState.addFeedErrorDetail,
            onUrlInputChange = onAddFeedUrlChanged,
            onSubmit = onSubmitAddFeed,
            onDismissRequest = onDismissAddFeedSheet,
        )
    }
}

@Composable
private fun formatSnackbarMessage(message: FeedSnackbarMessage): String = when (message.kind) {
    FeedSnackbarKind.OFFLINE_SYNC_BLOCKED -> stringResource(R.string.snackbar_offline_sync)
    FeedSnackbarKind.SYNC_PARTIAL_FAILURE -> stringResource(R.string.snackbar_sync_partial_failure, message.failedCount)
    FeedSnackbarKind.FEED_SUBSCRIBED -> stringResource(
        R.string.snackbar_feed_subscribed,
        message.feedTitle.orEmpty(),
        message.insertedCount,
    )
    FeedSnackbarKind.FEED_ALREADY_SUBSCRIBED -> stringResource(
        R.string.snackbar_feed_already_subscribed,
        message.feedTitle.orEmpty(),
    )
    FeedSnackbarKind.IMPORT_OPML_COMING_SOON -> stringResource(R.string.placeholder_import_opml_hint)
}
