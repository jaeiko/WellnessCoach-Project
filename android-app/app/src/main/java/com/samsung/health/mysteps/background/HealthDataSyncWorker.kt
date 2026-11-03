package com.samsung.health.mysteps.background

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** Retained so already scheduled jobs terminate safely after upgrading. */
@HiltWorker
class HealthDataSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {
    companion object { const val WORK_NAME = "HealthDataSyncWorker" }
    override suspend fun doWork(): Result = Result.success()
}
