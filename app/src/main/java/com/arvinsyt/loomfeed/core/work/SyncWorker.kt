package com.arvinsyt.loomfeed.core.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.arvinsyt.loomfeed.core.data.BackgroundSyncRunner
import kotlinx.coroutines.CancellationException

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
    private val backgroundSyncRunner: BackgroundSyncRunner,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = try {
        backgroundSyncRunner.runBackgroundSyncCycle()
        Result.success()
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Exception) {
        // Periodic background Sync is completely silent and always settles with Result.success();
        // per-feed failure tracking and backoff live inside SyncCoordinator.
        Result.success()
    }
}
