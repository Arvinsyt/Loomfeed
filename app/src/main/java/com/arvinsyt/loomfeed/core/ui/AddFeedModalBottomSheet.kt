package com.arvinsyt.loomfeed.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.model.FeedErrorCode

@Immutable
data class AddFeedSheetState(
    val isOpen: Boolean = false,
    val urlInput: String = "",
    val isSubmitting: Boolean = false,
    val errorCode: FeedErrorCode? = null,
    val errorDetail: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFeedModalBottomSheet(
    state: AddFeedSheetState,
    onUrlInputChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    val errorText = state.errorCode?.let { mapFeedErrorToMessage(it, state.errorDetail) }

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
                enabled = !state.isSubmitting,
                singleLine = true,
                isError = errorText != null,
                label = { Text(text = stringResource(R.string.add_feed_url_label)) },
                placeholder = { Text(text = stringResource(R.string.add_feed_url_placeholder)) },
                supportingText = errorText?.let { text ->
                    { Text(text = text) }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { if (!state.isSubmitting) onSubmit() },
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onSubmit,
                enabled = !state.isSubmitting && state.urlInput.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.action_subscribing))
                } else {
                    Text(text = stringResource(R.string.action_subscribe))
                }
            }
        }
    }
}

@Composable
private fun mapFeedErrorToMessage(
    code: FeedErrorCode,
    detail: String?,
): String = when (code) {
    FeedErrorCode.INVALID_URL -> stringResource(R.string.error_invalid_url)
    FeedErrorCode.OFFLINE -> stringResource(R.string.error_offline)
    FeedErrorCode.HTTP_ERROR -> stringResource(R.string.error_http_failed, detail.orEmpty())
    FeedErrorCode.NETWORK_ERROR -> stringResource(R.string.error_network_failed)
    FeedErrorCode.RESPONSE_TOO_LARGE -> stringResource(R.string.error_response_too_large)
    FeedErrorCode.PARSE_ERROR -> stringResource(R.string.error_parse_failed)
    FeedErrorCode.REDIRECT_COLLISION -> stringResource(R.string.error_redirect_collision)
}
