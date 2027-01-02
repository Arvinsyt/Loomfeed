package com.arvinsyt.loomfeed.feature.subscriptions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LocalReduceMotion
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedScreenPreviews
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDirectoryItem
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.ui.FeedFaviconOrMonogram
import com.arvinsyt.loomfeed.core.ui.ZeroSubscriptionsEmptyState
import com.arvinsyt.loomfeed.core.ui.formatFeedDiagnosticSummary

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SubscriptionsScreen(
    uiState: SubscriptionsUiState,
    onAddFeedClick: () -> Unit,
    onImportOpmlClick: () -> Unit,
    onFolderClick: (Folder) -> Unit,
    onRenameFolderClick: (Folder) -> Unit,
    onDeleteFolderClick: (FolderDirectorySection) -> Unit,
    onFeedClick: (Feed) -> Unit,
    onEditFeedClick: (Feed) -> Unit,
    modifier: Modifier = Modifier,
    focusFailingSectionRequestId: Int = 0,
    onFocusFailingSectionConsumed: () -> Unit = {},
    onOpenFeedDiagnostics: (Feed) -> Unit = {},
    onRetryFeed: (Feed) -> Unit = {},
) {
    if (!uiState.isInitialLoadComplete) {
        Box(modifier = modifier.fillMaxSize())
        return
    }

    val listState = rememberLazyListState()
    val reduceMotion = LocalReduceMotion.current
    val hasFailingFeeds = uiState.failingFeeds.isNotEmpty()
    LaunchedEffect(focusFailingSectionRequestId, hasFailingFeeds, reduceMotion) {
        if (focusFailingSectionRequestId > 0) {
            if (hasFailingFeeds) {
                if (reduceMotion) {
                    listState.scrollToItem(0)
                } else {
                    listState.animateScrollToItem(0)
                }
            }
            onFocusFailingSectionConsumed()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (!uiState.hasAnyDirectoryContent) {
            ZeroSubscriptionsEmptyState(
                onAddFeedClick = onAddFeedClick,
                onImportOpmlClick = onImportOpmlClick,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 8.dp,
                    bottom = 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (uiState.failingFeeds.isNotEmpty()) {
                    item(key = "failing_section") {
                        FailingFeedsSegmentedStack(
                            failingFeeds = uiState.failingFeeds,
                            inFlightFeedIds = uiState.inFlightFeedIds,
                            onOpenDiagnostics = onOpenFeedDiagnostics,
                            onRetryFeed = onRetryFeed,
                        )
                    }
                }

                items(
                    items = uiState.folderSections,
                    key = { "folder_${it.folder.id}" },
                ) { section ->
                    FolderSegmentedStack(
                        section = section,
                        onFolderClick = { onFolderClick(section.folder) },
                        onRenameFolderClick = { onRenameFolderClick(section.folder) },
                        onDeleteFolderClick = { onDeleteFolderClick(section) },
                        onFeedClick = onFeedClick,
                        onEditFeedClick = onEditFeedClick,
                        onOpenFeedDiagnostics = onOpenFeedDiagnostics,
                    )
                }

                if (uiState.unfiledFeeds.isNotEmpty()) {
                    item(key = "unfiled_section") {
                        UnfiledSegmentedStack(
                            feeds = uiState.unfiledFeeds,
                            onFeedClick = onFeedClick,
                            onEditFeedClick = onEditFeedClick,
                            onOpenFeedDiagnostics = onOpenFeedDiagnostics,
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = onAddFeedClick,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_add),
                contentDescription = stringResource(R.string.cd_add_feed),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FailingFeedsSegmentedStack(
    failingFeeds: List<FailingFeedItem>,
    inFlightFeedIds: Set<Long>,
    onOpenDiagnostics: (Feed) -> Unit,
    onRetryFeed: (Feed) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val reduceMotion = LocalReduceMotion.current
    val segmentCount = 1 + failingFeeds.size
    val headerColors = ListItemDefaults.segmentedColors(
        containerColor = colorScheme.errorContainer,
        contentColor = colorScheme.onErrorContainer,
    )
    val rowColors = ListItemDefaults.segmentedColors(
        containerColor = colorScheme.surfaceContainerLow,
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        SegmentedListItem(
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = segmentCount),
            colors = headerColors,
            leadingContent = {
                Icon(
                    painter = painterResource(id = R.drawable.ic_error_outline),
                    contentDescription = null,
                    tint = colorScheme.error,
                    modifier = Modifier.size(22.dp),
                )
            },
        ) {
            Text(
                text = stringResource(R.string.subscriptions_failing_heading, failingFeeds.size),
                style = typography.titleMediumEmphasized,
                color = colorScheme.onErrorContainer,
                maxLines = 1,
                modifier = Modifier.semantics { heading() },
            )
        }

        failingFeeds.forEachIndexed { index, item ->
            val feed = item.feed
            val isRetrying = feed.id in inFlightFeedIds
            val errorText = formatFeedDiagnosticSummary(feed, item.collisionTargetFeed)
            val retryingLabel = stringResource(R.string.action_retrying_sync)

            SegmentedListItem(
                onClick = { onOpenDiagnostics(feed) },
                shapes = ListItemDefaults.segmentedShapes(index = index + 1, count = segmentCount),
                colors = rowColors,
                leadingContent = {
                    FeedFaviconOrMonogram(
                        faviconUrl = feed.faviconUrl,
                        feedDisplayTitle = feed.displayTitle,
                        size = 24.dp,
                    )
                },
                supportingContent = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (errorText.isNotBlank()) {
                            Text(
                                text = errorText,
                                style = typography.bodySmall,
                                color = colorScheme.error,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (feed.consecutiveFailures > 0) {
                            FailingStatusBadge(
                                text = stringResource(
                                    R.string.subscriptions_failing_consecutive,
                                    feed.consecutiveFailures,
                                ),
                            )
                        }
                    }
                },
                trailingContent = {
                    if (isRetrying && reduceMotion) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colorScheme.errorContainer,
                            contentColor = colorScheme.onErrorContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_refresh),
                                    contentDescription = null,
                                    tint = colorScheme.error,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = stringResource(R.string.action_retrying_short),
                                    style = typography.labelSmall,
                                    maxLines = 1,
                                )
                            }
                        }
                    } else {
                        IconButton(
                            onClick = { onRetryFeed(feed) },
                            enabled = !isRetrying,
                        ) {
                            if (isRetrying) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .semantics { contentDescription = retryingLabel },
                                    strokeWidth = 2.dp,
                                    color = colorScheme.error,
                                )
                            } else {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_refresh),
                                    contentDescription = stringResource(R.string.cd_retry_feed_sync),
                                    tint = colorScheme.error,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                },
            ) {
                Text(
                    text = feed.displayTitle,
                    style = typography.bodyLarge,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DirectorySegmentedStack(
    feeds: List<FeedDirectoryItem>,
    onFeedClick: (Feed) -> Unit,
    onEditFeedClick: (Feed) -> Unit,
    onOpenFeedDiagnostics: (Feed) -> Unit,
    header: @Composable (shapes: ListItemShapes, colors: ListItemColors) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val segmentCount = 1 + feeds.size
    val headerColors = ListItemDefaults.segmentedColors(
        containerColor = colorScheme.surfaceContainerHigh,
    )
    val feedColors = ListItemDefaults.segmentedColors(
        containerColor = colorScheme.surfaceContainerLow,
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        header(ListItemDefaults.segmentedShapes(index = 0, count = segmentCount), headerColors)

        feeds.forEachIndexed { index, item ->
            FeedDirectorySegmentRow(
                item = item,
                segmentIndex = index + 1,
                segmentCount = segmentCount,
                colors = feedColors,
                onClick = { onFeedClick(item.feed) },
                onEditClick = { onEditFeedClick(item.feed) },
                onDiagnosticsClick = { onOpenFeedDiagnostics(item.feed) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FolderSegmentedStack(
    section: FolderDirectorySection,
    onFolderClick: () -> Unit,
    onRenameFolderClick: () -> Unit,
    onDeleteFolderClick: () -> Unit,
    onFeedClick: (Feed) -> Unit,
    onEditFeedClick: (Feed) -> Unit,
    onOpenFeedDiagnostics: (Feed) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    var menuExpanded by remember(section.folder.id) { mutableStateOf(false) }

    DirectorySegmentedStack(
        feeds = section.feeds,
        onFeedClick = onFeedClick,
        onEditFeedClick = onEditFeedClick,
        onOpenFeedDiagnostics = onOpenFeedDiagnostics,
    ) { headerShapes, headerColors ->
        SegmentedListItem(
            onClick = onFolderClick,
            shapes = headerShapes,
            colors = headerColors,
            leadingContent = {
                Icon(
                    painter = painterResource(id = R.drawable.ic_nav_subscriptions_filled),
                    contentDescription = null,
                    tint = colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            },
            supportingContent = if (section.feeds.isEmpty()) {
                {
                    Text(
                        text = stringResource(R.string.subscriptions_folder_empty),
                        style = typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                null
            },
            trailingContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (section.unreadCount > 0) {
                        Text(
                            text = section.unreadCount.toString(),
                            style = typography.labelLarge,
                            color = colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_more_vert),
                                contentDescription = stringResource(R.string.cd_folder_actions),
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.action_rename_folder)) },
                                onClick = {
                                    menuExpanded = false
                                    onRenameFolderClick()
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.action_delete_folder),
                                        color = colorScheme.error,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onDeleteFolderClick()
                                },
                            )
                        }
                    }
                }
            },
        ) {
            Text(
                text = section.folder.name,
                style = typography.titleMediumEmphasized,
                color = colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UnfiledSegmentedStack(
    feeds: List<FeedDirectoryItem>,
    onFeedClick: (Feed) -> Unit,
    onEditFeedClick: (Feed) -> Unit,
    onOpenFeedDiagnostics: (Feed) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val unfiledUnread = feeds.sumOf { it.unreadCount }

    DirectorySegmentedStack(
        feeds = feeds,
        onFeedClick = onFeedClick,
        onEditFeedClick = onEditFeedClick,
        onOpenFeedDiagnostics = onOpenFeedDiagnostics,
    ) { headerShapes, headerColors ->
        SegmentedListItem(
            shapes = headerShapes,
            colors = headerColors,
            leadingContent = {
                Icon(
                    painter = painterResource(id = R.drawable.ic_nav_subscriptions_outlined),
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            },
            trailingContent = if (unfiledUnread > 0) {
                {
                    Text(
                        text = unfiledUnread.toString(),
                        style = typography.labelLarge,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            } else {
                null
            },
        ) {
            Text(
                text = stringResource(R.string.subscriptions_unfiled_heading),
                style = typography.titleMediumEmphasized,
                color = colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.semantics { heading() },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FeedDirectorySegmentRow(
    item: FeedDirectoryItem,
    segmentIndex: Int,
    segmentCount: Int,
    colors: ListItemColors,
    onClick: () -> Unit,
    onEditClick: () -> Unit,
    onDiagnosticsClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val feed = item.feed
    val isFailing = feed.status == FeedStatus.FAILING
    val editLabel = stringResource(R.string.cd_edit_feed)

    SegmentedListItem(
        onClick = onClick,
        onLongClick = onEditClick,
        onLongClickLabel = editLabel,
        shapes = ListItemDefaults.segmentedShapes(index = segmentIndex, count = segmentCount),
        colors = colors,
        leadingContent = {
            FeedFaviconOrMonogram(
                faviconUrl = feed.faviconUrl,
                feedDisplayTitle = feed.displayTitle,
                size = 24.dp,
            )
        },
        supportingContent = if (isFailing) {
            {
                FailingStatusBadge(
                    text = stringResource(R.string.subscriptions_failing_row_badge),
                )
            }
        } else {
            null
        },
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (isFailing) {
                    IconButton(onClick = onDiagnosticsClick) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_error_outline),
                            contentDescription = stringResource(R.string.cd_feed_failing_diagnostics),
                            tint = colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (item.unreadCount > 0) {
                    Text(
                        text = item.unreadCount.toString(),
                        style = typography.labelLarge,
                        color = colorScheme.primary,
                        maxLines = 1,
                    )
                }
                IconButton(onClick = onEditClick) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_edit),
                        contentDescription = editLabel,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
    ) {
        Text(
            text = feed.displayTitle,
            style = typography.bodyLarge,
            color = colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FailingStatusBadge(
    text: String,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@LoomfeedScreenPreviews
@Composable
private fun SubscriptionsScreenPreview() {
    val nowMs = 1_767_000_000_000L
    val failingFeed = Feed(
        id = 1L,
        canonicalUrl = "https://broken.example.com/feed.xml",
        remoteTitle = "异常示例源",
        status = FeedStatus.FAILING,
        consecutiveFailures = 3,
        lastErrorCode = FeedErrorCode.HTTP_ERROR,
        lastErrorSummary = "HTTP 503",
        createdAtEpochMillis = nowMs - 86_400_000L,
    )
    val folder = Folder(id = 1L, name = "技术深读", createdAtEpochMillis = nowMs - 86_400_000L)
    val healthyFeed = Feed(
        id = 2L,
        canonicalUrl = "https://loomfeed.example.com/rss.xml",
        remoteTitle = "织物周刊",
        folderId = 1L,
        status = FeedStatus.HEALTHY,
        createdAtEpochMillis = nowMs - 86_400_000L,
    )
    LoomfeedTheme(useDynamicColor = false) {
        SubscriptionsScreen(
            uiState = SubscriptionsUiState(
                isInitialLoadComplete = true,
                failingFeeds = listOf(FailingFeedItem(feed = failingFeed)),
                folderSections = listOf(
                    FolderDirectorySection(
                        folder = folder,
                        feeds = listOf(FeedDirectoryItem(feed = healthyFeed, unreadCount = 5)),
                        unreadCount = 5,
                    ),
                ),
                unfiledFeeds = listOf(FeedDirectoryItem(feed = failingFeed, unreadCount = 1)),
                folders = listOf(folder),
            ),
            onAddFeedClick = {},
            onImportOpmlClick = {},
            onFolderClick = {},
            onRenameFolderClick = {},
            onDeleteFolderClick = {},
            onFeedClick = {},
            onEditFeedClick = {},
        )
    }
}
