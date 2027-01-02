package com.arvinsyt.loomfeed.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.Scene
import androidx.navigationevent.NavigationEvent
import kotlin.math.roundToInt

internal const val NAV_TIER_METADATA_KEY: String = "loomfeed_nav_tier"
internal const val PREDICTIVE_BACK_TARGET_SCALE: Float = 0.92f
private const val HORIZONTAL_PUSH_SLIDE_FRACTION: Float = 0.24f
private const val HORIZONTAL_PARALLAX_FRACTION: Float = 0.08f
private const val PREDICTIVE_EXIT_SLIDE_FRACTION: Float = 0.16f
private const val PREDICTIVE_PARALLAX_FRACTION: Float = 0.08f
private const val SEARCH_VERTICAL_SLIDE_FRACTION: Float = 0.12f

internal enum class NavDestinationTier {
    TOP_LEVEL_TAB,
    SECONDARY_HORIZONTAL,
    SEARCH_VERTICAL,
}

internal enum class NavTransitionStyle {
    INSTANT,
    TAB_CROSSFADE,
    HORIZONTAL_SLIDE,
    SEARCH_VERTICAL,
}

internal fun LoomfeedDestination.transitionTier(): NavDestinationTier = when (this) {
    LoomfeedDestination.Feed,
    LoomfeedDestination.Starred,
    LoomfeedDestination.Subscriptions,
    -> NavDestinationTier.TOP_LEVEL_TAB

    is LoomfeedDestination.FolderArticles,
    is LoomfeedDestination.FeedArticles,
    is LoomfeedDestination.ArticleReader,
    LoomfeedDestination.Settings,
    -> NavDestinationTier.SECONDARY_HORIZONTAL

    is LoomfeedDestination.Search -> NavDestinationTier.SEARCH_VERTICAL
}

internal fun navTierMetadata(tier: NavDestinationTier): Map<String, Any> =
    mapOf(NAV_TIER_METADATA_KEY to tier)

internal fun Scene<NavKey>.destinationTier(): NavDestinationTier? =
    entries.lastOrNull()?.metadata?.get(NAV_TIER_METADATA_KEY) as? NavDestinationTier

internal fun classifyNavTransition(
    initialTier: NavDestinationTier?,
    targetTier: NavDestinationTier?,
    isPop: Boolean,
    reduceMotion: Boolean,
): NavTransitionStyle {
    if (reduceMotion) return NavTransitionStyle.INSTANT
    val drivingTier = if (isPop) initialTier else targetTier
    return when (drivingTier) {
        NavDestinationTier.SEARCH_VERTICAL -> NavTransitionStyle.SEARCH_VERTICAL
        NavDestinationTier.SECONDARY_HORIZONTAL -> NavTransitionStyle.HORIZONTAL_SLIDE
        NavDestinationTier.TOP_LEVEL_TAB,
        null,
        -> NavTransitionStyle.TAB_CROSSFADE
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun buildNavPushTransition(
    initialTier: NavDestinationTier?,
    targetTier: NavDestinationTier?,
    motionScheme: MotionScheme,
    reduceMotion: Boolean,
): ContentTransform = when (
    classifyNavTransition(
        initialTier = initialTier,
        targetTier = targetTier,
        isPop = false,
        reduceMotion = reduceMotion,
    )
) {
    NavTransitionStyle.INSTANT -> EnterTransition.None togetherWith ExitTransition.None

    NavTransitionStyle.TAB_CROSSFADE ->
        fadeIn(motionScheme.defaultEffectsSpec()) togetherWith
            fadeOut(motionScheme.defaultEffectsSpec())

    NavTransitionStyle.HORIZONTAL_SLIDE -> ContentTransform(
        targetContentEnter = slideInHorizontally(motionScheme.slowSpatialSpec()) { fullWidth ->
            (fullWidth * HORIZONTAL_PUSH_SLIDE_FRACTION).roundToInt()
        } + fadeIn(motionScheme.defaultEffectsSpec()),
        initialContentExit = slideOutHorizontally(motionScheme.slowSpatialSpec()) { fullWidth ->
            -(fullWidth * HORIZONTAL_PARALLAX_FRACTION).roundToInt()
        } + fadeOut(motionScheme.fastEffectsSpec()),
        targetContentZIndex = 1f,
    )

    NavTransitionStyle.SEARCH_VERTICAL -> ContentTransform(
        targetContentEnter = slideInVertically(motionScheme.slowSpatialSpec()) { fullHeight ->
            (fullHeight * SEARCH_VERTICAL_SLIDE_FRACTION).roundToInt()
        } + fadeIn(motionScheme.defaultEffectsSpec()),
        initialContentExit = fadeOut(motionScheme.fastEffectsSpec()),
        targetContentZIndex = 1f,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun buildNavPopTransition(
    initialTier: NavDestinationTier?,
    targetTier: NavDestinationTier?,
    motionScheme: MotionScheme,
    reduceMotion: Boolean,
): ContentTransform = when (
    classifyNavTransition(
        initialTier = initialTier,
        targetTier = targetTier,
        isPop = true,
        reduceMotion = reduceMotion,
    )
) {
    NavTransitionStyle.INSTANT -> EnterTransition.None togetherWith ExitTransition.None

    NavTransitionStyle.TAB_CROSSFADE ->
        fadeIn(motionScheme.defaultEffectsSpec()) togetherWith
            fadeOut(motionScheme.defaultEffectsSpec())

    NavTransitionStyle.HORIZONTAL_SLIDE -> ContentTransform(
        targetContentEnter = slideInHorizontally(motionScheme.slowSpatialSpec()) { fullWidth ->
            -(fullWidth * HORIZONTAL_PARALLAX_FRACTION).roundToInt()
        } + fadeIn(motionScheme.defaultEffectsSpec()),
        initialContentExit = slideOutHorizontally(motionScheme.slowSpatialSpec()) { fullWidth ->
            (fullWidth * HORIZONTAL_PUSH_SLIDE_FRACTION).roundToInt()
        } + fadeOut(motionScheme.fastEffectsSpec()),
        targetContentZIndex = -1f,
    )

    NavTransitionStyle.SEARCH_VERTICAL -> ContentTransform(
        targetContentEnter = fadeIn(motionScheme.defaultEffectsSpec()),
        initialContentExit = slideOutVertically(motionScheme.slowSpatialSpec()) { fullHeight ->
            (fullHeight * SEARCH_VERTICAL_SLIDE_FRACTION).roundToInt()
        } + fadeOut(motionScheme.fastEffectsSpec()),
        targetContentZIndex = -1f,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun buildNavPredictivePopTransition(
    initialTier: NavDestinationTier?,
    targetTier: NavDestinationTier?,
    swipeEdge: Int,
    motionScheme: MotionScheme,
    reduceMotion: Boolean,
): ContentTransform = when (
    classifyNavTransition(
        initialTier = initialTier,
        targetTier = targetTier,
        isPop = true,
        reduceMotion = reduceMotion,
    )
) {
    NavTransitionStyle.INSTANT -> EnterTransition.None togetherWith ExitTransition.None

    NavTransitionStyle.TAB_CROSSFADE ->
        fadeIn(motionScheme.defaultEffectsSpec()) togetherWith
            fadeOut(motionScheme.defaultEffectsSpec())

    NavTransitionStyle.HORIZONTAL_SLIDE -> {
        val exitSign = if (swipeEdge == NavigationEvent.EDGE_RIGHT) -1 else 1
        ContentTransform(
            targetContentEnter = slideInHorizontally(motionScheme.slowSpatialSpec()) { fullWidth ->
                (-exitSign * fullWidth * PREDICTIVE_PARALLAX_FRACTION).roundToInt()
            } + fadeIn(motionScheme.defaultEffectsSpec()),
            initialContentExit = scaleOut(
                targetScale = PREDICTIVE_BACK_TARGET_SCALE,
                animationSpec = motionScheme.slowSpatialSpec(),
            ) + slideOutHorizontally(motionScheme.slowSpatialSpec()) { fullWidth ->
                (exitSign * fullWidth * PREDICTIVE_EXIT_SLIDE_FRACTION).roundToInt()
            } + fadeOut(motionScheme.defaultEffectsSpec()),
            targetContentZIndex = -1f,
        )
    }

    NavTransitionStyle.SEARCH_VERTICAL -> ContentTransform(
        targetContentEnter = fadeIn(motionScheme.defaultEffectsSpec()),
        initialContentExit = scaleOut(
            targetScale = PREDICTIVE_BACK_TARGET_SCALE,
            animationSpec = motionScheme.slowSpatialSpec(),
        ) + slideOutVertically(motionScheme.slowSpatialSpec()) { fullHeight ->
            (fullHeight * SEARCH_VERTICAL_SLIDE_FRACTION).roundToInt()
        } + fadeOut(motionScheme.defaultEffectsSpec()),
        targetContentZIndex = -1f,
    )
}
