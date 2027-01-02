package com.arvinsyt.loomfeed.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedEmptyState
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedScreenPreviews
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleSearchResult
import com.arvinsyt.loomfeed.core.model.HighlightSpan
import com.arvinsyt.loomfeed.core.model.HighlightedText
import com.arvinsyt.loomfeed.core.model.SearchScope
import com.arvinsyt.loomfeed.core.ui.ArticleCard
import kotlinx.coroutines.flow.flowOf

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

    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }
            .collect { currentText ->
                latestOnQueryChange(currentText)
            }
    }

    LaunchedEffect(Unit) {
        if (textFieldState.text.isEmpty()) {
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
                                        if (textFieldState.text.isEmpty()) {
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

                            if (textFieldState.text.isNotEmpty()) {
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
                textFieldState.text.isBlank() -> {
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
                    val colorScheme = MaterialTheme.colorScheme
                    val highlightColor = colorScheme.onPrimaryContainer
                    val highlightBackground = colorScheme.primaryContainer
                    val listState = key(uiState.submittedQuery, uiState.activeScope) {
                        rememberLazyListState()
                    }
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
                            val authorAnnotated = result.authorHighlighted?.let { author ->
                                rememberHighlightedAnnotatedString(
                                    highlighted = author,
                                    highlightColor = highlightColor,
                                    highlightBackground = highlightBackground,
                                )
                            }
                            val snippetAnnotated = rememberHighlightedAnnotatedString(
                                highlighted = result.snippetHighlighted,
                                highlightColor = highlightColor,
                                highlightBackground = highlightBackground,
                            )
                            ArticleCard(
                                article = result.article,
                                nowEpochMillis = nowEpochMillis,
                                onClick = {
                                    focusManager.clearFocus()
                                    onResultClick(result)
                                },
                                titleOverride = titleAnnotated,
                                feedDisplayTitleOverride = feedTitleAnnotated,
                                authorOverride = authorAnnotated,
                                summaryOverride = snippetAnnotated,
                                summaryMaxLines = 3,
                                largeFontSummaryMaxLines = 2,
                            )
                        }
                    }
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

@LoomfeedScreenPreviews
@Composable
private fun SearchScreenPreview() {
    val nowMs = 1_767_000_000_000L
    val sampleResults = flowOf(
        PagingData.from(
            listOf(
                ArticleSearchResult(
                    article = ArticleListItem(
                        id = 1L,
                        feedId = 10L,
                        feedDisplayTitle = "织物周刊",
                        feedFaviconUrl = null,
                        title = "离线中文全文检索与 FTS5 实践",
                        summary = "应用层预分词让 1 字、2 字和长词组检索都能准确命中。",
                        coverImageUrl = null,
                        effectiveDateEpochMillis = nowMs - 45 * 60_000L,
                        isRead = false,
                        isStarred = true,
                    ),
                    titleHighlighted = HighlightedText(
                        text = "离线中文全文检索与 FTS5 实践",
                        highlights = listOf(HighlightSpan(4, 8)),
                    ),
                    feedTitleHighlighted = HighlightedText(text = "织物周刊"),
                    authorHighlighted = null,
                    snippetHighlighted = HighlightedText(
                        text = "应用层预分词让 1 字、2 字和长词组检索都能准确命中。",
                        highlights = listOf(HighlightSpan(18, 20)),
                    ),
                ),
            ),
        ),
    ).collectAsLazyPagingItems()
    LoomfeedTheme(useDynamicColor = false) {
        SearchScreen(
            uiState = SearchUiState(
                initialScope = SearchScope.All,
                activeScope = SearchScope.All,
                queryInput = "全文检索",
                submittedQuery = "全文检索",
                hasValidQuery = true,
            ),
            results = sampleResults,
            nowEpochMillis = nowMs,
            onQueryChange = {},
            onClearQuery = {},
            onSelectScope = {},
            onResultClick = {},
            onNavigateBack = {},
        )
    }
}
