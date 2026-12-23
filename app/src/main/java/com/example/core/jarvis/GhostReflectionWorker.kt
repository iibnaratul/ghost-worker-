package com.example.core.jarvis

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.GhostWorkerApplication
import java.util.concurrent.TimeUnit

/**
 * Nightly / periodic reflection worker (WorkManager).
 * Honest Android limits: runs opportunistically when charging & device idle preferred;
 * never claims exact real-time execution. Battery impact is minimal (reads Room only;
 * does NOT wake up the LLM).
 */
class GhostReflectionWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? GhostWorkerApplication ?: return Result.failure()
        return runCatching {
            app.container.repository.runReflectionCycle(triggerSource = "WORKMANAGER")
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "ghost_jarvis_reflection"

        fun schedule(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiresCharging(true)
                .setRequiresBatteryNotLow(true)
                .build()
            val req = PeriodicWorkRequestBuilder<GhostReflectionWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}
