package com.arvinsyt.loomfeed.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval
import com.arvinsyt.loomfeed.core.model.ReadRetentionPolicy
import com.arvinsyt.loomfeed.core.model.ThemeMode
import com.arvinsyt.loomfeed.core.model.UserPreferences
import com.arvinsyt.loomfeed.feature.feed.FeedUiState
import com.arvinsyt.loomfeed.feature.settings.SettingsScreen
import com.arvinsyt.loomfeed.feature.settings.SettingsScreenCallbacks
import com.arvinsyt.loomfeed.feature.settings.SettingsUiState
import com.arvinsyt.loomfeed.feature.subscriptions.SubscriptionsUiState
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun subscriptionsTopBarGear_opensSettingsAndReturnsBackToSubscriptions() {
        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                val emptyItems = flowOf(PagingData.empty<ArticleListItem>()).collectAsLazyPagingItems()
                LoomfeedAppContent(
                    feedUiState = FeedUiState(),
                    feedArticles = emptyItems,
                    nowEpochMillis = 1_767_000_000_000L,
                    callbacks = FeedAppCallbacks(),
                    subscriptionsUiState = SubscriptionsUiState(isInitialLoadComplete = true),
                    settingsRoute = { onNavigateBack ->
                        SettingsScreen(
                            uiState = SettingsUiState(
                                supportsDynamicColor = true,
                                versionName = "1.0.0",
                            ),
                            nowEpochMillis = 1_767_000_000_000L,
                            callbacks = SettingsScreenCallbacks(onNavigateBack = onNavigateBack),
                        )
                    },
                )
            }
        }

        // Switch to Subscriptions tab and tap the top-bar Settings gear icon
        composeRule.onNode(hasText("订阅") and isSelectable()).performClick()
        composeRule.onNodeWithContentDescription("打开设置").assertIsDisplayed().performClick()

        // Settings screen is open with its title and 4 groups
        composeRule.onNodeWithText("设置").assertIsDisplayed()
        composeRule.onNodeWithText("外观与主题").assertIsDisplayed()
        composeRule.onNodeWithText("阅读与浏览器").assertIsDisplayed()

        // Navigate back returns to Subscriptions
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.onNodeWithContentDescription("打开设置").assertIsDisplayed()
    }

    @Test
    fun settingsScreen_hidesDynamicColorBelowApi31AndEnforcesDisabledStatesAndConfirmDialogs() {
        var state by mutableStateOf(
            SettingsUiState(
                preferences = UserPreferences(
                    themeMode = ThemeMode.SYSTEM,
                    useAmoledBlack = false,
                    backgroundSyncInterval = BackgroundSyncInterval.OFF,
                    readRetentionPolicy = ReadRetentionPolicy.DAYS_30,
                ),
                activeFeedCount = 0,
                imageCacheSizeBytes = 2_621_440L,
                supportsDynamicColor = false,
                versionName = "1.0.0",
            ),
        )
        var shortenConfirmed = false
        var clearCacheConfirmed = false

        composeRule.setContent {
            LoomfeedTheme(useDynamicColor = false) {
                SettingsScreen(
                    uiState = state,
                    nowEpochMillis = 1_767_000_000_000L,
                    callbacks = SettingsScreenCallbacks(
                        onOpenPicker = { picker -> state = state.copy(activePickerDialog = picker) },
                        onDismissPicker = { state = state.copy(activePickerDialog = null) },
                        onToggleAmoledBlack = { enabled ->
                            state = state.copy(
                                preferences = state.preferences.copy(useAmoledBlack = enabled),
                            )
                        },
                        onSelectReadRetentionPolicy = { target ->
                            state = state.copy(
                                activePickerDialog = null,
                                pendingShortenRetentionPolicy = target,
                            )
                        },
                        onConfirmShortenRetention = {
                            shortenConfirmed = true
                            val target = state.pendingShortenRetentionPolicy ?: ReadRetentionPolicy.DAYS_7
                            state = state.copy(
                                preferences = state.preferences.copy(readRetentionPolicy = target),
                                pendingShortenRetentionPolicy = null,
                            )
                        },
                        onDismissShortenRetention = {
                            state = state.copy(pendingShortenRetentionPolicy = null)
                        },
                        onRequestClearImageCache = {
                            state = state.copy(showClearImageCacheConfirm = true)
                        },
                        onConfirmClearImageCache = {
                            clearCacheConfirmed = true
                            state = state.copy(
                                showClearImageCacheConfirm = false,
                                imageCacheSizeBytes = 0L,
                            )
                        },
                        onDismissClearImageCache = {
                            state = state.copy(showClearImageCacheConfirm = false)
                        },
                        onOpenLicenses = { state = state.copy(showLicensesDialog = true) },
                        onDismissLicenses = { state = state.copy(showLicensesDialog = false) },
                    ),
                )
            }
        }

        // Dynamic Color is hidden when supportsDynamicColor = false (API < 31)
        composeRule.onNodeWithText("Dynamic Color 动态取色").assertDoesNotExist()

        // Toggle AMOLED switch
        composeRule.onNodeWithText("纯黑 AMOLED").assertIsOff().performClick()
        composeRule.onNodeWithText("纯黑 AMOLED").assertIsOn()

        // Scroll to Sync & Data group
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("group_sync_data")
        composeRule.onNodeWithText("同步与数据").assertIsDisplayed()
        // Never-synced subtitle shown before first global Sync
        composeRule.onNodeWithText("关闭 · 尚未同步").assertIsDisplayed()
        // Background sync OFF disables syncWifiOnly toggle
        composeRule.onNodeWithText("仅 Wi-Fi 下后台同步").assertIsNotEnabled()
        // Zero active feeds disables OPML export
        composeRule.onNodeWithText("导出 OPML").assertIsNotEnabled()

        // Enabling background sync with lastGlobalSyncAt shows relative time subtitle & enables Wi-Fi toggle
        state = state.copy(
            preferences = state.preferences.copy(
                backgroundSyncInterval = BackgroundSyncInterval.HOURS_1,
                lastGlobalSyncAtEpochMillis = 1_767_000_000_000L - 15 * 60_000L,
            ),
        )
        composeRule.onNodeWithText("每 1 小时 · 上次同步：15 分钟前").assertIsDisplayed()
        composeRule.onNodeWithText("仅 Wi-Fi 下后台同步").assertIsEnabled()

        // Restore OFF for remainder of assertions
        state = state.copy(
            preferences = state.preferences.copy(
                backgroundSyncInterval = BackgroundSyncInterval.OFF,
            ),
        )
        composeRule.onNodeWithText("仅 Wi-Fi 下后台同步").assertIsNotEnabled()

        // Shortening retention period shows selectable radio semantics and confirmation dialog
        composeRule.onNodeWithText("历史已读文章清理周期").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasText("30 天") and isSelectable()).assertIsSelected()
        composeRule.onNode(hasText("7 天") and isSelectable()).assertIsNotSelected().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("缩短已读文章清理周期？").assertIsDisplayed()
        composeRule.onNodeWithText("确认并立即清理").performClick()
        composeRule.waitForIdle()
        assertTrue(shortenConfirmed)
        assertEquals(ReadRetentionPolicy.DAYS_7, state.preferences.readRetentionPolicy)

        // Clear image cache shows formatted size and confirmation dialog
        composeRule.onNodeWithText("当前占用 2.5 MB · 保留站点图标缓存").assertIsDisplayed()
        composeRule.onNodeWithText("清理图片缓存").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("清理图片缓存？").assertIsDisplayed()
        composeRule.onNodeWithText("确认清理").performClick()
        composeRule.waitForIdle()
        assertTrue(clearCacheConfirmed)
        composeRule.onNodeWithText("当前占用 0 B · 保留站点图标缓存").assertIsDisplayed()

        // Scroll to About group: version + licenses dialog
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("group_about")
        composeRule.onNodeWithText("关于").assertIsDisplayed()
        composeRule.onNodeWithText("v1.0.0").assertIsDisplayed()
        composeRule.onNodeWithText("开源许可").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("关闭").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // When active feeds exist, Export OPML becomes enabled
        state = state.copy(activeFeedCount = 2)
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("group_sync_data")
        composeRule.onNodeWithText("导出 OPML").assertIsEnabled()
    }
}
