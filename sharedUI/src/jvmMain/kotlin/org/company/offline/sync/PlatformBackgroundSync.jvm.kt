package org.company.offline.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

actual fun createPlatformBackgroundSync(syncEngine: SyncEngine): PlatformBackgroundSync = DesktopLifecycleSync(syncEngine)

class DesktopLifecycleSync(private val syncEngine: SyncEngine) : PlatformBackgroundSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val scheduler = SyncScheduler(scope, syncEngine)

    override fun register() {
        scheduler.start()
    }

    override fun requestOneShot() {
        scope.launch { syncEngine.syncPendingOnce() }
    }

    override fun unregister() {
        scheduler.stop()
    }
}
