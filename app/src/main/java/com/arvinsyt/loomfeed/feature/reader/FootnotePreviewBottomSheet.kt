package com.arvinsyt.loomfeed.feature.reader

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.feed.ArticleFootnote
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FootnotePreviewBottomSheet(
    footnote: ArticleFootnote,
    onOpenLink: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    val scope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme
    val sheetFocusRequester = remember(footnote.id) { FocusRequester() }
    var hasMovedInitialFocus by remember(footnote.id) { mutableStateOf(false) }
    val annotated = rememberRichTextAnnotatedString(
        richText = footnote.content,
        onOpenLink = onOpenLink,
        onOpenFootnote = {},
    )

    LaunchedEffect(footnote.id, sheetState.currentValue) {
        if (!hasMovedInitialFocus && sheetState.currentValue != SheetValue.Hidden) {
            hasMovedInitialFocus = true
            withFrameNanos { }
            runCatching { sheetFocusRequester.requestFocus() }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(FOOTNOTE_SHEET_FOCUS_TARGET_TAG)
                    .focusRequester(sheetFocusRequester)
                    .focusable(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.reader_footnote_title, footnote.label),
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                TextButton(
                    onClick = {
                        scope.launch {
                            runCatching { sheetState.hide() }
                            onDismissRequest()
                        }
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(text = stringResource(R.string.reader_action_close))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            SelectionContainer {
                Text(
                    text = annotated,
                    style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Simple),
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                )
            }
        }
    }
}

internal const val FOOTNOTE_SHEET_FOCUS_TARGET_TAG = "footnote_sheet_focus_target"
