package com.arvinsyt.loomfeed.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedAmoledColorScheme
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedDarkColorScheme
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedLightColorScheme
import com.arvinsyt.loomfeed.core.model.ReaderFontFamily
import com.arvinsyt.loomfeed.core.model.ReaderThemeOption
import com.arvinsyt.loomfeed.core.model.UserPreferences
import kotlinx.coroutines.launch

fun ReaderFontFamily.toComposeFontFamily(): FontFamily = when (this) {
    ReaderFontFamily.SANS -> FontFamily.SansSerif
    ReaderFontFamily.SERIF -> FontFamily.Serif
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReaderTypographyBottomSheet(
    fontSizeSp: Int,
    lineHeight: Float,
    fontFamily: ReaderFontFamily,
    activeThemeOption: ReaderThemeOption,
    onSelectFontSizeSp: (Int) -> Unit,
    onSelectLineHeight: (Float) -> Unit,
    onSelectFontFamily: (ReaderFontFamily) -> Unit,
    onSelectThemeOption: (ReaderThemeOption) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    val scope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    LaunchedEffect(sheetState.currentValue) {
        if (sheetState.currentValue == SheetValue.PartiallyExpanded) {
            sheetState.expand()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = TypographySheetShape,
        containerColor = colorScheme.surfaceContainerLow,
        scrimColor = Color.Black.copy(alpha = 0.14f),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.reader_typography_sheet_title),
                    style = typography.titleMedium,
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

            // 1. Font size: 14 / 15 / 16 (default) / 18 / 20
            TypographySection(
                label = stringResource(R.string.reader_typography_font_size),
                valueBadge = stringResource(R.string.reader_typography_font_size_value, fontSizeSp),
            ) {
                val sizes = UserPreferences.SUPPORTED_FONT_SIZES_SP
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    sizes.forEachIndexed { index, sizeOption ->
                        ToggleButton(
                            checked = fontSizeSp == sizeOption,
                            onCheckedChange = { onSelectFontSizeSp(sizeOption) },
                            shapes = connectedButtonShapes(index, sizes.size),
                            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .semantics { role = Role.RadioButton },
                        ) {
                            Text(
                                text = sizeOption.toString(),
                                style = typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            // 2. Line height: 1.5 / 1.7 (default) / 1.9
            TypographySection(
                label = stringResource(R.string.reader_typography_line_height),
                valueBadge = stringResource(R.string.reader_typography_line_height_value, lineHeight),
            ) {
                val lineHeightLabels = listOf(
                    R.string.reader_typography_line_height_compact,
                    R.string.reader_typography_line_height_standard,
                    R.string.reader_typography_line_height_relaxed,
                )
                val normalizedCurrent = UserPreferences.normalizeLineHeight(lineHeight)
                val options = UserPreferences.SUPPORTED_LINE_HEIGHTS.zip(lineHeightLabels)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    options.forEachIndexed { index, (multiplier, labelRes) ->
                        ToggleButton(
                            checked = normalizedCurrent == multiplier,
                            onCheckedChange = { onSelectLineHeight(multiplier) },
                            shapes = connectedButtonShapes(index, options.size),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .semantics { role = Role.RadioButton },
                        ) {
                            Text(
                                text = stringResource(labelRes),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // 3. Font family: Sans / Serif
            TypographySection(
                label = stringResource(R.string.reader_typography_font_family),
            ) {
                val families = listOf(
                    ReaderFontFamily.SANS to R.string.reader_typography_font_sans,
                    ReaderFontFamily.SERIF to R.string.reader_typography_font_serif,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    families.forEachIndexed { index, (option, labelRes) ->
                        ToggleButton(
                            checked = fontFamily == option,
                            onCheckedChange = { onSelectFontFamily(option) },
                            shapes = connectedButtonShapes(index, families.size),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .semantics { role = Role.RadioButton },
                        ) {
                            Text(
                                text = stringResource(labelRes),
                                fontFamily = option.toComposeFontFamily(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // 4. 4-way theme quick toggle: System / Light / Dark / AMOLED Black
            TypographySection(
                label = stringResource(R.string.reader_typography_theme),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemeOptionPairRow(
                        leading = ReaderThemeOption.SYSTEM to R.string.theme_option_system,
                        trailing = ReaderThemeOption.LIGHT to R.string.theme_option_light,
                        activeThemeOption = activeThemeOption,
                        onSelectThemeOption = onSelectThemeOption,
                    )
                    ThemeOptionPairRow(
                        leading = ReaderThemeOption.DARK to R.string.theme_option_dark,
                        trailing = ReaderThemeOption.AMOLED_BLACK to R.string.theme_option_amoled,
                        activeThemeOption = activeThemeOption,
                        onSelectThemeOption = onSelectThemeOption,
                    )
                }
            }
        }
    }
}

@Composable
private fun TypographySection(
    label: String,
    valueBadge: String? = null,
    content: @Composable () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = typography.labelLarge,
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { heading() },
            )
            if (valueBadge != null) {
                Text(
                    text = valueBadge,
                    style = typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = colorScheme.primary,
                )
            }
        }
        content()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ThemeOptionPairRow(
    leading: Pair<ReaderThemeOption, Int>,
    trailing: Pair<ReaderThemeOption, Int>,
    activeThemeOption: ReaderThemeOption,
    onSelectThemeOption: (ReaderThemeOption) -> Unit,
) {
    val pair = listOf(leading, trailing)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        pair.forEachIndexed { index, (option, labelRes) ->
            ToggleButton(
                checked = activeThemeOption == option,
                onCheckedChange = { onSelectThemeOption(option) },
                shapes = connectedButtonShapes(index, pair.size),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .semantics { role = Role.RadioButton },
            ) {
                ThemeSwatchDot(option = option)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(labelRes),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ThemeSwatchDot(
    option: ReaderThemeOption,
    modifier: Modifier = Modifier,
) {
    val outlineColor = MaterialTheme.colorScheme.outline
    Canvas(modifier = modifier.size(12.dp)) {
        val strokeWidth = 1.dp.toPx()
        val radius = (size.minDimension - strokeWidth) / 2f
        val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
        val arcSize = Size(radius * 2f, radius * 2f)
        when (option) {
            ReaderThemeOption.SYSTEM -> {
                drawArc(
                    color = LoomfeedLightColorScheme.surface,
                    startAngle = 90f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = topLeft,
                    size = arcSize,
                )
                drawArc(
                    color = LoomfeedDarkColorScheme.surface,
                    startAngle = 270f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = topLeft,
                    size = arcSize,
                )
            }

            ReaderThemeOption.LIGHT -> drawCircle(color = LoomfeedLightColorScheme.surface, radius = radius)
            ReaderThemeOption.DARK -> drawCircle(color = LoomfeedDarkColorScheme.surface, radius = radius)
            ReaderThemeOption.AMOLED_BLACK -> drawCircle(color = LoomfeedAmoledColorScheme.surface, radius = radius)
        }
        drawCircle(
            color = outlineColor,
            radius = radius,
            style = Stroke(width = strokeWidth),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun connectedButtonShapes(
    index: Int,
    count: Int,
): ToggleButtonShapes = when (index) {
    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
    count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
}

private val TypographySheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
