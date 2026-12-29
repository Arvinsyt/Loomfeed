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
import com.arvinsyt.loomfeed.core.model.FeedStatus
import com.arvinsyt.loomfeed.core.model.Folder
import com.arvinsyt.loomfeed.core.ui.FolderPickerChips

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
    isRetrying: Boolean,
    onCustomTitleChange: (String) -> Unit,
    onSelectFolder: (Long?) -> Unit,
    onSave: () -> Unit,
    onRetrySync: () -> Unit,
    onRequestUnsubscribe: () -> Unit,
    onDismissUnsubscribeConfirm: () -> Unit,
    onConfirmUnsubscribe: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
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
                text = state.feed.canonicalUrl,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (state.feed.status == FeedStatus.FAILING) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_error_outline),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(
                                    R.string.subscriptions_feed_failing_status,
                                    state.feed.consecutiveFailures.coerceAtLeast(1),
                                ),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        state.feed.lastErrorSummary?.takeIf { it.isNotBlank() }?.let { summary ->
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        FilledTonalButton(
                            onClick = onRetrySync,
                            enabled = !state.isSubmitting && !isRetrying,
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_refresh),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = stringResource(R.string.action_retry_sync))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = onSave,
                enabled = !state.isSubmitting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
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
        AlertDialog(
            onDismissRequest = onDismissUnsubscribeConfirm,
            title = {
                Text(text = stringResource(R.string.dialog_unsubscribe_title, state.feed.displayTitle))
            },
            text = {
                Text(text = stringResource(R.string.dialog_unsubscribe_message))
            },
            confirmButton = {
                TextButton(onClick = onConfirmUnsubscribe) {
                    Text(
                        text = stringResource(R.string.action_confirm_unsubscribe),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissUnsubscribeConfirm) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
