package com.arvinsyt.loomfeed.core.work

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import com.arvinsyt.loomfeed.di.AppContainer

class LoomfeedWorkerFactory(
    private val appContainerProvider: () -> AppContainer,
) : WorkerFactory() {

    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? = null
}
