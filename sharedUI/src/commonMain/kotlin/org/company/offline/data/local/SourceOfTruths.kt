package org.company.offline.data.local

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.company.offline.domain.Entry
import org.company.offline.domain.RemoteSnapshot
import org.company.offline.storelike.SourceOfTruth

class EntriesSourceOfTruth(
    private val database: ObservableCashbookDatabase,
) : SourceOfTruth<String, List<Entry>, List<Entry>> {
    override fun read(key: String): Flow<List<Entry>?> = database.observeEntries(bookUid = key)
    override suspend fun write(key: String, value: List<Entry>) = database.replaceEntries(bookUid = key, remoteEntries = value)
    override suspend fun delete(key: String) = database.clearEntriesForBook(bookUid = key)
    override suspend fun deleteAll() = database.clearAllEntries()
}

/** Full cashbook SourceOfTruth for snapshot sync: books -> accounts/categories -> entries. */
class CashbookSnapshotSourceOfTruth(
    private val database: ObservableCashbookDatabase,
) : SourceOfTruth<String, RemoteSnapshot, RemoteSnapshot> {
    override fun read(key: String): Flow<RemoteSnapshot?> = database.observeDashboard(key).map { dashboard ->
        RemoteSnapshot(
            books = listOfNotNull(dashboard.book),
            accounts = dashboard.accounts,
            categories = dashboard.categories,
            entries = dashboard.entries,
        )
    }

    override suspend fun write(key: String, value: RemoteSnapshot) = database.applyRemoteSnapshot(value)
    override suspend fun delete(key: String) = database.clearEntriesForBook(bookUid = key)
    override suspend fun deleteAll() = database.clearAllEntries()
}
