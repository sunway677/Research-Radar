package com.researchradar.app.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.researchradar.app.RadarApp
import java.util.concurrent.TimeUnit

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = (applicationContext as RadarApp).repository
        if (!repo.settings.hasAccount) return Result.success()
        repo.sync()
        // Failures are recorded in the sync log; the next period tries again.
        return Result.success()
    }

    companion object {
        private const val NAME = "periodic_sync"

        /**
         * Turns background sync on or off. When on it runs twice a day, on Wi-Fi only unless the
         * user allows mobile data; when off any scheduled run is cancelled.
         */
        fun schedule(context: Context, enabled: Boolean, wifiOnly: Boolean) {
            if (!enabled) {
                WorkManager.getInstance(context).cancelUniqueWork(NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<SyncWorker>(12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
