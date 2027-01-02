package com.arvinsyt.loomfeed.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class LoomfeedNavTransitionsTest {

    @Test
    fun destinationTierFor_classifiesAllProductionDestinations() {
        assertEquals(NavDestinationTier.TOP_LEVEL_TAB, destinationTierFor(LoomfeedDestination.Feed::class))
        assertEquals(NavDestinationTier.TOP_LEVEL_TAB, destinationTierFor(LoomfeedDestination.Starred::class))
        assertEquals(NavDestinationTier.TOP_LEVEL_TAB, destinationTierFor(LoomfeedDestination.Subscriptions::class))

        assertEquals(
            NavDestinationTier.SECONDARY_HORIZONTAL,
            destinationTierFor(LoomfeedDestination.FolderArticles::class),
        )
        assertEquals(
            NavDestinationTier.SECONDARY_HORIZONTAL,
            destinationTierFor(LoomfeedDestination.FeedArticles::class),
        )
        assertEquals(
            NavDestinationTier.SECONDARY_HORIZONTAL,
            destinationTierFor(LoomfeedDestination.Settings::class),
        )
        assertEquals(
            NavDestinationTier.SECONDARY_HORIZONTAL,
            destinationTierFor(LoomfeedDestination.ArticleReader::class),
        )

        assertEquals(
            NavDestinationTier.SEARCH_VERTICAL,
            destinationTierFor(LoomfeedDestination.Search::class),
        )
    }

    @Test
    fun classifyNavTransition_selectsTieredStyles() {
        assertEquals(
            NavTransitionStyle.TAB_CROSSFADE,
            classifyNavTransition(drivingTier = NavDestinationTier.TOP_LEVEL_TAB, reduceMotion = false),
        )
        assertEquals(
            NavTransitionStyle.HORIZONTAL_SLIDE,
            classifyNavTransition(drivingTier = NavDestinationTier.SECONDARY_HORIZONTAL, reduceMotion = false),
        )
        assertEquals(
            NavTransitionStyle.SEARCH_VERTICAL,
            classifyNavTransition(drivingTier = NavDestinationTier.SEARCH_VERTICAL, reduceMotion = false),
        )
        assertEquals(
            NavTransitionStyle.TAB_CROSSFADE,
            classifyNavTransition(drivingTier = null, reduceMotion = false),
        )
    }

    @Test
    fun classifyNavTransition_forcesInstantWhenReduceMotionEnabled() {
        for (tier in NavDestinationTier.entries) {
            assertEquals(
                NavTransitionStyle.INSTANT,
                classifyNavTransition(drivingTier = tier, reduceMotion = true),
            )
        }
        assertEquals(
            NavTransitionStyle.INSTANT,
            classifyNavTransition(drivingTier = null, reduceMotion = true),
        )
    }
}
