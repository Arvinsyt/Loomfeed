package com.arvinsyt.loomfeed.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.feed.ArticleBodyParser
import com.arvinsyt.loomfeed.core.model.Article
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.ArticleSearchResult
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedDirectoryItem
import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.HighlightedText
import com.arvinsyt.loomfeed.core.model.ReaderArticle
import com.arvinsyt.loomfeed.core.model.ReaderThemeOption
import com.arvinsyt.loomfeed.core.model.ThemeMode
import com.arvinsyt.loomfeed.core.model.UserPreferences
import com.arvinsyt.loomfeed.feature.feed.FeedUiState
import com.arvinsyt.loomfeed.feature.reader.ReaderScreen
import com.arvinsyt.loomfeed.feature.reader.ReaderScreenCallbacks
import com.arvinsyt.loomfeed.feature.reader.ReaderUiState
import com.arvinsyt.loomfeed.feature.search.SearchScreen
import com.arvinsyt.loomfeed.feature.search.SearchUiState
import com.arvinsyt.loomfeed.feature.settings.SettingsScreen
import com.arvinsyt.loomfeed.feature.settings.SettingsScreenCallbacks
import com.arvinsyt.loomfeed.feature.settings.SettingsUiState
import com.arvinsyt.loomfeed.feature.starred.StarredUiState
import com.arvinsyt.loomfeed.feature.subscriptions.SubscriptionsUiState
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EndToEndMainFlowUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun mainFlow_navigatesAcrossTabsReaderTypographySearchAndSettingsWithExpressiveTransitions() {
        verifyEndToEndFlow(reduceMotion = false)
    }

    @Test
    fun mainFlow_navigatesAcrossAllTiersCleanlyUnderReduceMotion() {
        verifyEndToEndFlow(reduceMotion = true)
    }

    private fun verifyEndToEndFlow(reduceMotion: Boolean) {
        val context = composeRule.activity
        val nowMs = 1_767_000_000_000L
        val feedArticle = ArticleListItem(
            id = 1L,
            feedId = 10L,
            feedDisplayTitle = "织物周刊",
            feedFaviconUrl = null,
            title = "主链路回归：从信息流到纸感阅读器",
            summary = "端到端覆盖 Nav 3 分层转场、排版底栏、搜索与设置。",
            coverImageUrl = null,
            effectiveDateEpochMillis = nowMs - 10 * 60_000L,
            isRead = false,
            isStarred = true,
        )
        val bodyHtml = "<p>这是用于验证端到端主链路的正文段落。</p>"
        val parsed = ArticleBodyParser.parseSync(bodyHtml, baseUrl = "https://example.com/1")
        val readerArticle = ReaderArticle(
            article = Article(
                id = 1L,
                feedId = 10L,
                canonicalLink = "https://example.com/1",
                contentFingerprint = "e2e-fp-1",
                title = feedArticle.title,
                author = "编辑部",
                summary = feedArticle.summary,
                bodyHtml = bodyHtml,
                bodyPlainText = "正文",
                fetchedAtEpochMillis = nowMs - 10 * 60_000L,
                effectiveDateEpochMillis = nowMs - 10 * 60_000L,
                isRead = true,
                isStarred = true,
            ),
            feedDisplayTitle = "织物周刊",
            feedFaviconUrl = null,
            feedSiteUrl = "https://example.com",
        )
        val sampleFeed = Feed(
            id = 10L,
            canonicalUrl = "https://example.com/feed.xml",
            remoteTitle = "织物周刊",
            createdAtEpochMillis = nowMs - 86_400_000L,
        )

        var selectedThemeOption = ReaderThemeOption.SYSTEM
        var selectedFontSizeSp = 16

        composeRule.setContent {
            var themeMode by remember { mutableStateOf(ThemeMode.SYSTEM) }
            var useAmoled by remember { mutableStateOf(false) }
            var activeThemeOption by remember { mutableStateOf(ReaderThemeOption.SYSTEM) }
            var fontSizeSp by remember { mutableStateOf(16) }
            var typographySheetOpen by remember { mutableStateOf(false) }

            LoomfeedTheme(
                themeMode = themeMode,
                useAmoledBlack = useAmoled,
                useDynamicColor = false,
                reduceMotion = reduceMotion,
            ) {
                val feedPaging = remember {
                    flowOf(PagingData.from(listOf(feedArticle)))
                }.collectAsLazyPagingItems()
                val starredPaging = remember {
                    flowOf(PagingData.from(listOf(feedArticle)))
                }.collectAsLazyPagingItems()
                val searchPaging = remember {
                    flowOf(
                        PagingData.from(
                            listOf(
                                ArticleSearchResult(
                                    article = feedArticle,
                                    titleHighlighted = HighlightedText(feedArticle.title),
                                    feedTitleHighlighted = HighlightedText(feedArticle.feedDisplayTitle),
                                    authorHighlighted = null,
                                    snippetHighlighted = HighlightedText(feedArticle.summary),
                                ),
                            ),
                        ),
                    )
                }.collectAsLazyPagingItems()

                LoomfeedAppContent(
                    feedUiState = FeedUiState(
                        selectedFilter = FeedFilter.UNREAD,
                        unreadCount = 1,
                        totalCount = 1,
                        activeFeedCount = 1,
                        isInitialLoadComplete = true,
                    ),
                    feedArticles = feedPaging,
                    nowEpochMillis = nowMs,
                    callbacks = FeedAppCallbacks(),
                    starredUiState = StarredUiState(
                        starredCount = 1,
                        isInitialLoadComplete = true,
                    ),
                    starredArticles = starredPaging,
                    subscriptionsUiState = SubscriptionsUiState(
                        isInitialLoadComplete = true,
                        unfiledFeeds = listOf(FeedDirectoryItem(feed = sampleFeed, unreadCount = 1)),
                    ),
                    readerRoute = { _, _, onNavigateBack ->
                        ReaderScreen(
                            uiState = ReaderUiState(
                                article = readerArticle,
                                parsedBody = parsed,
                                isParsingBody = false,
                                readerFontSizeSp = fontSizeSp,
                                activeThemeOption = activeThemeOption,
                                isTypographySheetOpen = typographySheetOpen,
                            ),
                            nowEpochMillis = nowMs,
                            callbacks = ReaderScreenCallbacks(
                                onNavigateBack = onNavigateBack,
                                onOpenTypographySheet = { typographySheetOpen = true },
                                onDismissTypographySheet = { typographySheetOpen = false },
                                onSelectFontSizeSp = {
                                    fontSizeSp = it
                                    selectedFontSizeSp = it
                                },
                                onSelectThemeOption = { option ->
                                    activeThemeOption = option
                                    selectedThemeOption = option
                                    when (option) {
                                        ReaderThemeOption.SYSTEM -> themeMode = ThemeMode.SYSTEM
                                        ReaderThemeOption.LIGHT -> themeMode = ThemeMode.LIGHT
                                        ReaderThemeOption.DARK -> {
                                            themeMode = ThemeMode.DARK
                                            useAmoled = false
                                        }
                                        ReaderThemeOption.AMOLED_BLACK -> {
                                            themeMode = ThemeMode.DARK
                                            useAmoled = true
                                        }
                                    }
                                },
                            ),
                        )
                    },
                    searchRoute = { scope, onNavigateBack, _ ->
                        SearchScreen(
                            uiState = SearchUiState(
                                initialScope = scope,
                                activeScope = scope,
                            ),
                            results = searchPaging,
                            nowEpochMillis = nowMs,
                            onQueryChange = {},
                            onClearQuery = {},
                            onSelectScope = {},
                            onResultClick = {},
                            onNavigateBack = onNavigateBack,
                        )
                    },
                    settingsRoute = { onNavigateBack ->
                        SettingsScreen(
                            uiState = SettingsUiState(
                                preferences = UserPreferences(
                                    themeMode = themeMode,
                                    useAmoledBlack = useAmoled,
                                    readerFontSizeSp = fontSizeSp,
                                ),
                                activeFeedCount = 1,
                                versionName = "1.0.0",
                            ),
                            nowEpochMillis = nowMs,
                            callbacks = SettingsScreenCallbacks(
                                onNavigateBack = onNavigateBack,
                            ),
                        )
                    },
                )
            }
        }

        val tabFeed = context.getString(R.string.nav_feed)
        val tabStarred = context.getString(R.string.nav_starred)
        val tabSubscriptions = context.getString(R.string.nav_subscriptions)

        // 1. Feed -> Reader (horizontal slide push) -> Typography sheet -> back
        composeRule.onNodeWithText(feedArticle.title).assertIsDisplayed().performClick()
        composeRule.onNodeWithText("这是用于验证端到端主链路的正文段落。").assertIsDisplayed()

        composeRule.onNodeWithContentDescription(context.getString(R.string.reader_action_typography))
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNode(
            hasText(context.getString(R.string.theme_option_amoled)) and hasAnyAncestor(isDialog()),
        ).performClick()
        composeRule.onNode(hasText("18") and hasAnyAncestor(isDialog())).performClick()
        composeRule.onNode(
            hasText(context.getString(R.string.reader_action_close)) and hasAnyAncestor(isDialog()),
        ).performClick()
        composeRule.waitForIdle()
        assertEquals(ReaderThemeOption.AMOLED_BLACK, selectedThemeOption)
        assertEquals(18, selectedFontSizeSp)

        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_navigate_back))
            .performClick()
        composeRule.onNode(hasText(tabFeed) and isSelectable()).assertIsSelected()

        // 2. Feed -> Search (vertical translate push) -> back
        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_search)).performClick()
        composeRule.onNodeWithText(context.getString(R.string.search_idle_title)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_navigate_back))
            .performClick()
        composeRule.onNode(hasText(tabFeed) and isSelectable()).assertIsSelected()

        // 3. Switch to Starred tab (pure fade crossfade)
        composeRule.onNode(hasText(tabStarred) and isSelectable()).performClick()
        composeRule.onNode(hasText(tabStarred) and isSelectable()).assertIsSelected()
        composeRule.onNodeWithText(feedArticle.title).assertIsDisplayed()

        // 4. Switch to Subscriptions tab -> Settings (horizontal slide push) -> back
        composeRule.onNode(hasText(tabSubscriptions) and isSelectable()).performClick()
        composeRule.onNode(hasText(tabSubscriptions) and isSelectable()).assertIsSelected()
        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_open_settings))
            .performClick()
        composeRule.onNodeWithText(context.getString(R.string.settings_group_appearance))
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.settings_group_reading_browser))
            .assertIsDisplayed()
        composeRule.onNodeWithContentDescription(context.getString(R.string.cd_navigate_back))
            .performClick()
        composeRule.onNode(hasText(tabSubscriptions) and isSelectable()).assertIsSelected()
    }
}
