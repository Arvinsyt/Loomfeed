package com.arvinsyt.loomfeed.core.data

import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval

interface BackgroundSyncScheduler {
    fun ensurePeriodicSyncScheduled(
        interval: BackgroundSyncInterval,
        wifiOnly: Boolean,
    )

    fun updatePeriodicSyncSchedule(
        interval: BackgroundSyncInterval,
        wifiOnly: Boolean,
    )

    fun cancelPeriodicSync()
}
