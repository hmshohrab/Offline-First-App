package org.company.offline.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

actual fun createPlatformBackgroundSync(syncEngine: SyncEngine): PlatformBackgroundSync = IosAppRefreshSync(syncEngine)

/**
 * Kotlin side of iOS app refresh. The Swift app delegate registers BGTaskScheduler and calls
 * requestOneShot() when iOS wakes the app.
 */
class IosAppRefreshSync(private val syncEngine: SyncEngine) : PlatformBackgroundSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun register() {
        // Registration is done in Swift because BGTaskScheduler is an app-level iOS API.
    }

    override fun requestOneShot() {
        scope.launch { syncEngine.syncPendingOnce() }
    }

    override fun unregister() = Unit
}
