package com.ptachlasp.praxis.companion

import android.content.Context
import android.os.Build
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Every 15 minutes: reads the reminders note, so changes reach the alarms, and runs the lists (0.3.0). */
class SyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        Sync.run(applicationContext)
        Lists.run(applicationContext)
        return Result.success()
    }

    companion object {
        /**
         * 0.1.2: after a list's query changes, the note is read again every minute for up to 15
         * minutes, until the list has its new results. Since 0.3.0 only if this phone couldn't run it.
         */
        fun followUp(context: Context, left: Int = 15, policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) {
            val req = OneTimeWorkRequestBuilder<FollowUpWorker>()
                .setInitialDelay(1, TimeUnit.MINUTES)
                .setInputData(Data.Builder().putInt("left", left).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("praxis-list-follow-up", policy, req)
        }

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("praxis-sync", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}

/** Runs the lists now (0.3.0): after a change made in the app, or from a widget's refresh button. */
class ListsWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        Sync.run(applicationContext)
        Lists.run(applicationContext)
        if (ListWidget.anyPending(applicationContext)) SyncWorker.followUp(applicationContext)
        return Result.success()
    }

    companion object {
        fun now(context: Context) {
            if (Store(context).widgets.length() == 0) return
            val req = OneTimeWorkRequestBuilder<ListsWorker>()
            // Straight away where Android allows it (from 12 without showing a notification).
            if (Build.VERSION.SDK_INT >= 31) req.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            // One that's running may have started before the change: run again after it.
            WorkManager.getInstance(context).enqueueUniqueWork("praxis-lists", ExistingWorkPolicy.APPEND_OR_REPLACE, req.build())
        }
    }
}

/** One look at the note while a list waits for its new results (see SyncWorker.followUp). */
class FollowUpWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        Sync.run(applicationContext)
        val left = inputData.getInt("left", 0) - 1
        if (left > 0 && ListWidget.anyPending(applicationContext)) SyncWorker.followUp(applicationContext, left, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }
}
