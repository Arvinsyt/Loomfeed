package com.arvinsyt.loomfeed.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LocalReduceMotion
import com.arvinsyt.loomfeed.core.model.DiscoveredFeedCandidate
import com.arvinsyt.loomfeed.core.model.FeedErrorCode
import com.arvinsyt.loomfeed.core.model.Folder

@Immutable
data class AddFeedCandidateItem(
    val candidate: DiscoveredFeedCandidate,
    val isSelected: Boolean,
)

@Immutable
data class AddFeedSheetState(
    val isOpen: Boolean = false,
    val urlInput: String = "",
    val selectedFolderId: Long? = null,
    val isDiscovering: Boolean = false,
    val isSubmitting: Boolean = false,
    val discoveredCandidates: List<AddFeedCandidateItem> = emptyList(),
    val errorCode: FeedErrorCode? = null,
    val errorDetail: String? = null,
) {
    val isBusy: Boolean
        get() = isDiscovering || isSubmitting

    val hasCandidates: Boolean
        get() = discoveredCandidates.isNotEmpty()

    val selectedCount: Int
        get() = discoveredCandidates.count { it.isSelected && !it.candidate.isAlreadySubscribed }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFeedModalBottomSheet(
    state: AddFeedSheetState,
    onUrlInputChange: (String) -> Unit,
    onDiscover: () -> Unit,
    onToggleCandidate: (String) -> Unit,
    onSubscribeSelected: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    folders: List<Folder> = emptyList(),
    onSelectFolder: (Long?) -> Unit = {},
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    val reduceMotion = LocalReduceMotion.current
    val errorText = state.errorCode?.let { formatFeedErrorMessage(it, state.errorDetail) }
    LaunchedEffect(sheetState.currentValue, state.hasCandidates) {
        if (state.hasCandidates && sheetState.currentValue == SheetValue.PartiallyExpanded) {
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
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.add_feed_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.add_feed_sheet_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedTextField(
                value = state.urlInput,
                onValueChange = onUrlInputChange,
                enabled = !state.isBusy,
                singleLine = true,
                isError = errorText != null,
                label = { Text(text = stringResource(R.string.add_feed_url_label)) },
                placeholder = { Text(text = stringResource(R.string.add_feed_url_placeholder)) },
                supportingText = errorText?.let { text ->
                    { Text(text = text) }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Search,
                ),
                keyboardActions = KeyboardActions(
                    onSearch = { if (!state.isBusy) onDiscover() },
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(16.dp))

            if (!state.hasCandidates) {
                Button(
                    onClick = onDiscover,
                    enabled = !state.isBusy && state.urlInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (state.isDiscovering) {
                        if (reduceMotion) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_search),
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
                        Text(text = stringResource(R.string.action_discovering_feeds))
                    } else {
                        Text(text = stringResource(R.string.action_discover_feeds))
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.add_feed_candidates_heading, state.discoveredCandidates.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 200.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = state.discoveredCandidates,
                        key = { it.candidate.canonicalUrl },
                    ) { item ->
                        DiscoveredFeedCandidateRow(
                            item = item,
                            enabled = !state.isBusy,
                            onToggle = { onToggleCandidate(item.candidate.canonicalUrl) },
                        )
                    }
                }
                if (folders.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    FolderPickerChips(
                        heading = stringResource(R.string.add_feed_folder_heading),
                        folders = folders,
                        selectedFolderId = state.selectedFolderId,
                        enabled = !state.isBusy,
                        onSelectFolder = onSelectFolder,
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onSubscribeSelected,
                    enabled = !state.isBusy && state.selectedCount > 0,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (state.isSubmitting) {
                        if (reduceMotion) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_empty_rss),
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
                        Text(text = stringResource(R.string.action_subscribing))
                    } else if (state.selectedCount > 0) {
                        Text(text = stringResource(R.string.action_subscribe_selected, state.selectedCount))
                    } else {
                        val allSubscribed = state.discoveredCandidates.all { it.candidate.isAlreadySubscribed }
                        Text(
                            text = stringResource(
                                if (allSubscribed) R.string.label_already_subscribed else R.string.action_subscribe,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoveredFeedCandidateRow(
    item: AddFeedCandidateItem,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val candidate = item.candidate
    val canToggle = enabled && !candidate.isAlreadySubscribed
    val rowShape = RoundedCornerShape(12.dp)

    Surface(
        shape = rowShape,
        color = if (candidate.isAlreadySubscribed) {
            MaterialTheme.colorScheme.surfaceContainerLowest
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .defaultMinSize(minHeight = 56.dp)
            .toggleable(
                value = item.isSelected || candidate.isAlreadySubscribed,
                enabled = canToggle,
                role = Role.Checkbox,
                onValueChange = { onToggle() },
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = item.isSelected || candidate.isAlreadySubscribed,
                onCheckedChange = null,
                enabled = canToggle,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = candidate.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (candidate.isAlreadySubscribed) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (candidate.isAlreadySubscribed) {
                        CandidateStatusBadge(
                            label = stringResource(R.string.label_already_subscribed),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    if (candidate.isCommentFeed) {
                        CandidateStatusBadge(
                            label = stringResource(R.string.label_comment_feed),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = insertUrlSoftBreaks(candidate.canonicalUrl),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CandidateStatusBadge(
    label: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
