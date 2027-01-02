package com.arvinsyt.loomfeed.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.model.OpmlErrorCode
import com.arvinsyt.loomfeed.core.model.OpmlInitialSyncState
import com.arvinsyt.loomfeed.core.model.OpmlTransferUiState

@Composable
fun OpmlInitialSyncProgressBar(
    state: OpmlInitialSyncState,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(
                    R.string.opml_initial_sync_banner,
                    state.completedCount,
                    state.totalCount,
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )
            LinearProgressIndicator(
                progress = { state.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
    }
}

@Composable
fun OpmlTransferDialogsHost(
    state: OpmlTransferUiState,
    onDismissSummary: () -> Unit,
    onDismissError: () -> Unit,
) {
    val context = LocalContext.current
    val reduceMotion = remember(context) { isSystemReduceMotionEnabled(context) }

    if (state.isImporting) {
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
            title = {
                Text(text = stringResource(R.string.opml_import_progress_title))
            },
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (reduceMotion) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_empty_rss),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                        )
                    }
                    Text(
                        text = if (state.importProcessedOutlines > 0) {
                            stringResource(
                                R.string.opml_import_progress_message_counting,
                                state.importProcessedOutlines,
                            )
                        } else {
                            stringResource(R.string.opml_import_progress_message_starting)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {},
        )
        return
    }

    val summary = state.importSummary
    if (summary != null) {
        AlertDialog(
            onDismissRequest = onDismissSummary,
            title = {
                Text(text = stringResource(R.string.opml_import_summary_title))
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.opml_import_summary_imported, summary.importedCount),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = stringResource(
                            R.string.opml_import_summary_skipped_duplicates,
                            summary.skippedDuplicateCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = stringResource(R.string.opml_import_summary_invalid, summary.invalidCount),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (summary.reattachedDetachedCount > 0) {
                        Text(
                            text = stringResource(
                                R.string.opml_import_summary_reattached,
                                summary.reattachedDetachedCount,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (summary.importedCount > 0) {
                        Text(
                            text = if (summary.initialSyncStarted) {
                                stringResource(
                                    R.string.opml_import_summary_sync_started,
                                    summary.importedCount,
                                )
                            } else {
                                stringResource(R.string.opml_import_summary_offline_deferred)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissSummary) {
                    Text(text = stringResource(R.string.opml_import_summary_action_ok))
                }
            },
        )
        return
    }

    val error = state.importError
    if (error != null) {
        val messageRes = when (error.code) {
            OpmlErrorCode.FILE_TOO_LARGE -> R.string.opml_error_file_too_large
            OpmlErrorCode.INVALID_FORMAT -> R.string.opml_error_invalid_format
            OpmlErrorCode.READ_FAILED,
            OpmlErrorCode.WRITE_FAILED,
            OpmlErrorCode.NO_ACTIVE_FEEDS,
            -> R.string.opml_error_read_failed
        }
        AlertDialog(
            onDismissRequest = onDismissError,
            title = {
                Text(text = stringResource(R.string.opml_import_error_title))
            },
            text = {
                Text(
                    text = stringResource(messageRes),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = onDismissError) {
                    Text(text = stringResource(R.string.opml_import_summary_action_ok))
                }
            },
        )
    }
}
