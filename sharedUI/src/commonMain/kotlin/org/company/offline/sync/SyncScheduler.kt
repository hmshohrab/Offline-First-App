package org.company.offline.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Platform-neutral periodic sync loop.
 *
 * Production apps should delegate wake-up guarantees to platform schedulers such as Android
 * WorkManager or iOS BGTaskScheduler, but the sync policy itself stays shared and testable here.
 */
class SyncScheduler(
    private val scope: CoroutineScope,
    private val syncEngine: SyncEngine,
    private val intervalMillis: Long = DEFAULT_INTERVAL_MILLIS,
) {
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                syncEngine.syncPendingOnce()
                delay(intervalMillis)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    companion object {
        const val DEFAULT_INTERVAL_MILLIS = 15 * 60 * 1000L
    }
}
