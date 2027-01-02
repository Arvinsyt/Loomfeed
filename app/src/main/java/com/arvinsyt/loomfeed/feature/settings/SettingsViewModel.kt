package com.arvinsyt.loomfeed.feature.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arvinsyt.loomfeed.core.data.FeedRepository
import com.arvinsyt.loomfeed.core.data.OpmlTransferCoordinator
import com.arvinsyt.loomfeed.core.data.UserPreferencesRepository
import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval
import com.arvinsyt.loomfeed.core.model.ImageCacheManager
import com.arvinsyt.loomfeed.core.model.OpmlErrorCode
import com.arvinsyt.loomfeed.core.model.OpmlExportResult
import com.arvinsyt.loomfeed.core.model.ReadRetentionPolicy
import com.arvinsyt.loomfeed.core.model.ReaderFontFamily
import com.arvinsyt.loomfeed.core.model.ThemeMode
import com.arvinsyt.loomfeed.core.model.UserPreferences
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SettingsPickerDialog {
    THEME_MODE,
    FONT_SIZE,
    LINE_HEIGHT,
    FONT_FAMILY,
    OPEN_LINKS_MODE,
    BACKGROUND_SYNC_INTERVAL,
    READ_RETENTION_POLICY,
}

@Immutable
sealed interface SettingsSnackbarMessage {
    val id: Long

    @Immutable
    data class ImageCacheCleared(override val id: Long) : SettingsSnackbarMessage

    @Immutable
    data class ImageCacheClearFailed(override val id: Long) : SettingsSnackbarMessage

    @Immutable
    data class RetentionCleanupCompleted(
        override val id: Long,
        val purgedCount: Int,
    ) : SettingsSnackbarMessage

    @Immutable
    data class OpmlExported(
        override val id: Long,
        val feedCount: Int,
    ) : SettingsSnackbarMessage

    @Immutable
    data class OpmlExportFailed(
        override val id: Long,
        val code: OpmlErrorCode,
    ) : SettingsSnackbarMessage
}

@Immutable
data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val activeFeedCount: Int = 0,
    val imageCacheSizeBytes: Long = 0L,
    val isClearingImageCache: Boolean = false,
    val isRunningRetentionCleanup: Boolean = false,
    val isExportingOpml: Boolean = false,
    val supportsDynamicColor: Boolean = true,
    val versionName: String = "",
    val activePickerDialog: SettingsPickerDialog? = null,
    val pendingShortenRetentionPolicy: ReadRetentionPolicy? = null,
    val showClearImageCacheConfirm: Boolean = false,
    val showLicensesDialog: Boolean = false,
    val pendingMessage: SettingsSnackbarMessage? = null,
) {
    val isSyncWifiOnlyEnabled: Boolean
        get() = preferences.backgroundSyncInterval != BackgroundSyncInterval.OFF

    val canExportOpml: Boolean
        get() = activeFeedCount > 0 && !isExportingOpml
}

private data class LocalSettingsState(
    val imageCacheSizeBytes: Long = 0L,
    val isClearingImageCache: Boolean = false,
    val isRunningRetentionCleanup: Boolean = false,
    val isExportingOpml: Boolean = false,
    val activePickerDialog: SettingsPickerDialog? = null,
    val pendingShortenRetentionPolicy: ReadRetentionPolicy? = null,
    val showClearImageCacheConfirm: Boolean = false,
    val showLicensesDialog: Boolean = false,
    val pendingMessage: SettingsSnackbarMessage? = null,
)

private fun isRetentionPolicyShorter(
    current: ReadRetentionPolicy,
    target: ReadRetentionPolicy,
): Boolean {
    val currentDays = current.retentionDays ?: Int.MAX_VALUE
    val targetDays = target.retentionDays ?: Int.MAX_VALUE
    return targetDays < currentDays
}

class SettingsViewModel(
    private val userPreferencesRepository: UserPreferencesRepository,
    private val feedRepository: FeedRepository,
    private val imageCacheManager: ImageCacheManager,
    private val opmlTransferCoordinator: OpmlTransferCoordinator,
    private val supportsDynamicColor: Boolean,
    private val versionName: String,
) : ViewModel() {

    private var nextMessageId = 0L
    private val localState = MutableStateFlow(LocalSettingsState())

    val uiState: StateFlow<SettingsUiState> = combine(
        userPreferencesRepository.preferences,
        feedRepository.observeActiveFeedCount(),
        localState,
    ) { preferences, activeFeedCount, local ->
        SettingsUiState(
            preferences = preferences,
            activeFeedCount = activeFeedCount,
            imageCacheSizeBytes = local.imageCacheSizeBytes,
            isClearingImageCache = local.isClearingImageCache,
            isRunningRetentionCleanup = local.isRunningRetentionCleanup,
            isExportingOpml = local.isExportingOpml,
            supportsDynamicColor = supportsDynamicColor,
            versionName = versionName,
            activePickerDialog = local.activePickerDialog,
            pendingShortenRetentionPolicy = local.pendingShortenRetentionPolicy,
            showClearImageCacheConfirm = local.showClearImageCacheConfirm,
            showLicensesDialog = local.showLicensesDialog,
            pendingMessage = local.pendingMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(
            supportsDynamicColor = supportsDynamicColor,
            versionName = versionName,
        ),
    )

    init {
        refreshImageCacheSize()
    }

    fun refreshImageCacheSize() {
        viewModelScope.launch {
            val sizeBytes = imageCacheManager.getArticleImageCacheSizeBytes().coerceAtLeast(0L)
            localState.update { it.copy(imageCacheSizeBytes = sizeBytes) }
        }
    }

    fun openPicker(dialog: SettingsPickerDialog) {
        localState.update { it.copy(activePickerDialog = dialog) }
    }

    fun dismissPicker() {
        localState.update { it.copy(activePickerDialog = null) }
    }

    fun setThemeMode(themeMode: ThemeMode) {
        localState.update { it.copy(activePickerDialog = null) }
        viewModelScope.launch {
            userPreferencesRepository.setThemeMode(themeMode)
        }
    }

    fun setUseAmoledBlack(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setUseAmoledBlack(enabled)
        }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setUseDynamicColor(enabled)
        }
    }

    fun setReaderFontSizeSp(fontSizeSp: Int) {
        localState.update { it.copy(activePickerDialog = null) }
        viewModelScope.launch {
            userPreferencesRepository.setReaderFontSizeSp(fontSizeSp)
        }
    }

    fun setReaderLineHeight(lineHeight: Float) {
        localState.update { it.copy(activePickerDialog = null) }
        viewModelScope.launch {
            userPreferencesRepository.setReaderLineHeight(lineHeight)
        }
    }

    fun setReaderFontFamily(fontFamily: ReaderFontFamily) {
        localState.update { it.copy(activePickerDialog = null) }
        viewModelScope.launch {
            userPreferencesRepository.setReaderFontFamily(fontFamily)
        }
    }

    fun setOpenLinksInCustomTabs(enabled: Boolean) {
        localState.update { it.copy(activePickerDialog = null) }
        viewModelScope.launch {
            userPreferencesRepository.setOpenLinksInCustomTabs(enabled)
        }
    }

    fun setBackgroundSyncInterval(interval: BackgroundSyncInterval) {
        localState.update { it.copy(activePickerDialog = null) }
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            userPreferencesRepository.setBackgroundSyncInterval(interval)
        }
    }

    fun setSyncWifiOnly(enabled: Boolean) {
        if (!uiState.value.isSyncWifiOnlyEnabled) return
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            userPreferencesRepository.setSyncWifiOnly(enabled)
        }
    }

    fun setLoadImagesWifiOnly(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setLoadImagesWifiOnly(enabled)
        }
    }

    fun selectReadRetentionPolicy(targetPolicy: ReadRetentionPolicy) {
        val currentPolicy = uiState.value.preferences.readRetentionPolicy
        localState.update { it.copy(activePickerDialog = null) }
        if (targetPolicy == currentPolicy) return

        if (isRetentionPolicyShorter(current = currentPolicy, target = targetPolicy)) {
            localState.update { it.copy(pendingShortenRetentionPolicy = targetPolicy) }
        } else {
            viewModelScope.launch {
                userPreferencesRepository.setReadRetentionPolicy(targetPolicy)
            }
        }
    }

    fun dismissShortenRetentionDialog() {
        localState.update { it.copy(pendingShortenRetentionPolicy = null) }
    }

    fun confirmShortenRetentionPolicy() {
        val targetPolicy = uiState.value.pendingShortenRetentionPolicy ?: return
        if (localState.value.isRunningRetentionCleanup) return
        localState.update {
            it.copy(
                pendingShortenRetentionPolicy = null,
                isRunningRetentionCleanup = true,
            )
        }
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            var purgedCount: Int? = null
            try {
                // Shield policy write + immediate cleanup from Back navigation cancelling viewModelScope.
                purgedCount = withContext(NonCancellable) {
                    userPreferencesRepository.setReadRetentionPolicy(targetPolicy)
                    val purged = feedRepository.runReadArticleRetentionCleanup(targetPolicy)
                    userPreferencesRepository.recordCleanupNow()
                    purged
                }
            } finally {
                val count = purgedCount
                localState.update { current ->
                    current.copy(
                        isRunningRetentionCleanup = false,
                        pendingMessage = if (count != null) {
                            SettingsSnackbarMessage.RetentionCleanupCompleted(
                                id = nextMessageId(),
                                purgedCount = count,
                            )
                        } else {
                            current.pendingMessage
                        },
                    )
                }
            }
        }
    }

    fun requestClearImageCache() {
        if (localState.value.isClearingImageCache) return
        localState.update { it.copy(showClearImageCacheConfirm = true) }
    }

    fun dismissClearImageCacheDialog() {
        localState.update { it.copy(showClearImageCacheConfirm = false) }
    }

    fun confirmClearImageCache() {
        if (localState.value.isClearingImageCache) return
        localState.update {
            it.copy(
                showClearImageCacheConfirm = false,
                isClearingImageCache = true,
            )
        }
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            var cleared = false
            var nextSizeBytes = localState.value.imageCacheSizeBytes
            try {
                val result = withContext(NonCancellable) {
                    val didClear = imageCacheManager.clearArticleImageCache()
                    val remainingBytes = imageCacheManager.getArticleImageCacheSizeBytes().coerceAtLeast(0L)
                    didClear to remainingBytes
                }
                cleared = result.first
                nextSizeBytes = result.second
            } finally {
                localState.update {
                    it.copy(
                        isClearingImageCache = false,
                        imageCacheSizeBytes = nextSizeBytes,
                        pendingMessage = if (cleared) {
                            SettingsSnackbarMessage.ImageCacheCleared(nextMessageId())
                        } else {
                            SettingsSnackbarMessage.ImageCacheClearFailed(nextMessageId())
                        },
                    )
                }
            }
        }
    }

    fun importOpml(openInputStream: () -> InputStream?) {
        opmlTransferCoordinator.startImport(openInputStream)
    }

    fun suggestedOpmlExportFileName(): String =
        opmlTransferCoordinator.suggestedExportFileName()

    fun exportOpml(openOutputStream: () -> OutputStream?) {
        if (!uiState.value.canExportOpml) return
        localState.update { it.copy(isExportingOpml = true) }
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            var exportResult: OpmlExportResult? = null
            try {
                exportResult = withContext(NonCancellable) {
                    opmlTransferCoordinator.exportOpml(openOutputStream)
                }
            } finally {
                val result = exportResult
                localState.update { current ->
                    val nextMessage = when (result) {
                        is OpmlExportResult.Exported -> SettingsSnackbarMessage.OpmlExported(
                            id = nextMessageId(),
                            feedCount = result.feedCount,
                        )
                        is OpmlExportResult.Failure -> SettingsSnackbarMessage.OpmlExportFailed(
                            id = nextMessageId(),
                            code = result.code,
                        )
                        null -> current.pendingMessage
                    }
                    current.copy(
                        isExportingOpml = false,
                        pendingMessage = nextMessage,
                    )
                }
            }
        }
    }

    fun openLicensesDialog() {
        localState.update { it.copy(showLicensesDialog = true) }
    }

    fun dismissLicensesDialog() {
        localState.update { it.copy(showLicensesDialog = false) }
    }

    fun onMessageShown(id: Long) {
        localState.update { current ->
            if (current.pendingMessage?.id == id) {
                current.copy(pendingMessage = null)
            } else {
                current
            }
        }
    }

    private fun nextMessageId(): Long {
        nextMessageId += 1L
        return nextMessageId
    }
}
