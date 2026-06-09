package org.company.offline.sync

/**
 * Production wake-up boundary. The shared SyncEngine owns sync behavior; platform implementations
 * own when the app wakes up to call it.
 */
interface PlatformBackgroundSync {
    fun register()
    fun requestOneShot()
    fun unregister()
}

expect fun createPlatformBackgroundSync(syncEngine: SyncEngine): PlatformBackgroundSync
