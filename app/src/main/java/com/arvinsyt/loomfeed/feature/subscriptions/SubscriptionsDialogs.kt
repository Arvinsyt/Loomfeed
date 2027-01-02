package com.arvinsyt.loomfeed.feature.subscriptions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LocalReduceMotion
import com.arvinsyt.loomfeed.core.model.Feed
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.ui.FolderPickerChips
import com.arvinsyt.loomfeed.core.ui.formatFeedBackoffRemaining
import com.arvinsyt.loomfeed.core.ui.formatFeedDiagnosticSummary
import com.arvinsyt.loomfeed.core.ui.formatRelativeTime
import com.arvinsyt.loomfeed.core.ui.insertUrlSoftBreaks

@Composable
fun FolderEditorDialog(
    state: FolderEditorDialogState,
    onNameChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val errorText = when (state.validationError) {
        FolderNameValidationError.BLANK -> stringResource(R.string.error_folder_name_blank)
        FolderNameValidationError.DUPLICATE -> stringResource(R.string.error_folder_name_duplicate)
        null -> null
    }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = stringResource(
                    if (state.isEditing) R.string.dialog_rename_folder_title else R.string.dialog_create_folder_title,
                ),
            )
        },
        text = {
            OutlinedTextField(
                value = state.nameInput,
                onValueChange = onNameChange,
                enabled = !state.isSubmitting,
                singleLine = true,
                isError = errorText != null,
                label = { Text(text = stringResource(R.string.folder_name_label)) },
                placeholder = { Text(text = stringResource(R.string.folder_name_placeholder)) },
                supportingText = errorText?.let { msg -> { Text(text = msg) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = { if (!state.isSubmitting) onConfirm() },
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !state.isSubmitting,
            ) {
                Text(
                    text = stringResource(
                        if (state.isEditing) R.string.action_save else R.string.action_create,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismissRequest,
                enabled = !state.isSubmitting,
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
fun DeleteFolderConfirmDialog(
    state: DeleteFolderDialogState,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(text = stringResource(R.string.dialog_delete_folder_title, state.folderName))
        },
        text = {
            Text(
                text = if (state.feedCount > 0) {
                    stringResource(R.string.dialog_delete_folder_message_with_feeds, state.feedCount)
                } else {
                    stringResource(R.string.dialog_delete_folder_message_empty)
                },
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.action_confirm_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditFeedModalBottomSheet(
    state: EditFeedSheetState,
    folders: List<Folder>,
    onCustomTitleChange: (String) -> Unit,
    onSelectFolder: (Long?) -> Unit,
    onSave: () -> Unit,
    onRequestUnsubscribe: () -> Unit,
    onDismissUnsubscribeConfirm: () -> Unit,
    onConfirmUnsubscribe: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(sheetState.currentValue) {
        if (sheetState.currentValue == SheetValue.PartiallyExpanded) {
            sheetState.expand()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.edit_feed_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = state.customTitleInput,
                onValueChange = onCustomTitleChange,
                enabled = !state.isSubmitting,
                singleLine = true,
                label = { Text(text = stringResource(R.string.edit_feed_custom_title_label)) },
                placeholder = { Text(text = state.feed.remoteTitle) },
                supportingText = {
                    Text(text = stringResource(R.string.edit_feed_custom_title_helper, state.feed.remoteTitle))
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = { if (!state.isSubmitting) onSave() },
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(16.dp))

            FolderPickerChips(
                heading = stringResource(R.string.edit_feed_folder_heading),
                folders = folders,
                selectedFolderId = state.selectedFolderId,
                enabled = !state.isSubmitting,
                onSelectFolder = onSelectFolder,
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.edit_feed_url_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = insertUrlSoftBreaks(state.feed.canonicalUrl),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = onSave,
                enabled = !state.isSubmitting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.isSubmitting) {
                    if (reduceMotion) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_refresh),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(text = stringResource(R.string.action_save))
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            OutlinedButton(
                onClick = onRequestUnsubscribe,
                enabled = !state.isSubmitting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.action_unsubscribe_feed),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    if (state.showUnsubscribeConfirm) {
        UnsubscribeFeedConfirmDialog(
            feedDisplayTitle = state.feed.displayTitle,
            onConfirm = onConfirmUnsubscribe,
            onDismissRequest = onDismissUnsubscribeConfirm,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedDiagnosticsModalBottomSheet(
    state: FeedDiagnosticsSheetState,
    isRetrying: Boolean,
    nowEpochMillis: Long,
    onRetry: () -> Unit,
    onJumpToCollisionTarget: (Feed) -> Unit,
    onRequestUnsubscribe: () -> Unit,
    onDismissUnsubscribeConfirm: () -> Unit,
    onConfirmUnsubscribe: () -> Unit,
    onOpenEditFeed: (Feed) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(sheetState.currentValue) {
        if (sheetState.currentValue == SheetValue.PartiallyExpanded) {
            sheetState.expand()
        }
    }

    val feed = state.feed
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val isBusy = isRetrying || state.isUnsubscribing
    val isCollision = feed.lastErrorCode == FeedErrorCode.REDIRECT_COLLISION
    val collisionTarget = state.collisionTargetFeed
    val summaryText = formatFeedDiagnosticSummary(feed, collisionTarget)
    val backoffText = formatFeedBackoffRemaining(
        backoffUntilEpochMillis = feed.backoffUntilEpochMillis,
        nowEpochMillis = nowEpochMillis,
    )

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.feed_diagnostics_sheet_title),
                style = typography.titleLarge,
                color = colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = feed.displayTitle,
                    style = typography.titleMedium,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = insertUrlSoftBreaks(feed.canonicalUrl),
                    style = typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colorScheme.errorContainer,
                contentColor = colorScheme.onErrorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_error_outline),
                        contentDescription = null,
                        tint = colorScheme.error,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(
                            R.string.feed_diagnostics_status_failing,
                            feed.consecutiveFailures.coerceAtLeast(1),
                        ),
                        style = typography.labelLarge,
                        color = colorScheme.onErrorContainer,
                    )
                }
            }

            if (summaryText.isNotBlank()) {
                DiagnosticFieldRow(
                    label = stringResource(R.string.feed_diagnostics_error_summary_label),
                    value = summaryText,
                    valueColor = colorScheme.error,
                )
            }

            val detailText = feed.lastErrorDetail?.takeIf { it.isNotBlank() && it != summaryText }
            if (detailText != null) {
                DiagnosticFieldRow(
                    label = stringResource(R.string.feed_diagnostics_error_detail_label),
                    value = detailText,
                )
            }

            if (backoffText != null) {
                DiagnosticFieldRow(
                    label = stringResource(R.string.feed_diagnostics_backoff_label),
                    value = backoffText,
                )
            }

            feed.lastSyncedAtEpochMillis?.let { lastSynced ->
                DiagnosticFieldRow(
                    label = stringResource(R.string.feed_diagnostics_last_sync_label),
                    value = formatRelativeTime(lastSynced, nowEpochMillis),
                )
            }

            feed.lastSuccessSyncAtEpochMillis?.let { lastSuccess ->
                DiagnosticFieldRow(
                    label = stringResource(R.string.feed_diagnostics_last_success_label),
                    value = formatRelativeTime(lastSuccess, nowEpochMillis),
                )
            }

            if (isCollision) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.feed_diagnostics_collision_heading),
                            style = typography.titleSmall,
                            color = colorScheme.error,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = if (collisionTarget != null) {
                                stringResource(
                                    R.string.feed_diagnostics_collision_description,
                                    collisionTarget.displayTitle,
                                )
                            } else {
                                stringResource(R.string.feed_diagnostics_collision_target_missing)
                            },
                            style = typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                        )
                        if (collisionTarget != null) {
                            FilledTonalButton(
                                onClick = { onJumpToCollisionTarget(collisionTarget) },
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(text = stringResource(R.string.action_jump_to_collision_target))
                            }
                        }
                        OutlinedButton(
                            onClick = onRequestUnsubscribe,
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.action_unsubscribe_duplicate_feed),
                                color = colorScheme.error,
                            )
                        }
                    }
                }
            }

            state.inlineFeedback?.let { feedback ->
                val feedbackText = when (feedback) {
                    DiagnosticRetryFeedback.OFFLINE -> stringResource(R.string.snackbar_offline_sync)
                    DiagnosticRetryFeedback.FAILED -> stringResource(R.string.feed_diagnostics_retry_still_failing)
                }
                Text(
                    text = feedbackText,
                    style = typography.bodySmall,
                    color = colorScheme.error,
                )
            }

            Button(
                onClick = onRetry,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isRetrying) {
                    if (reduceMotion) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_refresh),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = colorScheme.onPrimary,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.action_retrying_sync))
                } else {
                    Text(text = stringResource(R.string.action_retry_sync_now))
                }
            }

            TextButton(
                onClick = { onOpenEditFeed(feed) },
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.action_open_edit_feed))
            }
        }
    }

    if (state.showUnsubscribeConfirm) {
        UnsubscribeFeedConfirmDialog(
            feedDisplayTitle = feed.displayTitle,
            onConfirm = onConfirmUnsubscribe,
            onDismissRequest = onDismissUnsubscribeConfirm,
        )
    }
}

@Composable
private fun DiagnosticFieldRow(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = insertUrlSoftBreaks(value),
            style = MaterialTheme.typography.bodyMedium,
            color = valueColor,
        )
    }
}

@Composable
private fun UnsubscribeFeedConfirmDialog(
    feedDisplayTitle: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(text = stringResource(R.string.dialog_unsubscribe_title, feedDisplayTitle))
        },
        text = {
            Text(text = stringResource(R.string.dialog_unsubscribe_message))
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.action_confirm_unsubscribe),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    )
}
