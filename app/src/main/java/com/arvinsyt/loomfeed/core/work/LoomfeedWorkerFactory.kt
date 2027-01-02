package com.arvinsyt.loomfeed.core.work

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import com.arvinsyt.loomfeed.core.data.BackgroundSyncRunner

class LoomfeedWorkerFactory(
    private val backgroundSyncRunnerProvider: () -> BackgroundSyncRunner,
) : WorkerFactory() {

    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? = when (workerClassName) {
        SyncWorker::class.java.name -> SyncWorker(
            appContext = appContext,
            workerParams = workerParameters,
            backgroundSyncRunner = backgroundSyncRunnerProvider(),
        )

        else -> null
    }
}
