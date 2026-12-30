package com.carlosivars.financias.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.carlosivars.financias.data.SecurePreferencesManager
import java.util.concurrent.TimeUnit

/** Sincronización automática cada hora, aunque la app esté cerrada. */
class HourlySyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val prefs = SecurePreferencesManager(applicationContext)
        if (!prefs.isCloudSyncEnabled || !prefs.isCloudConfigured) return Result.success()
        val result = SyncManager(applicationContext).performFullSync()
        // Con la sesión caducada no sirve de nada reintentar: hace falta la contraseña.
        return if (result.success || result.isSessionExpired) Result.success() else Result.retry()
    }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<HourlySyncWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "financias-hourly-sync", ExistingPeriodicWorkPolicy.UPDATE, request
            )
        }
    }
}
