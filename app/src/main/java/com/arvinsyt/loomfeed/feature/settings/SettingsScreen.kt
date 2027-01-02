package com.arvinsyt.loomfeed.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvinsyt.loomfeed.R
import com.arvinsyt.loomfeed.core.designsystem.LocalTalkBackEnabled
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedScreenPreviews
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.designsystem.resolveAccessibleSnackbarDuration
import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval
import com.arvinsyt.loomfeed.core.model.OpmlExportErrorCode
import com.arvinsyt.loomfeed.core.model.ReadRetentionPolicy
import com.arvinsyt.loomfeed.core.model.ReaderFontFamily
import com.arvinsyt.loomfeed.core.model.ThemeMode
import com.arvinsyt.loomfeed.core.model.UserPreferences
import com.arvinsyt.loomfeed.core.ui.formatRelativeTime
import com.arvinsyt.loomfeed.core.ui.formatStorageSizeBytes

@Immutable
data class SettingsScreenCallbacks(
    val onNavigateBack: () -> Unit = {},
    val onOpenPicker: (SettingsPickerDialog) -> Unit = {},
    val onDismissPicker: () -> Unit = {},
    val onSelectThemeMode: (ThemeMode) -> Unit = {},
    val onToggleAmoledBlack: (Boolean) -> Unit = {},
    val onToggleDynamicColor: (Boolean) -> Unit = {},
    val onSelectFontSizeSp: (Int) -> Unit = {},
    val onSelectLineHeight: (Float) -> Unit = {},
    val onSelectFontFamily: (ReaderFontFamily) -> Unit = {},
    val onSelectOpenLinksInCustomTabs: (Boolean) -> Unit = {},
    val onSelectBackgroundSyncInterval: (BackgroundSyncInterval) -> Unit = {},
    val onToggleSyncWifiOnly: (Boolean) -> Unit = {},
    val onToggleLoadImagesWifiOnly: (Boolean) -> Unit = {},
    val onSelectReadRetentionPolicy: (ReadRetentionPolicy) -> Unit = {},
    val onConfirmShortenRetention: () -> Unit = {},
    val onDismissShortenRetention: () -> Unit = {},
    val onRequestClearImageCache: () -> Unit = {},
    val onConfirmClearImageCache: () -> Unit = {},
    val onDismissClearImageCache: () -> Unit = {},
    val onImportOpmlClick: () -> Unit = {},
    val onExportOpmlClick: () -> Unit = {},
    val onOpenLicenses: () -> Unit = {},
    val onDismissLicenses: () -> Unit = {},
    val onMessageShown: (Long) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    nowEpochMillis: Long,
    callbacks: SettingsScreenCallbacks,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val talkBackEnabled = LocalTalkBackEnabled.current
    val message = uiState.pendingMessage
    val messageText = message?.let { formatSettingsSnackbarMessage(it) }

    LaunchedEffect(message?.id) {
        if (message != null && messageText != null) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = messageText,
                duration = resolveAccessibleSnackbarDuration(
                    hasAction = false,
                    talkBackEnabled = talkBackEnabled,
                ),
            )
            callbacks.onMessageShown(message.id)
        }
    }

    val prefs = uiState.preferences
    val formattedCacheSize = remember(uiState.imageCacheSizeBytes) {
        formatStorageSizeBytes(uiState.imageCacheSizeBytes)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        modifier = Modifier.semantics { heading() },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = callbacks.onNavigateBack) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.cd_navigate_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 8.dp,
                bottom = 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // 1. 外观与主题
            item(key = "group_appearance") {
                val itemCount = if (uiState.supportsDynamicColor) 3 else 2
                SettingsSegmentedGroup(
                    title = stringResource(R.string.settings_group_appearance),
                ) {
                    SettingsActionSegmentRow(
                        title = stringResource(R.string.settings_theme_mode),
                        supportingText = themeModeLabel(prefs.themeMode),
                        index = 0,
                        count = itemCount,
                        onClick = { callbacks.onOpenPicker(SettingsPickerDialog.THEME_MODE) },
                    )
                    SettingsSwitchSegmentRow(
                        title = stringResource(R.string.settings_amoled_black),
                        supportingText = stringResource(R.string.settings_amoled_black_subtitle),
                        checked = prefs.useAmoledBlack,
                        onCheckedChange = callbacks.onToggleAmoledBlack,
                        index = 1,
                        count = itemCount,
                    )
                    if (uiState.supportsDynamicColor) {
                        SettingsSwitchSegmentRow(
                            title = stringResource(R.string.settings_dynamic_color),
                            supportingText = stringResource(R.string.settings_dynamic_color_subtitle),
                            checked = prefs.useDynamicColor,
                            onCheckedChange = callbacks.onToggleDynamicColor,
                            index = 2,
                            count = itemCount,
                        )
                    }
                }
            }

            // 2. 阅读与浏览器
            item(key = "group_reading_browser") {
                SettingsSegmentedGroup(
                    title = stringResource(R.string.settings_group_reading_browser),
                ) {
                    SettingsActionSegmentRow(
                        title = stringResource(R.string.settings_reader_font_size),
                        supportingText = stringResource(
                            R.string.reader_typography_font_size_value,
                            prefs.readerFontSizeSp,
                        ),
                        index = 0,
                        count = 4,
                        onClick = { callbacks.onOpenPicker(SettingsPickerDialog.FONT_SIZE) },
                    )
                    SettingsActionSegmentRow(
                        title = stringResource(R.string.settings_reader_line_height),
                        supportingText = lineHeightLabel(prefs.readerLineHeight),
                        index = 1,
                        count = 4,
                        onClick = { callbacks.onOpenPicker(SettingsPickerDialog.LINE_HEIGHT) },
                    )
                    SettingsActionSegmentRow(
                        title = stringResource(R.string.settings_reader_font_family),
                        supportingText = fontFamilyLabel(prefs.readerFontFamily),
                        index = 2,
                        count = 4,
                        onClick = { callbacks.onOpenPicker(SettingsPickerDialog.FONT_FAMILY) },
                    )
                    SettingsActionSegmentRow(
                        title = stringResource(R.string.settings_open_links_mode),
                        supportingText = openLinksModeLabel(prefs.openLinksInCustomTabs),
                        index = 3,
                        count = 4,
                        onClick = { callbacks.onOpenPicker(SettingsPickerDialog.OPEN_LINKS_MODE) },
                    )
                }
            }

            // 3. 同步与数据
            item(key = "group_sync_data") {
                val intervalLabel = backgroundSyncIntervalLabel(prefs.backgroundSyncInterval)
                val syncSubtitle = prefs.lastGlobalSyncAtEpochMillis?.let { lastSyncMs ->
                    stringResource(
                        R.string.settings_sync_interval_subtitle_with_time,
                        intervalLabel,
                        formatRelativeTime(lastSyncMs, nowEpochMillis),
                    )
                } ?: stringResource(
                    R.string.settings_sync_interval_subtitle_never,
                    intervalLabel,
                )
                val retentionSubtitle = if (uiState.isRunningRetentionCleanup) {
                    stringResource(R.string.settings_retention_cleaning_subtitle)
                } else {
                    stringResource(
                        R.string.settings_retention_subtitle,
                        retentionPolicyLabel(prefs.readRetentionPolicy),
                    )
                }
                val cacheSubtitle = if (uiState.isClearingImageCache) {
                    stringResource(R.string.settings_clear_image_cache_busy)
                } else {
                    stringResource(R.string.settings_clear_image_cache_subtitle, formattedCacheSize)
                }

                SettingsSegmentedGroup(
                    title = stringResource(R.string.settings_group_sync_data),
                ) {
                    SettingsActionSegmentRow(
                        title = stringResource(R.string.settings_background_sync_interval),
                        supportingText = syncSubtitle,
                        index = 0,
                        count = 7,
                        onClick = { callbacks.onOpenPicker(SettingsPickerDialog.BACKGROUND_SYNC_INTERVAL) },
                    )
                    SettingsSwitchSegmentRow(
                        title = stringResource(R.string.settings_sync_wifi_only),
                        supportingText = stringResource(
                            if (uiState.isSyncWifiOnlyEnabled) {
                                R.string.settings_sync_wifi_only_subtitle
                            } else {
                                R.string.settings_sync_wifi_only_disabled_subtitle
                            },
                        ),
                        checked = prefs.syncWifiOnly,
                        onCheckedChange = callbacks.onToggleSyncWifiOnly,
                        enabled = uiState.isSyncWifiOnlyEnabled,
                        index = 1,
                        count = 7,
                    )
                    SettingsSwitchSegmentRow(
                        title = stringResource(R.string.settings_load_images_wifi_only),
                        supportingText = stringResource(R.string.settings_load_images_wifi_only_subtitle),
                        checked = prefs.loadImagesWifiOnly,
                        onCheckedChange = callbacks.onToggleLoadImagesWifiOnly,
                        index = 2,
                        count = 7,
                    )
                    SettingsActionSegmentRow(
                        title = stringResource(R.string.settings_read_retention_policy),
                        supportingText = retentionSubtitle,
                        enabled = !uiState.isRunningRetentionCleanup,
                        index = 3,
                        count = 7,
                        onClick = { callbacks.onOpenPicker(SettingsPickerDialog.READ_RETENTION_POLICY) },
                    )
                    SettingsActionSegmentRow(
                        title = stringResource(R.string.settings_clear_image_cache),
                        supportingText = cacheSubtitle,
                        enabled = !uiState.isClearingImageCache,
                        index = 4,
                        count = 7,
                        onClick = callbacks.onRequestClearImageCache,
                    )
                    SettingsActionSegmentRow(
                        title = stringResource(R.string.settings_import_opml),
                        supportingText = stringResource(R.string.settings_import_opml_subtitle),
                        index = 5,
                        count = 7,
                        onClick = callbacks.onImportOpmlClick,
                    )
                    SettingsActionSegmentRow(
                        title = stringResource(R.string.settings_export_opml),
                        supportingText = stringResource(
                            when {
                                uiState.isExportingOpml -> R.string.settings_export_opml_busy
                                uiState.canExportOpml -> R.string.settings_export_opml_subtitle
                                else -> R.string.settings_export_opml_disabled_subtitle
                            },
                        ),
                        enabled = uiState.canExportOpml,
                        index = 6,
                        count = 7,
                        onClick = callbacks.onExportOpmlClick,
                    )
                }
            }

            // 4. 关于
            item(key = "group_about") {
                SettingsSegmentedGroup(
                    title = stringResource(R.string.settings_group_about),
                ) {
                    SettingsStaticSegmentRow(
                        title = stringResource(R.string.settings_version),
                        supportingText = stringResource(
                            R.string.settings_version_value,
                            uiState.versionName,
                        ),
                        index = 0,
                        count = 2,
                    )
                    SettingsActionSegmentRow(
                        title = stringResource(R.string.settings_open_source_licenses),
                        supportingText = stringResource(R.string.settings_open_source_licenses_subtitle),
                        index = 1,
                        count = 2,
                        onClick = callbacks.onOpenLicenses,
                    )
                }
            }
        }
    }

    SettingsDialogsHost(
        uiState = uiState,
        formattedCacheSize = formattedCacheSize,
        callbacks = callbacks,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsSegmentedGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(horizontal = 8.dp)
                .semantics { heading() },
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsActionSegmentRow(
    title: String,
    supportingText: String,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    SegmentedListItem(
        onClick = onClick,
        enabled = enabled,
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        supportingContent = {
            SettingsRowSupportingText(text = supportingText, enabled = enabled)
        },
    ) {
        SettingsRowTitle(text = title, enabled = enabled)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsStaticSegmentRow(
    title: String,
    supportingText: String,
    index: Int,
    count: Int,
) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        supportingContent = {
            SettingsRowSupportingText(text = supportingText, enabled = true)
        },
    ) {
        SettingsRowTitle(text = title, enabled = true)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsSwitchSegmentRow(
    title: String,
    supportingText: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    index: Int,
    count: Int,
    enabled: Boolean = true,
) {
    SegmentedListItem(
        onClick = { onCheckedChange(!checked) },
        enabled = enabled,
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        },
        supportingContent = {
            SettingsRowSupportingText(text = supportingText, enabled = enabled)
        },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
            )
        },
    ) {
        SettingsRowTitle(text = title, enabled = enabled)
    }
}

@Composable
private fun SettingsRowTitle(
    text: String,
    enabled: Boolean,
) {
    val color = MaterialTheme.colorScheme.onSurface
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = if (enabled) color else color.copy(alpha = 0.5f),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SettingsRowSupportingText(
    text: String,
    enabled: Boolean,
) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (enabled) color else color.copy(alpha = 0.6f),
    )
}

@Composable
private fun SettingsDialogsHost(
    uiState: SettingsUiState,
    formattedCacheSize: String,
    callbacks: SettingsScreenCallbacks,
) {
    val prefs = uiState.preferences

    when (uiState.activePickerDialog) {
        SettingsPickerDialog.THEME_MODE -> {
            val options = ThemeMode.entries.map { it to themeModeLabel(it) }
            SingleChoiceSettingsDialog(
                title = stringResource(R.string.settings_theme_mode),
                options = options,
                selected = prefs.themeMode,
                onSelect = callbacks.onSelectThemeMode,
                onDismissRequest = callbacks.onDismissPicker,
            )
        }

        SettingsPickerDialog.FONT_SIZE -> {
            val options = UserPreferences.SUPPORTED_FONT_SIZES_SP.map { sizeSp ->
                sizeSp to stringResource(R.string.reader_typography_font_size_value, sizeSp)
            }
            SingleChoiceSettingsDialog(
                title = stringResource(R.string.settings_reader_font_size),
                options = options,
                selected = prefs.readerFontSizeSp,
                onSelect = callbacks.onSelectFontSizeSp,
                onDismissRequest = callbacks.onDismissPicker,
            )
        }

        SettingsPickerDialog.LINE_HEIGHT -> {
            val normalizedCurrent = UserPreferences.normalizeLineHeight(prefs.readerLineHeight)
            val options = UserPreferences.SUPPORTED_LINE_HEIGHTS.map { lh ->
                lh to lineHeightLabel(lh)
            }
            SingleChoiceSettingsDialog(
                title = stringResource(R.string.settings_reader_line_height),
                options = options,
                selected = normalizedCurrent,
                onSelect = callbacks.onSelectLineHeight,
                onDismissRequest = callbacks.onDismissPicker,
            )
        }

        SettingsPickerDialog.FONT_FAMILY -> {
            val options = ReaderFontFamily.entries.map { it to fontFamilyLabel(it) }
            SingleChoiceSettingsDialog(
                title = stringResource(R.string.settings_reader_font_family),
                options = options,
                selected = prefs.readerFontFamily,
                onSelect = callbacks.onSelectFontFamily,
                onDismissRequest = callbacks.onDismissPicker,
            )
        }

        SettingsPickerDialog.OPEN_LINKS_MODE -> {
            val options = listOf(
                true to openLinksModeLabel(true),
                false to openLinksModeLabel(false),
            )
            SingleChoiceSettingsDialog(
                title = stringResource(R.string.settings_open_links_mode),
                options = options,
                selected = prefs.openLinksInCustomTabs,
                onSelect = callbacks.onSelectOpenLinksInCustomTabs,
                onDismissRequest = callbacks.onDismissPicker,
            )
        }

        SettingsPickerDialog.BACKGROUND_SYNC_INTERVAL -> {
            val options = BackgroundSyncInterval.entries.map { it to backgroundSyncIntervalLabel(it) }
            SingleChoiceSettingsDialog(
                title = stringResource(R.string.settings_background_sync_interval),
                options = options,
                selected = prefs.backgroundSyncInterval,
                onSelect = callbacks.onSelectBackgroundSyncInterval,
                onDismissRequest = callbacks.onDismissPicker,
            )
        }

        SettingsPickerDialog.READ_RETENTION_POLICY -> {
            val options = ReadRetentionPolicy.entries.map { it to retentionPolicyLabel(it) }
            SingleChoiceSettingsDialog(
                title = stringResource(R.string.settings_read_retention_policy),
                options = options,
                selected = prefs.readRetentionPolicy,
                onSelect = callbacks.onSelectReadRetentionPolicy,
                onDismissRequest = callbacks.onDismissPicker,
            )
        }

        null -> Unit
    }

    val pendingShorten = uiState.pendingShortenRetentionPolicy
    if (pendingShorten != null) {
        AlertDialog(
            onDismissRequest = callbacks.onDismissShortenRetention,
            title = { Text(text = stringResource(R.string.dialog_shorten_retention_title)) },
            text = {
                Text(
                    text = stringResource(
                        R.string.dialog_shorten_retention_message,
                        retentionPolicyLabel(pendingShorten),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = callbacks.onConfirmShortenRetention) {
                    Text(text = stringResource(R.string.action_confirm_shorten_retention))
                }
            },
            dismissButton = {
                TextButton(onClick = callbacks.onDismissShortenRetention) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (uiState.showClearImageCacheConfirm) {
        AlertDialog(
            onDismissRequest = callbacks.onDismissClearImageCache,
            title = { Text(text = stringResource(R.string.dialog_clear_image_cache_title)) },
            text = {
                Text(
                    text = stringResource(
                        R.string.dialog_clear_image_cache_message,
                        formattedCacheSize,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = callbacks.onConfirmClearImageCache) {
                    Text(text = stringResource(R.string.action_confirm_clear_cache))
                }
            },
            dismissButton = {
                TextButton(onClick = callbacks.onDismissClearImageCache) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (uiState.showLicensesDialog) {
        AlertDialog(
            onDismissRequest = callbacks.onDismissLicenses,
            title = { Text(text = stringResource(R.string.dialog_open_source_licenses_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = stringResource(R.string.settings_licenses_body),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = callbacks.onDismissLicenses) {
                    Text(text = stringResource(R.string.reader_action_close))
                }
            },
        )
    }
}

@Composable
private fun <T> SingleChoiceSettingsDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismissRequest: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(text = title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .selectableGroup(),
            ) {
                options.forEach { (value, label) ->
                    val isSelected = value == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = { onSelect(value) },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun themeModeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> stringResource(R.string.theme_option_system)
    ThemeMode.LIGHT -> stringResource(R.string.theme_option_light)
    ThemeMode.DARK -> stringResource(R.string.theme_option_dark)
}

@Composable
private fun lineHeightLabel(lineHeight: Float): String {
    val normalized = UserPreferences.normalizeLineHeight(lineHeight)
    val nameRes = when (normalized) {
        1.5f -> R.string.reader_typography_line_height_compact
        1.9f -> R.string.reader_typography_line_height_relaxed
        else -> R.string.reader_typography_line_height_standard
    }
    return stringResource(
        R.string.settings_reader_line_height_option,
        stringResource(nameRes),
        normalized,
    )
}

@Composable
private fun fontFamilyLabel(fontFamily: ReaderFontFamily): String = when (fontFamily) {
    ReaderFontFamily.SANS -> stringResource(R.string.reader_typography_font_sans)
    ReaderFontFamily.SERIF -> stringResource(R.string.reader_typography_font_serif)
}

@Composable
private fun openLinksModeLabel(useCustomTabs: Boolean): String = stringResource(
    if (useCustomTabs) {
        R.string.settings_open_links_custom_tabs
    } else {
        R.string.settings_open_links_external_browser
    },
)

@Composable
private fun backgroundSyncIntervalLabel(interval: BackgroundSyncInterval): String = stringResource(
    when (interval) {
        BackgroundSyncInterval.OFF -> R.string.settings_sync_interval_off
        BackgroundSyncInterval.MINUTES_30 -> R.string.settings_sync_interval_30m
        BackgroundSyncInterval.HOURS_1 -> R.string.settings_sync_interval_1h
        BackgroundSyncInterval.HOURS_4 -> R.string.settings_sync_interval_4h
        BackgroundSyncInterval.HOURS_12 -> R.string.settings_sync_interval_12h
        BackgroundSyncInterval.HOURS_24 -> R.string.settings_sync_interval_24h
    },
)

@Composable
private fun retentionPolicyLabel(policy: ReadRetentionPolicy): String = stringResource(
    when (policy) {
        ReadRetentionPolicy.DAYS_7 -> R.string.settings_retention_7_days
        ReadRetentionPolicy.DAYS_30 -> R.string.settings_retention_30_days
        ReadRetentionPolicy.DAYS_90 -> R.string.settings_retention_90_days
        ReadRetentionPolicy.NEVER -> R.string.settings_retention_never
    },
)

@Composable
private fun formatSettingsSnackbarMessage(message: SettingsSnackbarMessage): String = when (message) {
    is SettingsSnackbarMessage.ImageCacheCleared ->
        stringResource(R.string.snackbar_image_cache_cleared)

    is SettingsSnackbarMessage.ImageCacheClearFailed ->
        stringResource(R.string.snackbar_image_cache_clear_failed)

    is SettingsSnackbarMessage.RetentionCleanupCompleted -> if (message.purgedCount > 0) {
        stringResource(R.string.snackbar_retention_cleanup_purged, message.purgedCount)
    } else {
        stringResource(R.string.snackbar_retention_cleanup_none)
    }

    is SettingsSnackbarMessage.OpmlExported ->
        stringResource(R.string.snackbar_opml_exported, message.feedCount)

    is SettingsSnackbarMessage.OpmlExportFailed -> when (message.code) {
        OpmlExportErrorCode.NO_ACTIVE_FEEDS -> stringResource(R.string.snackbar_opml_export_no_feeds)
        OpmlExportErrorCode.WRITE_FAILED -> stringResource(R.string.snackbar_opml_export_failed)
    }
}

@LoomfeedScreenPreviews
@Composable
private fun SettingsScreenPreview() {
    LoomfeedTheme(useDynamicColor = false) {
        SettingsScreen(
            uiState = SettingsUiState(
                activeFeedCount = 3,
                imageCacheSizeBytes = 14_500_000L,
                supportsDynamicColor = true,
                versionName = "1.0.0",
            ),
            nowEpochMillis = 1_767_000_000_000L,
            callbacks = SettingsScreenCallbacks(),
        )
    }
}
