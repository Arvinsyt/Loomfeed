package com.arvinsyt.loomfeed.navigation

import com.arvinsyt.loomfeed.core.model.FeedFilter
import com.arvinsyt.loomfeed.core.model.ReaderQueueSource
import com.arvinsyt.loomfeed.core.model.SearchScope
import org.junit.Assert.assertEquals
import org.junit.Test

class LoomfeedNavTransitionsTest {

    @Test
    fun transitionTier_classifiesTopLevelSecondaryAndSearchDestinations() {
        assertEquals(NavDestinationTier.TOP_LEVEL_TAB, LoomfeedDestination.Feed.transitionTier())
        assertEquals(NavDestinationTier.TOP_LEVEL_TAB, LoomfeedDestination.Starred.transitionTier())
        assertEquals(NavDestinationTier.TOP_LEVEL_TAB, LoomfeedDestination.Subscriptions.transitionTier())

        assertEquals(
            NavDestinationTier.SECONDARY_HORIZONTAL,
            LoomfeedDestination.FolderArticles(1L).transitionTier(),
        )
        assertEquals(
            NavDestinationTier.SECONDARY_HORIZONTAL,
            LoomfeedDestination.FeedArticles(2L).transitionTier(),
        )
        assertEquals(
            NavDestinationTier.SECONDARY_HORIZONTAL,
            LoomfeedDestination.Settings.transitionTier(),
        )
        assertEquals(
            NavDestinationTier.SECONDARY_HORIZONTAL,
            LoomfeedDestination.ArticleReader(
                initialArticleId = 3L,
                queueSource = ReaderQueueSource.AllArticles(FeedFilter.UNREAD),
            ).transitionTier(),
        )

        assertEquals(
            NavDestinationTier.SEARCH_VERTICAL,
            LoomfeedDestination.Search(SearchScope.All).transitionTier(),
        )
    }

    @Test
    fun classifyNavTransition_selectsTieredStylesForPushAndPop() {
        // Top-level tab switches -> pure fade crossfade
        assertEquals(
            NavTransitionStyle.TAB_CROSSFADE,
            classifyNavTransition(
                initialTier = NavDestinationTier.TOP_LEVEL_TAB,
                targetTier = NavDestinationTier.TOP_LEVEL_TAB,
                isPop = false,
                reduceMotion = false,
            ),
        )

        // Secondary list / Settings / Reader push & pop -> horizontal slide + fade
        assertEquals(
            NavTransitionStyle.HORIZONTAL_SLIDE,
            classifyNavTransition(
                initialTier = NavDestinationTier.TOP_LEVEL_TAB,
                targetTier = NavDestinationTier.SECONDARY_HORIZONTAL,
                isPop = false,
                reduceMotion = false,
            ),
        )
        assertEquals(
            NavTransitionStyle.HORIZONTAL_SLIDE,
            classifyNavTransition(
                initialTier = NavDestinationTier.SECONDARY_HORIZONTAL,
                targetTier = NavDestinationTier.TOP_LEVEL_TAB,
                isPop = true,
                reduceMotion = false,
            ),
        )

        // Search push & pop -> vertical translate + fade
        assertEquals(
            NavTransitionStyle.SEARCH_VERTICAL,
            classifyNavTransition(
                initialTier = NavDestinationTier.TOP_LEVEL_TAB,
                targetTier = NavDestinationTier.SEARCH_VERTICAL,
                isPop = false,
                reduceMotion = false,
            ),
        )
        assertEquals(
            NavTransitionStyle.SEARCH_VERTICAL,
            classifyNavTransition(
                initialTier = NavDestinationTier.SEARCH_VERTICAL,
                targetTier = NavDestinationTier.TOP_LEVEL_TAB,
                isPop = true,
                reduceMotion = false,
            ),
        )

        // Opening ArticleReader from Search uses horizontal push; popping back to Search uses horizontal pop
        assertEquals(
            NavTransitionStyle.HORIZONTAL_SLIDE,
            classifyNavTransition(
                initialTier = NavDestinationTier.SEARCH_VERTICAL,
                targetTier = NavDestinationTier.SECONDARY_HORIZONTAL,
                isPop = false,
                reduceMotion = false,
            ),
        )
        assertEquals(
            NavTransitionStyle.HORIZONTAL_SLIDE,
            classifyNavTransition(
                initialTier = NavDestinationTier.SECONDARY_HORIZONTAL,
                targetTier = NavDestinationTier.SEARCH_VERTICAL,
                isPop = true,
                reduceMotion = false,
            ),
        )
    }

    @Test
    fun classifyNavTransition_forcesInstantWhenReduceMotionEnabled() {
        assertEquals(
            NavTransitionStyle.INSTANT,
            classifyNavTransition(
                initialTier = NavDestinationTier.TOP_LEVEL_TAB,
                targetTier = NavDestinationTier.TOP_LEVEL_TAB,
                isPop = false,
                reduceMotion = true,
            ),
        )
        assertEquals(
            NavTransitionStyle.INSTANT,
            classifyNavTransition(
                initialTier = NavDestinationTier.TOP_LEVEL_TAB,
                targetTier = NavDestinationTier.SECONDARY_HORIZONTAL,
                isPop = false,
                reduceMotion = true,
            ),
        )
        assertEquals(
            NavTransitionStyle.INSTANT,
            classifyNavTransition(
                initialTier = NavDestinationTier.SEARCH_VERTICAL,
                targetTier = NavDestinationTier.TOP_LEVEL_TAB,
                isPop = true,
                reduceMotion = true,
            ),
        )
    }

    @Test
    fun predictiveBackConstants_matchSpecScale() {
        assertEquals(0.92f, PREDICTIVE_BACK_TARGET_SCALE, 0.0001f)
    }
}
