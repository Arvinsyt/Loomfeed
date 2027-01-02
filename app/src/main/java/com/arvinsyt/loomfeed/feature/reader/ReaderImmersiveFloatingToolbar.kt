package com.arvinsyt.loomfeed.feature.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LocalReduceMotion

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ReaderImmersiveFloatingToolbar(
    articleId: Long,
    isRead: Boolean,
    isStarred: Boolean,
    isTypographySheetOpen: Boolean,
    originalUrl: String?,
    onToggleReadStatus: () -> Unit,
    onToggleStarred: () -> Unit,
    onOpenTypographySheet: () -> Unit,
    onOpenOriginal: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val reduceMotion = LocalReduceMotion.current
    val typographyLabel = stringResource(R.string.reader_action_typography)

    val readPulseScale = rememberTogglePulseScale(
        resetKey = articleId,
        value = isRead,
        reduceMotion = reduceMotion,
    )
    val starPulseScale = rememberTogglePulseScale(
        resetKey = articleId,
        value = isStarred,
        reduceMotion = reduceMotion,
    )

    HorizontalFloatingToolbar(
        expanded = true,
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(),
        modifier = modifier,
    ) {
        IconButton(onClick = onToggleReadStatus) {
            Icon(
                painter = painterResource(
                    id = if (isRead) R.drawable.ic_mark_unread else R.drawable.ic_check,
                ),
                contentDescription = stringResource(
                    if (isRead) R.string.action_mark_unread else R.string.action_mark_read,
                ),
                tint = if (isRead) colorScheme.onSurfaceVariant else colorScheme.primary,
                modifier = Modifier.graphicsLayer {
                    scaleX = readPulseScale
                    scaleY = readPulseScale
                },
            )
        }

        IconButton(onClick = onToggleStarred) {
            Icon(
                painter = painterResource(
                    id = if (isStarred) {
                        R.drawable.ic_nav_starred_filled
                    } else {
                        R.drawable.ic_nav_starred_outlined
                    },
                ),
                contentDescription = stringResource(
                    if (isStarred) R.string.action_unstar else R.string.action_star,
                ),
                tint = if (isStarred) colorScheme.tertiary else colorScheme.onSurfaceVariant,
                modifier = Modifier.graphicsLayer {
                    scaleX = starPulseScale
                    scaleY = starPulseScale
                },
            )
        }

        Surface(
            onClick = onOpenTypographySheet,
            shape = CircleShape,
            color = if (isTypographySheetOpen) {
                colorScheme.secondaryContainer
            } else {
                Color.Transparent
            },
            contentColor = if (isTypographySheetOpen) {
                colorScheme.onSecondaryContainer
            } else {
                colorScheme.onSurfaceVariant
            },
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .semantics {
                    role = Role.Button
                    contentDescription = typographyLabel
                },
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "Aa",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }

        IconButton(
            onClick = { originalUrl?.let(onOpenOriginal) },
            enabled = originalUrl != null,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_open_in_browser),
                contentDescription = stringResource(R.string.action_open_original),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun rememberTogglePulseScale(
    resetKey: Any?,
    value: Boolean,
    reduceMotion: Boolean,
): Float {
    val motionScheme = MaterialTheme.motionScheme
    val pulseScale = remember(resetKey) { Animatable(1f) }
    var initialized by remember(resetKey) { mutableStateOf(false) }

    LaunchedEffect(resetKey, value, reduceMotion) {
        if (!initialized) {
            initialized = true
            pulseScale.snapTo(1f)
            return@LaunchedEffect
        }
        if (reduceMotion) {
            pulseScale.snapTo(1f)
            return@LaunchedEffect
        }
        try {
            pulseScale.snapTo(TOOLBAR_TAP_PULSE_SCALE)
            pulseScale.animateTo(1f, animationSpec = motionScheme.fastSpatialSpec())
        } finally {
            pulseScale.snapTo(1f)
        }
    }

    return pulseScale.value
}

private const val TOOLBAR_TAP_PULSE_SCALE = 1.16f
