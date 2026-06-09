package org.company.offline.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import org.company.offline.data.local.appContext

actual fun createPlatformBackgroundSync(syncEngine: SyncEngine): PlatformBackgroundSync = AndroidWorkManagerSync(syncEngine)

object AndroidSyncRuntime {
    var syncEngine: SyncEngine? = null
}

class AndroidWorkManagerSync(private val syncEngine: SyncEngine) : PlatformBackgroundSync {
    override fun register() {
        AndroidSyncRuntime.syncEngine = syncEngine
        val request = PeriodicWorkRequestBuilder<CashbookSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    override fun requestOneShot() {
        AndroidSyncRuntime.syncEngine = syncEngine
        val request = OneTimeWorkRequestBuilder<CashbookSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            UNIQUE_ONE_SHOT_WORK,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    override fun unregister() {
        WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE_ONE_SHOT_WORK)
        WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE_PERIODIC_WORK)
        AndroidSyncRuntime.syncEngine = null
    }

    private companion object {
        const val UNIQUE_PERIODIC_WORK = "cashbook-periodic-sync"
        const val UNIQUE_ONE_SHOT_WORK = "cashbook-one-shot-sync"
    }
}

class CashbookSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val engine = AndroidSyncRuntime.syncEngine ?: return Result.retry()
        return runCatching { engine.syncPendingOnce() }
            .fold(
                onSuccess = { Result.success() },
                onFailure = { Result.retry() },
            )
    }
}
