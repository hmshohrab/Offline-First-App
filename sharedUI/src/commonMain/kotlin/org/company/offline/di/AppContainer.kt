package org.company.offline.di

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.company.offline.data.local.ObservableCashbookDatabase
import org.company.offline.data.local.getDatabase
import org.company.offline.data.remote.CashbookRemoteApi
import org.company.offline.data.remote.InMemoryCashbookRemoteApi
import org.company.offline.data.repository.DashboardRepository
import org.company.offline.data.repository.EntryRepository
import org.company.offline.sync.PlatformBackgroundSync
import org.company.offline.sync.SyncEngine
import org.company.offline.sync.UpdatedAtConflictResolver
import org.company.offline.sync.createPlatformBackgroundSync

class AppContainer(databaseName: String = "cashbook.db") {
    val database = ObservableCashbookDatabase(getDatabase(databaseName))

    /** Preview/test server. Use ProductionAppContainer for a real backend. */
    val remoteApi = InMemoryCashbookRemoteApi()

    val entries = EntryRepository(database, remoteApi)
    val dashboard = DashboardRepository(database)
    val syncEngine = SyncEngine(
        database = database,
        remoteApi = remoteApi,
        conflictResolver = UpdatedAtConflictResolver(),
    )
    val backgroundSync: PlatformBackgroundSync = createPlatformBackgroundSync(syncEngine)

    private val initializationMutex = Mutex()
    private var initialized = false

    suspend fun initialize() {
        initializationMutex.withLock {
            if (!initialized) {
                database.ensureSeedData()
                initialized = true
            }
        }
    }
}

class ProductionAppContainer(
    databaseName: String = "cashbook.db",
    remoteApi: CashbookRemoteApi,
) {
    val database = ObservableCashbookDatabase(getDatabase(databaseName))
    val entries = EntryRepository(database, remoteApi)
    val dashboard = DashboardRepository(database)
    val syncEngine = SyncEngine(
        database = database,
        remoteApi = remoteApi,
        conflictResolver = UpdatedAtConflictResolver(),
    )
    val backgroundSync: PlatformBackgroundSync = createPlatformBackgroundSync(syncEngine)

    private val initializationMutex = Mutex()
    private var initialized = false

    suspend fun initialize() {
        initializationMutex.withLock {
            if (!initialized) {
                database.ensureSeedData()
                backgroundSync.register()
                initialized = true
            }
        }
    }
}
