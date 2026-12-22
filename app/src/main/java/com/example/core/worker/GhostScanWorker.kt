package com.example.core.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.GhostWorkerApplication
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker for deferred folder watching, interrupted scan recovery,
 * and automatic deterministic workflow execution.
 *
 * Honest Android limitation: Android Doze / App Standby prevents guaranteed
 * real-time background polling for SAF document trees; WorkManager enforces
 * a 15-minute minimum periodic interval.
 */
class GhostScanWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val app = applicationContext as? GhostWorkerApplication ?: return Result.failure()
            val repo = app.container.repository
            repo.recoverInterruptedScans()
            val notificationsEnabled = runCatching {
                repo.preferences.prefsFlow.first().notificationsEnabled
            }.getOrDefault(true)
            if (notificationsEnabled) {
                GhostNotifier.post(
                    context = applicationContext,
                    id = SCAN_NOTIFICATION_ID,
                    title = "GHOST//WORKER · Background Scan",
                    message = "Scanning authorized storage roots incrementally..."
                )
            }
            repo.scanAllFolders(triggerLabel = "WATCHER_WORKMANAGER")
            if (notificationsEnabled) {
                val msg = repo.activeScanMessage.value ?: "Background scan complete."
                GhostNotifier.post(
                    context = applicationContext,
                    id = SCAN_NOTIFICATION_ID,
                    title = "GHOST//WORKER · Scan Complete",
                    message = msg
                )
            }
            Result.success()
        } catch (_: Exception) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val PERIODIC_WORK = "ghost_periodic_folder_scan"
        private const val ONETIME_WORK = "ghost_onetime_folder_scan"
        private const val SCAN_NOTIFICATION_ID = 4401

        fun schedulePeriodic(context: Context, intervalMinutes: Int) {
            val minutes = intervalMinutes.coerceAtLeast(15).toLong()
            val req = PeriodicWorkRequestBuilder<GhostScanWorker>(minutes, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                req,
            )
        }

        fun cancelPeriodic(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
        }

        fun enqueueImmediateScan(context: Context) {
            val req = OneTimeWorkRequestBuilder<GhostScanWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONETIME_WORK,
                ExistingWorkPolicy.REPLACE,
                req,
            )
        }
    }
}
