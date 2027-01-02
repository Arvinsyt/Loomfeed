package com.arvinsyt.loomfeed.navigation

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arvinsyt.loomfeed.BuildConfig
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.di.loomfeedViewModelFactory
import com.arvinsyt.loomfeed.feature.settings.SettingsScreen
import com.arvinsyt.loomfeed.feature.settings.SettingsScreenCallbacks
import com.arvinsyt.loomfeed.feature.settings.SettingsViewModel
import kotlinx.coroutines.delay

@Composable
internal fun SettingsRoute(
    clock: Clock,
    onNavigateBack: () -> Unit,
) {
    val context = LocalContext.current
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = loomfeedViewModelFactory { container ->
            SettingsViewModel(
                userPreferencesRepository = container.userPreferencesRepository,
                feedRepository = container.feedRepository,
                imageCacheManager = container.imageCacheManager,
                opmlTransferCoordinator = container.opmlTransferCoordinator,
                supportsDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                versionName = BuildConfig.VERSION_NAME,
            )
        },
    )
    val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    var nowEpochMillis by remember { mutableLongStateOf(clock.now().toEpochMilli()) }

    val importOpmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val resolver = context.contentResolver
            settingsViewModel.importOpml { resolver.openInputStream(uri) }
        }
    }

    val exportOpmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(OPML_EXPORT_MIME_TYPE),
    ) { uri ->
        if (uri != null) {
            val resolver = context.contentResolver
            settingsViewModel.exportOpml {
                runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
                    ?: resolver.openOutputStream(uri)
            }
        }
    }

    LaunchedEffect(uiState.preferences.lastGlobalSyncAtEpochMillis) {
        nowEpochMillis = clock.now().toEpochMilli()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                nowEpochMillis = clock.now().toEpochMilli()
                delay(RELATIVE_TIME_REFRESH_INTERVAL_MILLIS)
            }
        }
    }

    LaunchedEffect(Unit) {
        settingsViewModel.refreshImageCacheSize()
    }

    val callbacks = remember(settingsViewModel, onNavigateBack, importOpmlLauncher, exportOpmlLauncher) {
        SettingsScreenCallbacks(
            onNavigateBack = onNavigateBack,
            onOpenPicker = settingsViewModel::openPicker,
            onDismissPicker = settingsViewModel::dismissPicker,
            onSelectThemeMode = settingsViewModel::setThemeMode,
            onToggleAmoledBlack = settingsViewModel::setUseAmoledBlack,
            onToggleDynamicColor = settingsViewModel::setUseDynamicColor,
            onSelectFontSizeSp = settingsViewModel::setReaderFontSizeSp,
            onSelectLineHeight = settingsViewModel::setReaderLineHeight,
            onSelectFontFamily = settingsViewModel::setReaderFontFamily,
            onSelectOpenLinksInCustomTabs = settingsViewModel::setOpenLinksInCustomTabs,
            onSelectBackgroundSyncInterval = settingsViewModel::setBackgroundSyncInterval,
            onToggleSyncWifiOnly = settingsViewModel::setSyncWifiOnly,
            onToggleLoadImagesWifiOnly = settingsViewModel::setLoadImagesWifiOnly,
            onSelectReadRetentionPolicy = settingsViewModel::selectReadRetentionPolicy,
            onConfirmShortenRetention = settingsViewModel::confirmShortenRetentionPolicy,
            onDismissShortenRetention = settingsViewModel::dismissShortenRetentionDialog,
            onRequestClearImageCache = settingsViewModel::requestClearImageCache,
            onConfirmClearImageCache = settingsViewModel::confirmClearImageCache,
            onDismissClearImageCache = settingsViewModel::dismissClearImageCacheDialog,
            onImportOpmlClick = { importOpmlLauncher.launch(arrayOf("*/*")) },
            onExportOpmlClick = {
                if (settingsViewModel.uiState.value.canExportOpml) {
                    exportOpmlLauncher.launch(settingsViewModel.suggestedOpmlExportFileName())
                }
            },
            onOpenLicenses = settingsViewModel::openLicensesDialog,
            onDismissLicenses = settingsViewModel::dismissLicensesDialog,
            onMessageShown = settingsViewModel::onMessageShown,
        )
    }

    SettingsScreen(
        uiState = uiState,
        nowEpochMillis = nowEpochMillis,
        callbacks = callbacks,
    )
}

private const val RELATIVE_TIME_REFRESH_INTERVAL_MILLIS: Long = 60_000L
private const val OPML_EXPORT_MIME_TYPE: String = "text/x-opml"
