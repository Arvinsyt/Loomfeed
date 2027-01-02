package com.arvinsyt.loomfeed.core.work

import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.arvinsyt.loomfeed.core.data.BackgroundSyncScheduler
import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval
import java.util.concurrent.TimeUnit

class WorkManagerSyncScheduler(
    private val workManager: WorkManager,
) : BackgroundSyncScheduler {

    override fun ensurePeriodicSyncScheduled(
        interval: BackgroundSyncInterval,
        wifiOnly: Boolean,
    ) {
        enqueuePeriodicSync(
            policy = ExistingPeriodicWorkPolicy.KEEP,
            interval = interval,
            wifiOnly = wifiOnly,
        )
    }

    override fun updatePeriodicSyncSchedule(
        interval: BackgroundSyncInterval,
        wifiOnly: Boolean,
    ) {
        enqueuePeriodicSync(
            policy = ExistingPeriodicWorkPolicy.UPDATE,
            interval = interval,
            wifiOnly = wifiOnly,
        )
    }

    override fun cancelPeriodicSync() {
        workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
    }

    private fun enqueuePeriodicSync(
        policy: ExistingPeriodicWorkPolicy,
        interval: BackgroundSyncInterval,
        wifiOnly: Boolean,
    ) {
        val intervalMinutes = interval.intervalMinutes ?: run {
            cancelPeriodicSync()
            return
        }
        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            policy,
            buildPeriodicRequest(intervalMinutes = intervalMinutes, wifiOnly = wifiOnly),
        )
    }

    private fun buildPeriodicRequest(
        intervalMinutes: Long,
        wifiOnly: Boolean,
    ): PeriodicWorkRequest {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED,
            )
            .setRequiresBatteryNotLow(true)
            .setRequiresStorageNotLow(true)
            .build()

        return PeriodicWorkRequestBuilder<SyncWorker>(intervalMinutes, TimeUnit.MINUTES)
            .setInitialDelay(intervalMinutes, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .addTag(WORK_TAG)
            .build()
    }

    companion object {
        const val UNIQUE_WORK_NAME: String = "loomfeed_periodic_sync"
        private const val WORK_TAG: String = "loomfeed_periodic_sync"
    }
}
