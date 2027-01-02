package com.arvinsyt.loomfeed.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LocalReduceMotion
import com.arvinsyt.loomfeed.core.model.ArticleListItem

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArticleCard(
    article: ArticleListItem,
    nowEpochMillis: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    customActions: List<CustomAccessibilityAction> = emptyList(),
    titleOverride: AnnotatedString? = null,
    feedDisplayTitleOverride: AnnotatedString? = null,
    authorOverride: AnnotatedString? = null,
    summaryOverride: AnnotatedString? = null,
    summaryMaxLines: Int? = null,
    largeFontSummaryMaxLines: Int? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val motionScheme = MaterialTheme.motionScheme
    val reduceMotion = LocalReduceMotion.current
    val context = LocalContext.current
    val imagePolicy = LocalImageLoadingPolicy.current
    val isLargeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD

    val containerColor by animateColorAsState(
        targetValue = if (article.isRead) {
            colorScheme.surfaceContainerLowest
        } else {
            colorScheme.surfaceContainerLow
        },
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "articleCardContainerColor",
    )
    val titleStyle = if (article.isRead) {
        typography.titleMedium
    } else {
        typography.titleMediumEmphasized
    }
    val titleColor by animateColorAsState(
        targetValue = if (article.isRead) {
            colorScheme.onSurfaceVariant
        } else {
            colorScheme.onSurface
        },
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "articleCardTitleColor",
    )
    val thumbnailAlpha by animateFloatAsState(
        targetValue = if (article.isRead) READ_THUMBNAIL_ALPHA else 1f,
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "articleCardThumbnailAlpha",
    )
    val titleMaxLines = if (isLargeFont) 3 else 2
    val effectiveSummaryMaxLines = if (isLargeFont) {
        largeFontSummaryMaxLines ?: 1
    } else {
        summaryMaxLines ?: 2
    }
    val unreadLabel = stringResource(R.string.cd_article_unread)
    var coverLoadFailed by remember(article.coverImageUrl, imagePolicy.shouldBlockRemoteArticleImages) {
        mutableStateOf(false)
    }

    val resolvedTitle = remember(titleOverride, article.title) {
        insertUrlSoftBreaks(titleOverride ?: AnnotatedString(article.title))
    }
    val resolvedFeedTitle = feedDisplayTitleOverride
        ?: remember(article.feedDisplayTitle) { AnnotatedString(article.feedDisplayTitle) }
    val resolvedSummary = remember(summaryOverride, article.summary) {
        insertUrlSoftBreaks(summaryOverride ?: AnnotatedString(article.summary))
    }
    val feedAndAuthorLine = remember(resolvedFeedTitle, authorOverride) {
        if (authorOverride != null && authorOverride.text.isNotBlank()) {
            buildAnnotatedString {
                append(resolvedFeedTitle)
                append(" · ")
                append(authorOverride)
            }
        } else {
            resolvedFeedTitle
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = onLongClickLabel,
            )
            .semantics(mergeDescendants = true) {
                if (customActions.isNotEmpty()) {
                    this.customActions = customActions
                }
            },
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
                        text = feedAndAuthorLine,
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
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                AnimatedVisibility(
                    visible = article.isStarred,
                    enter = if (reduceMotion) EnterTransition.None else fadeIn(motionScheme.defaultEffectsSpec()),
                    exit = if (reduceMotion) ExitTransition.None else fadeOut(motionScheme.defaultEffectsSpec()),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            painter = painterResource(id = R.drawable.ic_nav_starred_filled),
                            contentDescription = stringResource(R.string.cd_article_starred),
                            tint = colorScheme.tertiary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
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
                        text = resolvedTitle,
                        style = titleStyle,
                        color = titleColor,
                        maxLines = titleMaxLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (resolvedSummary.text.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = resolvedSummary,
                            style = typography.bodyMedium,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = effectiveSummaryMaxLines,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                val coverUrl = article.coverImageUrl
                if (!coverUrl.isNullOrBlank() && !coverLoadFailed) {
                    val coverRequest = remember(context, coverUrl, imagePolicy, reduceMotion) {
                        buildArticleImageRequest(
                            context = context,
                            imageUrl = coverUrl,
                            policy = imagePolicy,
                            freezeAnimatedFirstFrame = reduceMotion,
                        )
                    }
                    AsyncImage(
                        model = coverRequest,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        onError = { coverLoadFailed = true },
                        modifier = Modifier
                            .testTag(ARTICLE_CARD_THUMBNAIL_TEST_TAG)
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

private val CardShape = RoundedCornerShape(16.dp)
private val ThumbnailShape = RoundedCornerShape(12.dp)
private val DetachedBadgeShape = RoundedCornerShape(6.dp)
private const val READ_THUMBNAIL_ALPHA = 0.72f
private const val LARGE_FONT_SCALE_THRESHOLD = 1.5f
internal const val ARTICLE_CARD_THUMBNAIL_TEST_TAG = "article_card_thumbnail"
