package org.company.offline.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

actual fun createPlatformBackgroundSync(syncEngine: SyncEngine): PlatformBackgroundSync = BrowserVisibleTabSync(syncEngine)

class BrowserVisibleTabSync(private val syncEngine: SyncEngine) : PlatformBackgroundSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override fun register() = Unit
    override fun requestOneShot() {
        scope.launch { syncEngine.syncPendingOnce() }
    }
    override fun unregister() = Unit
}
