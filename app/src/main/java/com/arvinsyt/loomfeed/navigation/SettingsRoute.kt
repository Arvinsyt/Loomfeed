package com.arvinsyt.loomfeed.navigation

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arvinsyt.loomfeed.BuildConfig
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.di.loomfeedViewModelFactory
import com.arvinsyt.loomfeed.feature.settings.SettingsScreen
import com.arvinsyt.loomfeed.feature.settings.SettingsScreenCallbacks
import com.arvinsyt.loomfeed.feature.settings.SettingsViewModel

@Composable
internal fun SettingsRoute(
    clock: Clock,
    onNavigateBack: () -> Unit,
) {
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = loomfeedViewModelFactory { container ->
            SettingsViewModel(
                userPreferencesRepository = container.userPreferencesRepository,
                feedRepository = container.feedRepository,
                imageCacheManager = container.imageCacheManager,
                supportsDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                versionName = BuildConfig.VERSION_NAME,
            )
        },
    )
    val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val nowEpochMillis = remember(uiState.preferences.lastGlobalSyncAtEpochMillis) {
        clock.now().toEpochMilli()
    }

    LaunchedEffect(Unit) {
        settingsViewModel.refreshImageCacheSize()
    }

    val callbacks = remember(settingsViewModel, onNavigateBack) {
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
            onImportOpmlClick = settingsViewModel::onImportOpmlClick,
            onExportOpmlClick = settingsViewModel::onExportOpmlClick,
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
