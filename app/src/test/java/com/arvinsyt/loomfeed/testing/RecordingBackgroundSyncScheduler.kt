package com.arvinsyt.loomfeed.testing

import com.arvinsyt.loomfeed.core.data.BackgroundSyncScheduler
import com.arvinsyt.loomfeed.core.model.BackgroundSyncInterval

sealed interface RecordedScheduleAction {
    data class Keep(
        val interval: BackgroundSyncInterval,
        val wifiOnly: Boolean,
    ) : RecordedScheduleAction

    data class Update(
        val interval: BackgroundSyncInterval,
        val wifiOnly: Boolean,
    ) : RecordedScheduleAction

    data object Cancel : RecordedScheduleAction
}

class RecordingBackgroundSyncScheduler : BackgroundSyncScheduler {
    private val _actions = mutableListOf<RecordedScheduleAction>()
    val actions: List<RecordedScheduleAction>
        get() = _actions.toList()

    override fun ensurePeriodicSyncScheduled(
        interval: BackgroundSyncInterval,
        wifiOnly: Boolean,
    ) {
        _actions += RecordedScheduleAction.Keep(interval = interval, wifiOnly = wifiOnly)
    }

    override fun updatePeriodicSyncSchedule(
        interval: BackgroundSyncInterval,
        wifiOnly: Boolean,
    ) {
        _actions += RecordedScheduleAction.Update(interval = interval, wifiOnly = wifiOnly)
    }

    override fun cancelPeriodicSync() {
        _actions += RecordedScheduleAction.Cancel
    }

    fun clear() {
        _actions.clear()
    }
}
