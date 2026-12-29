package com.arvinsyt.loomfeed.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.feature.feed.FeedScreen
import com.arvinsyt.loomfeed.feature.starred.StarredScreen
import com.arvinsyt.loomfeed.feature.subscriptions.SubscriptionsScreen

@Immutable
private data class ShellSnackbarMessage(
    val id: Long,
    val message: String,
)

@Immutable
private data class ShellUiState(
    val pendingMessage: ShellSnackbarMessage? = null,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoomfeedApp(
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

    var uiState by remember { mutableStateOf(ShellUiState()) }
    var nextMessageId by remember { mutableLongStateOf(0L) }
    val snackbarHostState = remember { SnackbarHostState() }
    val addFeedHint = stringResource(R.string.placeholder_add_feed_hint)
    val importOpmlHint = stringResource(R.string.placeholder_import_opml_hint)

    val enqueueMessage: (String) -> Unit = { text ->
        nextMessageId += 1L
        uiState = uiState.copy(pendingMessage = ShellSnackbarMessage(id = nextMessageId, message = text))
    }
    val onMessageShown: (Long) -> Unit = { id ->
        if (uiState.pendingMessage?.id == id) {
            uiState = uiState.copy(pendingMessage = null)
        }
    }

    val pendingMessage = uiState.pendingMessage
    LaunchedEffect(pendingMessage?.id) {
        if (pendingMessage != null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(pendingMessage.message)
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
                onAddFeedClick = { enqueueMessage(addFeedHint) },
                onImportOpmlClick = { enqueueMessage(importOpmlHint) },
            )
        }
        entry<LoomfeedDestination.Starred> {
            StarredScreen()
        }
        entry<LoomfeedDestination.Subscriptions> {
            SubscriptionsScreen(
                onAddFeedClick = { enqueueMessage(addFeedHint) },
                onImportOpmlClick = { enqueueMessage(importOpmlHint) },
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
                            Icon(
                                painter = painterResource(
                                    id = if (selected) tab.selectedIconRes else tab.unselectedIconRes,
                                ),
                                contentDescription = null,
                            )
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
}
