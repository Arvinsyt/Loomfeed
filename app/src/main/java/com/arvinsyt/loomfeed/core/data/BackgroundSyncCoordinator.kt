package com.arvinsyt.loomfeed.core.data

import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval
import com.arvinsyt.loomfeed.core.model.Clock
import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.core.model.SyncBatchResult
import com.arvinsyt.loomfeed.core.network.NetworkMonitor
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface BackgroundSyncCycleResult {
    data object SkippedDisabled : BackgroundSyncCycleResult

    data object SkippedNoActiveFeeds : BackgroundSyncCycleResult

    data class SkippedRecentGlobalSync(
        val cleanupPurgedCount: Int?,
    ) : BackgroundSyncCycleResult

    data class SkippedMeteredNetwork(
        val cleanupPurgedCount: Int?,
    ) : BackgroundSyncCycleResult

    data class Executed(
        val batchResult: SyncBatchResult,
        val cleanupPurgedCount: Int?,
    ) : BackgroundSyncCycleResult
}

interface BackgroundSyncRunner {
    suspend fun runBackgroundSyncCycle(): BackgroundSyncCycleResult
}

class BackgroundSyncCoordinator(
    private val feedRepository: FeedRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val networkMonitor: NetworkMonitor,
    private val scheduler: BackgroundSyncScheduler,
    private val clock: Clock,
) : BackgroundSyncRunner {

    private val scheduleMutex = Mutex()
    private val cleanupMutex = Mutex()

    suspend fun onSubscriptionsChanged() {
        scheduleMutex.withLock {
            val hasActiveFeeds = feedRepository.observeActiveFeedCount().first() > 0
            val prefs = userPreferencesRepository.preferences.first()
            if (!hasActiveFeeds || prefs.backgroundSyncInterval == BackgroundSyncInterval.OFF) {
                scheduler.cancelPeriodicSync()
            } else {
                scheduler.ensurePeriodicSyncScheduled(
                    interval = prefs.backgroundSyncInterval,
                    wifiOnly = prefs.syncWifiOnly,
                )
            }
        }
    }

    suspend fun onSyncSettingsChanged() {
        scheduleMutex.withLock {
            val hasActiveFeeds = feedRepository.observeActiveFeedCount().first() > 0
            val prefs = userPreferencesRepository.preferences.first()
            if (!hasActiveFeeds || prefs.backgroundSyncInterval == BackgroundSyncInterval.OFF) {
                scheduler.cancelPeriodicSync()
            } else {
                scheduler.updatePeriodicSyncSchedule(
                    interval = prefs.backgroundSyncInterval,
                    wifiOnly = prefs.syncWifiOnly,
                )
            }
        }
    }

    suspend fun onAppStartupIdle(): Int? {
        val prefs = scheduleMutex.withLock {
            val hasActiveFeeds = feedRepository.observeActiveFeedCount().first() > 0
            val currentPrefs = userPreferencesRepository.preferences.first()
            if (!hasActiveFeeds || currentPrefs.backgroundSyncInterval == BackgroundSyncInterval.OFF) {
                scheduler.cancelPeriodicSync()
            } else {
                scheduler.ensurePeriodicSyncScheduled(
                    interval = currentPrefs.backgroundSyncInterval,
                    wifiOnly = currentPrefs.syncWifiOnly,
                )
            }
            currentPrefs
        }
        return if (prefs.backgroundSyncInterval == BackgroundSyncInterval.OFF) {
            runThrottledRetentionCleanupIfDue()
        } else {
            null
        }
    }

    suspend fun onManualGlobalSyncFinished(result: SyncBatchResult): Int? {
        if (result !is SyncBatchResult.Completed) return null
        val prefs = userPreferencesRepository.preferences.first()
        return if (prefs.backgroundSyncInterval == BackgroundSyncInterval.OFF) {
            runThrottledRetentionCleanupIfDue()
        } else {
            null
        }
    }

    override suspend fun runBackgroundSyncCycle(): BackgroundSyncCycleResult {
        val prefs = userPreferencesRepository.preferences.first()
        if (prefs.backgroundSyncInterval == BackgroundSyncInterval.OFF) {
            scheduleMutex.withLock { scheduler.cancelPeriodicSync() }
            return BackgroundSyncCycleResult.SkippedDisabled
        }

        val hasActiveFeeds = feedRepository.observeActiveFeedCount().first() > 0
        if (!hasActiveFeeds) {
            scheduleMutex.withLock { scheduler.cancelPeriodicSync() }
            return BackgroundSyncCycleResult.SkippedNoActiveFeeds
        }

        val nowMs = clock.now().toEpochMilli()
        val lastGlobalSyncMs = prefs.lastGlobalSyncAtEpochMillis
        val recentlySynced = lastGlobalSyncMs != null &&
            (nowMs - lastGlobalSyncMs) in 0L until BACKGROUND_SYNC_DEDUP_WINDOW_MILLIS
        if (recentlySynced) {
            val purged = runThrottledRetentionCleanupIfDue()
            return BackgroundSyncCycleResult.SkippedRecentGlobalSync(cleanupPurgedCount = purged)
        }

        if (prefs.syncWifiOnly && networkMonitor.currentStatus() == NetworkStatus.METERED) {
            val purged = runThrottledRetentionCleanupIfDue()
            return BackgroundSyncCycleResult.SkippedMeteredNetwork(cleanupPurgedCount = purged)
        }

        val batchResult = feedRepository.syncAllFeeds()
        val purged = runThrottledRetentionCleanupIfDue()
        return BackgroundSyncCycleResult.Executed(
            batchResult = batchResult,
            cleanupPurgedCount = purged,
        )
    }

    private suspend fun runThrottledRetentionCleanupIfDue(): Int? = cleanupMutex.withLock {
        val prefs = userPreferencesRepository.preferences.first()
        val nowMs = clock.now().toEpochMilli()
        val lastCleanupMs = prefs.lastCleanupAtEpochMillis
        val isDue = lastCleanupMs == null ||
            (nowMs - lastCleanupMs) < 0L ||
            (nowMs - lastCleanupMs) >= RETENTION_CLEANUP_THROTTLE_MILLIS
        if (!isDue) return@withLock null

        withContext(NonCancellable) {
            val purgedCount = feedRepository.runReadArticleRetentionCleanup(prefs.readRetentionPolicy)
            userPreferencesRepository.recordCleanupNow()
            purgedCount
        }
    }

    companion object {
        const val BACKGROUND_SYNC_DEDUP_WINDOW_MILLIS: Long = 5L * 60L * 1_000L
        const val RETENTION_CLEANUP_THROTTLE_MILLIS: Long = 24L * 60L * 60L * 1_000L
    }
}
