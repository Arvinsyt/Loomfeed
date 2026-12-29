package com.arvinsyt.loomfeed.navigation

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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.feature.feed.FeedScreen
import com.arvinsyt.loomfeed.feature.starred.StarredScreen
import com.arvinsyt.loomfeed.feature.subscriptions.SubscriptionsScreen
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoomfeedApp(
    modifier: Modifier = Modifier,
) {
    val backStack = rememberNavBackStack(LoomfeedDestination.Feed)
    val currentDestination = backStack.lastOrNull() as? LoomfeedDestination ?: LoomfeedDestination.Feed
    val currentTab = TopLevelTab.entries.firstOrNull { it.destination == currentDestination }
        ?: TopLevelTab.FEED

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val addFeedHint = stringResource(R.string.placeholder_add_feed_hint)
    val importOpmlHint = stringResource(R.string.placeholder_import_opml_hint)

    val showPlaceholderHint: (String) -> Unit = { message ->
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    val motionScheme = MaterialTheme.motionScheme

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
                        modifier = Modifier.semantics {
                            contentDescription = label
                        },
                        selected = selected,
                        onClick = {
                            if (currentDestination != tab.destination) {
                                backStack.clear()
                                backStack.add(tab.destination)
                            }
                        },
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
            backStack = backStack,
            onBack = {
                if (backStack.size > 1) {
                    backStack.removeAt(backStack.lastIndex)
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            transitionSpec = {
                fadeIn(motionScheme.defaultEffectsSpec()) togetherWith
                    fadeOut(motionScheme.defaultEffectsSpec())
            },
            popTransitionSpec = {
                fadeIn(motionScheme.defaultEffectsSpec()) togetherWith
                    fadeOut(motionScheme.defaultEffectsSpec())
            },
            predictivePopTransitionSpec = {
                fadeIn(motionScheme.defaultEffectsSpec()) togetherWith
                    fadeOut(motionScheme.defaultEffectsSpec())
            },
            entryProvider = entryProvider {
                entry<LoomfeedDestination.Feed> {
                    FeedScreen(
                        onAddFeedClick = { showPlaceholderHint(addFeedHint) },
                        onImportOpmlClick = { showPlaceholderHint(importOpmlHint) },
                    )
                }
                entry<LoomfeedDestination.Starred> {
                    StarredScreen()
                }
                entry<LoomfeedDestination.Subscriptions> {
                    SubscriptionsScreen(
                        onAddFeedClick = { showPlaceholderHint(addFeedHint) },
                        onImportOpmlClick = { showPlaceholderHint(importOpmlHint) },
                    )
                }
            },
        )
    }
}
