package com.arvinsyt.loomfeed.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LoomfeedAppShellTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun shell_defaultsToFeedZeroSubscriptionEmptyStateAndSwitchesAcrossThreeTabs() {
        val context = composeRule.activity
        val tabFeed = context.getString(R.string.nav_feed)
        val tabStarred = context.getString(R.string.nav_starred)
        val tabSubscriptions = context.getString(R.string.nav_subscriptions)
        val addFeedLabel = context.getString(R.string.action_add_feed)
        val importOpmlLabel = context.getString(R.string.action_import_opml)
        val zeroSubTitle = context.getString(R.string.empty_zero_subscriptions_title)
        val starredEmptyTitle = context.getString(R.string.empty_starred_title)

        composeRule.setContent {
            LoomfeedTheme {
                LoomfeedApp()
            }
        }

        // Default landing: Feed tab with zero-subscription dual entry actions
        composeRule.onNode(hasText(tabFeed) and isSelectable()).assertIsSelected()
        composeRule.onNodeWithText(zeroSubTitle).assertIsDisplayed()
        composeRule.onNodeWithText(addFeedLabel).assertIsDisplayed()
        composeRule.onNodeWithText(importOpmlLabel).assertIsDisplayed()

        // Switch to Starred tab
        composeRule.onNode(hasText(tabStarred) and isSelectable()).performClick()
        composeRule.onNode(hasText(tabStarred) and isSelectable()).assertIsSelected()
        composeRule.onNodeWithText(starredEmptyTitle).assertIsDisplayed()

        // Switch to Subscriptions tab
        composeRule.onNode(hasText(tabSubscriptions) and isSelectable()).performClick()
        composeRule.onNode(hasText(tabSubscriptions) and isSelectable()).assertIsSelected()
        composeRule.onNodeWithText(zeroSubTitle).assertIsDisplayed()
        composeRule.onNodeWithText(addFeedLabel).assertIsDisplayed()
        composeRule.onNodeWithText(importOpmlLabel).assertIsDisplayed()

        // Switch back to Feed tab
        composeRule.onNode(hasText(tabFeed) and isSelectable()).performClick()
        composeRule.onNode(hasText(tabFeed) and isSelectable()).assertIsSelected()
        assertTrue(composeRule.onAllNodesWithText(tabFeed).fetchSemanticsNodes().isNotEmpty())
    }
}
