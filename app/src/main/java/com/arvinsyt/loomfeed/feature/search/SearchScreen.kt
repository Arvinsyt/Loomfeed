package com.arvinsyt.loomfeed.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import coil3.compose.AsyncImage
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedEmptyState
import com.arvinsyt.loomfeed.core.model.ArticleSearchResult
import com.arvinsyt.loomfeed.core.model.HighlightedText
import com.arvinsyt.loomfeed.core.model.SearchScope
import com.arvinsyt.loomfeed.core.ui.FeedFaviconOrMonogram
import com.arvinsyt.loomfeed.core.ui.formatRelativeTime

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SearchScreen(
    uiState: SearchUiState,
    results: LazyPagingItems<ArticleSearchResult>,
    nowEpochMillis: Long,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSelectScope: (SearchScope) -> Unit,
    onResultClick: (ArticleSearchResult) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val textFieldState = rememberTextFieldState(initialText = uiState.queryInput)
    val latestOnQueryChange by rememberUpdatedState(onQueryChange)
    val latestQueryInput by rememberUpdatedState(uiState.queryInput)

    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }
            .collect { currentText ->
                if (currentText != latestQueryInput) {
                    latestOnQueryChange(currentText)
                }
            }
    }

    LaunchedEffect(uiState.queryInput) {
        if (textFieldState.text.toString() != uiState.queryInput) {
            textFieldState.setTextAndPlaceCursorAtEnd(uiState.queryInput)
        }
    }

    LaunchedEffect(Unit) {
        if (uiState.queryInput.isEmpty()) {
            focusRequester.requestFocus()
        }
    }

    val placeholderText = resolveSearchPlaceholder(
        activeScope = uiState.activeScope,
        scopeTitle = uiState.scopeTitle,
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.cd_navigate_back),
                        )
                    }

                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                            .heightIn(min = 48.dp),
                        shape = SearchBarShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_search),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )

                            Spacer(modifier = Modifier.width(10.dp))

                            BasicTextField(
                                state = textFieldState,
                                lineLimits = TextFieldLineLimits.SingleLine,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                onKeyboardAction = KeyboardActionHandler {
                                    focusManager.clearFocus()
                                },
                                decorator = { innerTextField ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 12.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        if (uiState.queryInput.isEmpty()) {
                                            Text(
                                                text = placeholderText,
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        innerTextField()
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(focusRequester),
                            )

                            if (uiState.queryInput.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        textFieldState.clearText()
                                        onClearQuery()
                                    },
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_close),
                                        contentDescription = stringResource(R.string.cd_clear_search),
                                    )
                                }
                            }
                        }
                    }
                }

                if (uiState.initialScope != SearchScope.All) {
                    val narrowLabel = resolveScopeChipLabel(
                        scope = uiState.initialScope,
                        scopeTitle = uiState.scopeTitle,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = uiState.activeScope == uiState.initialScope,
                            onClick = { onSelectScope(uiState.initialScope) },
                            label = {
                                Text(
                                    text = narrowLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                        FilterChip(
                            selected = uiState.activeScope == SearchScope.All,
                            onClick = { onSelectScope(SearchScope.All) },
                            label = {
                                Text(
                                    text = stringResource(R.string.search_scope_all),
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                uiState.queryInput.isBlank() -> {
                    LoomfeedEmptyState(
                        title = stringResource(R.string.search_idle_title),
                        subtitle = stringResource(R.string.search_idle_subtitle),
                        iconRes = R.drawable.ic_search,
                        polygon = MaterialShapes.SoftBurst,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }

                !uiState.isDebouncing && (
                    !uiState.hasValidQuery ||
                        (results.loadState.refresh is LoadState.NotLoading && results.itemCount == 0)
                    ) -> {
                    LoomfeedEmptyState(
                        title = stringResource(R.string.search_empty_title),
                        subtitle = if (uiState.isScopedNarrowly) {
                            stringResource(R.string.search_empty_scoped_subtitle)
                        } else {
                            stringResource(R.string.search_empty_subtitle)
                        },
                        iconRes = R.drawable.ic_search,
                        polygon = MaterialShapes.Cookie6Sided,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        actions = {
                            if (uiState.isScopedNarrowly) {
                                FilledTonalButton(onClick = { onSelectScope(SearchScope.All) }) {
                                    Text(text = stringResource(R.string.action_search_all_articles))
                                }
                            }
                        },
                    )
                }

                else -> {
                    val listState = rememberLazyListState()
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            count = results.itemCount,
                            key = results.itemKey { it.article.id },
                        ) { index ->
                            val result = results[index] ?: return@items
                            SearchResultCard(
                                result = result,
                                nowEpochMillis = nowEpochMillis,
                                onClick = {
                                    focusManager.clearFocus()
                                    onResultClick(result)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchResultCard(
    result: ArticleSearchResult,
    nowEpochMillis: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val article = result.article
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val isLargeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD

    val containerColor = if (article.isRead) {
        colorScheme.surfaceContainerLowest
    } else {
        colorScheme.surfaceContainerLow
    }
    val titleStyle = if (article.isRead) {
        typography.titleMedium
    } else {
        typography.titleMediumEmphasized
    }
    val titleColor = if (article.isRead) {
        colorScheme.onSurfaceVariant
    } else {
        colorScheme.onSurface
    }
    val thumbnailAlpha = if (article.isRead) READ_THUMBNAIL_ALPHA else 1f
    val titleMaxLines = if (isLargeFont) 3 else 2
    val snippetMaxLines = if (isLargeFont) 2 else 3
    val unreadLabel = stringResource(R.string.cd_article_unread)
    var coverLoadFailed by remember(article.coverImageUrl) { mutableStateOf(false) }

    val highlightColor = colorScheme.onPrimaryContainer
    val highlightBackground = colorScheme.primaryContainer
    val titleAnnotated = rememberHighlightedAnnotatedString(
        highlighted = result.titleHighlighted,
        highlightColor = highlightColor,
        highlightBackground = highlightBackground,
    )
    val feedTitleAnnotated = rememberHighlightedAnnotatedString(
        highlighted = result.feedTitleHighlighted,
        highlightColor = highlightColor,
        highlightBackground = highlightBackground,
    )
    val snippetAnnotated = rememberHighlightedAnnotatedString(
        highlighted = result.snippetHighlighted,
        highlightColor = highlightColor,
        highlightBackground = highlightBackground,
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {},
        shape = CardShape,
        color = containerColor,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!article.isRead) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(colorScheme.primary)
                                .semantics { contentDescription = unreadLabel },
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }

                    FeedFaviconOrMonogram(
                        faviconUrl = article.feedFaviconUrl,
                        feedDisplayTitle = article.feedDisplayTitle,
                    )

                    Spacer(modifier = Modifier.width(6.dp))

                    Text(
                        text = feedTitleAnnotated,
                        style = typography.labelMedium,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )

                    if (article.isDetached) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = DetachedBadgeShape,
                            color = colorScheme.surfaceContainerHigh,
                            contentColor = colorScheme.onSurfaceVariant,
                        ) {
                            Text(
                                text = stringResource(R.string.label_detached_feed),
                                style = typography.labelSmall,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }

                    Text(
                        text = " · ${formatRelativeTime(article.effectiveDateEpochMillis, nowEpochMillis)}",
                        style = typography.labelMedium,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }

                if (article.isStarred) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        painter = painterResource(id = R.drawable.ic_nav_starred_filled),
                        contentDescription = stringResource(R.string.cd_article_starred),
                        tint = colorScheme.tertiary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = titleAnnotated,
                        style = titleStyle,
                        color = titleColor,
                        maxLines = titleMaxLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (result.snippetHighlighted.text.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = snippetAnnotated,
                            style = typography.bodyMedium,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = snippetMaxLines,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (!article.coverImageUrl.isNullOrBlank() && !coverLoadFailed) {
                    AsyncImage(
                        model = article.coverImageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        onError = { coverLoadFailed = true },
                        modifier = Modifier
                            .size(82.dp)
                            .clip(ThumbnailShape)
                            .background(colorScheme.surfaceContainer)
                            .alpha(thumbnailAlpha),
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberHighlightedAnnotatedString(
    highlighted: HighlightedText,
    highlightColor: Color,
    highlightBackground: Color,
): AnnotatedString = remember(highlighted, highlightColor, highlightBackground) {
    buildAnnotatedString {
        append(highlighted.text)
        val spanStyle = SpanStyle(
            color = highlightColor,
            background = highlightBackground,
            fontWeight = FontWeight.SemiBold,
        )
        highlighted.highlights.forEach { span ->
            val safeStart = span.start.coerceIn(0, highlighted.text.length)
            val safeEnd = span.end.coerceIn(safeStart, highlighted.text.length)
            if (safeStart < safeEnd) {
                addStyle(spanStyle, safeStart, safeEnd)
            }
        }
    }
}

@Composable
private fun resolveSearchPlaceholder(
    activeScope: SearchScope,
    scopeTitle: String?,
): String = when (activeScope) {
    SearchScope.All -> stringResource(R.string.search_placeholder_all)
    SearchScope.Starred -> stringResource(R.string.search_placeholder_starred)
    is SearchScope.Folder,
    is SearchScope.Feed,
    -> if (!scopeTitle.isNullOrBlank()) {
        stringResource(R.string.search_placeholder_named_scope, scopeTitle)
    } else {
        stringResource(R.string.search_placeholder_all)
    }
}

@Composable
private fun resolveScopeChipLabel(
    scope: SearchScope,
    scopeTitle: String?,
): String = when (scope) {
    SearchScope.All -> stringResource(R.string.search_scope_all)
    SearchScope.Starred -> stringResource(R.string.nav_starred)
    is SearchScope.Folder,
    is SearchScope.Feed,
    -> scopeTitle?.takeIf { it.isNotBlank() } ?: stringResource(R.string.search_scope_current)
}

private val SearchBarShape = RoundedCornerShape(28.dp)
private val CardShape = RoundedCornerShape(16.dp)
private val ThumbnailShape = RoundedCornerShape(12.dp)
private val DetachedBadgeShape = RoundedCornerShape(6.dp)
private const val READ_THUMBNAIL_ALPHA = 0.72f
private const val LARGE_FONT_SCALE_THRESHOLD = 1.5f
