package com.project.knotbook.utils

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Singleton
class ProjectSyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context
) {

    fun scheduleSync() {

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        //Now when the worker returns:
        //return Result.retry()
        //
        //WorkManager schedules another attempt.
        //
        //For example, the initial delay is 30 seconds and the delay grows on subsequent retries.
        // The actual execution time is controlled by Android not guaranteed to happen at the exact second.
        val syncRequest =
            OneTimeWorkRequestBuilder<ProjectSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(
                    androidx.work.BackoffPolicy.EXPONENTIAL,
                    30,
                    java.util.concurrent.TimeUnit.SECONDS
                )
                .build()
//We don't want five independent workers trying to synchronize the same queue.
// We schedule one unique job that processes all pending projects.
//If that job is already enqueued or running, KEEP prevents another copy from being schedule
        WorkManager.getInstance(context).enqueueUniqueWork(
            "project_sync",
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            syncRequest
        )
    }

    fun observeSyncWork(): Flow<List<WorkInfo>> {
        return WorkManager.getInstance(context)
            .getWorkInfosForUniqueWorkFlow("project_sync")
    }

}