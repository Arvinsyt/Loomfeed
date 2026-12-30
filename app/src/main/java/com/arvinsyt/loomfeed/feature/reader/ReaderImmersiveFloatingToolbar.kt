package com.arvinsyt.loomfeed.feature.reader

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.arvinsyt.loomfeed.R

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ReaderImmersiveFloatingToolbar(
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
    val typographyLabel = stringResource(R.string.reader_action_typography)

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
            )
        }

        IconButton(
            onClick = onOpenTypographySheet,
            colors = if (isTypographySheetOpen) {
                IconButtonDefaults.iconButtonColors(
                    containerColor = colorScheme.secondaryContainer,
                    contentColor = colorScheme.onSecondaryContainer,
                )
            } else {
                IconButtonDefaults.iconButtonColors(
                    contentColor = colorScheme.onSurfaceVariant,
                )
            },
            modifier = Modifier.semantics {
                contentDescription = typographyLabel
            },
        ) {
            Text(
                text = "Aa",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics {},
            )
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
