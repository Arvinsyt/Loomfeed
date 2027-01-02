package com.arvinsyt.loomfeed.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LocalReduceMotion
import com.arvinsyt.loomfeed.core.model.ArticleListItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SwipeableArticleCard(
    article: ArticleListItem,
    nowEpochMillis: Long,
    isListScrolling: () -> Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSwipeToggleRead: () -> Unit,
    onSwipeToggleStarred: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val hapticFeedback = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val motionScheme = MaterialTheme.motionScheme
    val reduceMotion = LocalReduceMotion.current

    val thresholdPx = with(density) { SWIPE_THRESHOLD_DP.dp.toPx() }
    val maxOffsetPx = with(density) { SWIPE_MAX_OFFSET_DP.dp.toPx() }
    val minEdgeGuardPx = with(density) { SWIPE_EDGE_GUARD_MIN_DP.dp.toPx() }

    val systemGestures = WindowInsets.systemGestures
    val systemLeftPx by rememberUpdatedState(systemGestures.getLeft(density, layoutDirection).toFloat())
    val systemRightPx by rememberUpdatedState(systemGestures.getRight(density, layoutDirection).toFloat())
    val windowWidthPx by rememberUpdatedState(LocalWindowInfo.current.containerSize.width.toFloat())

    val currentIsListScrolling by rememberUpdatedState(isListScrolling)
    val currentOnSwipeToggleRead by rememberUpdatedState(onSwipeToggleRead)
    val currentOnSwipeToggleStarred by rememberUpdatedState(onSwipeToggleStarred)
    val currentSpringSpec by rememberUpdatedState(motionScheme.defaultSpatialSpec<Float>())
    val currentReduceMotion by rememberUpdatedState(reduceMotion)

    val cardLeftInWindowPx = remember { mutableFloatStateOf(0f) }
    var displayOffsetPx by remember(article.id) { mutableFloatStateOf(0f) }
    // +1 for right-swipe reveal, -1 for left-swipe reveal, 0 when settled; prevents spring overshoot flashing opposite side
    var activeSwipeDirection by remember(article.id) { mutableIntStateOf(0) }
    var springBackJob by remember(article.id) { mutableStateOf<Job?>(null) }

    val toggleReadActionLabel = stringResource(
        if (article.isRead) R.string.action_mark_unread else R.string.action_mark_read,
    )
    val toggleStarredActionLabel = stringResource(
        if (article.isStarred) R.string.action_unstar else R.string.action_star,
    )
    val moreActionsLabel = stringResource(R.string.action_article_more_actions)

    val customActions = remember(
        toggleReadActionLabel,
        toggleStarredActionLabel,
        moreActionsLabel,
        onSwipeToggleRead,
        onSwipeToggleStarred,
        onLongClick,
    ) {
        listOf(
            CustomAccessibilityAction(toggleReadActionLabel) {
                onSwipeToggleRead()
                true
            },
            CustomAccessibilityAction(toggleStarredActionLabel) {
                onSwipeToggleStarred()
                true
            },
            CustomAccessibilityAction(moreActionsLabel) {
                onLongClick()
                true
            },
        )
    }

    fun launchSpringBack(fromOffset: Float) {
        springBackJob?.cancel()
        if (fromOffset == 0f || currentReduceMotion) {
            displayOffsetPx = 0f
            activeSwipeDirection = 0
            return
        }
        springBackJob = coroutineScope.launch {
            try {
                animate(
                    initialValue = fromOffset,
                    targetValue = 0f,
                    animationSpec = currentSpringSpec,
                ) { value, _ ->
                    displayOffsetPx = value
                }
            } finally {
                if (displayOffsetPx == 0f) {
                    activeSwipeDirection = 0
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { coordinates ->
                cardLeftInWindowPx.floatValue = coordinates.positionInWindow().x
            }
            .pointerInput(article.id, thresholdPx, maxOffsetPx, minEdgeGuardPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (currentIsListScrolling()) return@awaitEachGesture

                    val touchXInWindow = cardLeftInWindowPx.floatValue + down.position.x
                    if (
                        isWithinSystemEdgeGuard(
                            touchXInWindowPx = touchXInWindow,
                            windowWidthPx = windowWidthPx,
                            systemGestureLeftPx = systemLeftPx,
                            systemGestureRightPx = systemRightPx,
                            minEdgeGuardPx = minEdgeGuardPx,
                        )
                    ) {
                        return@awaitEachGesture
                    }

                    val touchSlop = viewConfiguration.touchSlop
                    var horizontalLocked = false
                    var cancelled = false
                    var settled = false
                    var baseOffsetPx = 0f
                    var hapticTriggered = false

                    fun applyHorizontalDrag(dx: Float) {
                        val targetOffset = calculateRubberBandOffset(baseOffsetPx + dx, thresholdPx, maxOffsetPx)
                        if (shouldTriggerThresholdHaptic(hapticTriggered, targetOffset, thresholdPx)) {
                            hapticTriggered = true
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        }
                        displayOffsetPx = targetOffset
                        if (targetOffset > 0f) {
                            activeSwipeDirection = 1
                        } else if (targetOffset < 0f) {
                            activeSwipeDirection = -1
                        }
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break

                            if (!change.pressed) {
                                break
                            }

                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y

                            if (!horizontalLocked) {
                                if (change.isConsumed || currentIsListScrolling()) {
                                    cancelled = true
                                    break
                                }
                                if (abs(dx) <= touchSlop && abs(dy) <= touchSlop) {
                                    continue
                                }
                                if (!isHorizontalSwipeInCone(dx, dy)) {
                                    cancelled = true
                                    break
                                }
                                horizontalLocked = true
                                springBackJob?.cancel()
                                springBackJob = null
                                baseOffsetPx = displayOffsetPx
                                hapticTriggered = abs(baseOffsetPx) >= thresholdPx
                            } else if (change.isConsumed) {
                                cancelled = true
                                break
                            }

                            change.consume()
                            applyHorizontalDrag(dx)
                        }

                        if (horizontalLocked) {
                            val finalOffset = displayOffsetPx
                            val action = if (cancelled) null else resolveSwipeAction(finalOffset, thresholdPx)
                            settled = true
                            launchSpringBack(finalOffset)
                            when (action) {
                                SwipeCardAction.TOGGLE_READ -> currentOnSwipeToggleRead()
                                SwipeCardAction.TOGGLE_STARRED -> currentOnSwipeToggleStarred()
                                null -> Unit
                            }
                        }
                    } finally {
                        if (horizontalLocked && !settled) {
                            launchSpringBack(displayOffsetPx)
                        }
                    }
                }
            },
    ) {
        val showReveal = (activeSwipeDirection > 0 && displayOffsetPx > REVEAL_VISIBILITY_EPSILON_PX) ||
            (activeSwipeDirection < 0 && displayOffsetPx < -REVEAL_VISIBILITY_EPSILON_PX)
        if (showReveal) {
            SwipeRevealBackground(
                offsetPx = displayOffsetPx,
                thresholdPx = thresholdPx,
                isRead = article.isRead,
                isStarred = article.isStarred,
                reduceMotion = reduceMotion,
                modifier = Modifier.matchParentSize(),
            )
        }

        ArticleCard(
            article = article,
            nowEpochMillis = nowEpochMillis,
            onClick = onClick,
            onLongClick = onLongClick,
            onLongClickLabel = moreActionsLabel,
            customActions = customActions,
            modifier = Modifier.graphicsLayer {
                translationX = displayOffsetPx
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SwipeRevealBackground(
    offsetPx: Float,
    thresholdPx: Float,
    isRead: Boolean,
    isStarred: Boolean,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val isRightSwipe = offsetPx > 0f
    val crossedThreshold = abs(offsetPx) >= thresholdPx
    val colorScheme = MaterialTheme.colorScheme
    val motionScheme = MaterialTheme.motionScheme

    val backgroundColor by animateColorAsState(
        targetValue = when {
            isRightSwipe && crossedThreshold -> colorScheme.primary
            isRightSwipe -> colorScheme.primaryContainer
            crossedThreshold -> colorScheme.tertiary
            else -> colorScheme.tertiaryContainer
        },
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "swipeRevealBg",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            isRightSwipe && crossedThreshold -> colorScheme.onPrimary
            isRightSwipe -> colorScheme.onPrimaryContainer
            crossedThreshold -> colorScheme.onTertiary
            else -> colorScheme.onTertiaryContainer
        },
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "swipeRevealContent",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (crossedThreshold && !reduceMotion) 1.15f else 1f,
        animationSpec = motionScheme.fastSpatialSpec(),
        label = "swipeRevealIconScale",
    )

    val iconRes = if (isRightSwipe) {
        if (isRead) R.drawable.ic_mark_unread else R.drawable.ic_done_all
    } else {
        if (isStarred) R.drawable.ic_nav_starred_outlined else R.drawable.ic_nav_starred_filled
    }
    val labelText = stringResource(
        if (isRightSwipe) {
            if (isRead) R.string.action_mark_unread else R.string.action_mark_read
        } else {
            if (isStarred) R.string.action_unstar else R.string.action_star
        },
    )

    Row(
        modifier = modifier
            .fillMaxSize()
            .clip(SwipeCardBackgroundShape)
            .background(backgroundColor)
            .padding(horizontal = 20.dp)
            .clearAndSetSemantics {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (isRightSwipe) Arrangement.Start else Arrangement.End,
    ) {
        if (isRightSwipe) {
            SwipeRevealIcon(iconRes = iconRes, tint = contentColor, scale = iconScale)
            Spacer(modifier = Modifier.width(8.dp))
            SwipeRevealLabel(text = labelText, color = contentColor)
        } else {
            SwipeRevealLabel(text = labelText, color = contentColor)
            Spacer(modifier = Modifier.width(8.dp))
            SwipeRevealIcon(iconRes = iconRes, tint = contentColor, scale = iconScale)
        }
    }
}

@Composable
private fun SwipeRevealIcon(
    iconRes: Int,
    tint: Color,
    scale: Float,
) {
    Icon(
        painter = painterResource(id = iconRes),
        contentDescription = null,
        tint = tint,
        modifier = Modifier
            .size(22.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    )
}

@Composable
private fun SwipeRevealLabel(
    text: String,
    color: Color,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = color,
        maxLines = 1,
    )
}

private val SwipeCardBackgroundShape = RoundedCornerShape(16.dp)
private const val REVEAL_VISIBILITY_EPSILON_PX = 0.5f
