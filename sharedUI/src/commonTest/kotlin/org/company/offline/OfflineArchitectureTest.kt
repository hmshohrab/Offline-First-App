package org.company.offline

import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.company.offline.di.AppContainer
import org.company.offline.domain.Entry
import org.company.offline.domain.EntryType
import org.company.offline.domain.newUid
import org.company.offline.domain.nowMillis
import org.company.offline.storelike.DataOrigin
import org.company.offline.storelike.StoreReadResponse

class OfflineArchitectureTest {
    @Test
    fun localFirstWriteImmediatelyUpdatesDashboardAndOutbox() = runTest {
        val container = newContainer()
        container.initialize()
        val before = container.dashboard.observeDashboard("book-main").first()

        container.entries.addExpense("book-main", 99, "Test expense")
        val after = container.dashboard.observeDashboard("book-main").first()

        assertEquals(before.entries.size + 1, after.entries.size)
        assertTrue(after.syncSummary.pending >= 1)
    }

    @Test
    fun syncMarksPendingChangesAsSyncedWhenNetworkIsOnline() = runTest {
        val container = newContainer()
        container.initialize()
        container.entries.addIncome("book-main", 100, "Test income")

        val result = container.syncEngine.syncPendingOnce()
        val after = container.dashboard.observeDashboard("book-main").first()

        assertEquals(1, result.applied)
        assertEquals(0, after.syncSummary.pending)
        assertTrue(after.syncSummary.synced >= 1)
    }

    @Test
    fun syncKeepsFailedChangesWhenNetworkIsOffline() = runTest {
        val container = newContainer()
        container.initialize()
        container.remoteApi.online = false
        container.entries.addExpense("book-main", 10, "Offline expense")

        val result = container.syncEngine.syncPendingOnce()
        val after = container.dashboard.observeDashboard("book-main").first()

        assertEquals(1, result.failed)
        assertTrue(after.syncSummary.failed >= 1)
        assertEquals(1, after.entries.size)
    }

    @Test
    fun deleteCreatesTombstoneAndHidesEntryFromDashboard() = runTest {
        val container = newContainer()
        container.initialize()
        val entry = container.entries.addExpense("book-main", 20, "Delete me")

        container.entries.deleteEntry(entry.uid)
        val after = container.dashboard.observeDashboard("book-main").first()

        assertTrue(after.entries.none { it.uid == entry.uid })
        assertTrue(after.syncSummary.pending >= 2) // create + delete are both durable outbox rows
    }

    @Test
    fun freshReadAppliesRemoteSnapshotThroughSourceOfTruth() = runTest {
        val container = newContainer()
        container.initialize()
        container.remoteApi.seedServerEntry(
            Entry(
                uid = "server-entry-1",
                bookUid = "book-main",
                accountUid = "account-cash",
                categoryUid = "category-food",
                amount = 500,
                type = EntryType.EXPENSE,
                note = "Server expense",
                version = 3,
                updatedAt = nowMillis(),
            )
        )

        val response = container.entries.freshEntries("book-main")
            .filter { it is StoreReadResponse.Data && it.origin == DataOrigin.FETCHER }
            .first()
        @Suppress("UNCHECKED_CAST")
        val fetchedEntries = (response as StoreReadResponse.Data<List<Entry>>).value
        val dashboard = container.dashboard.observeDashboard("book-main").first()

        assertEquals(1, fetchedEntries.size)
        assertEquals("server-entry-1", dashboard.entries.first().uid)
    }

    @Test
    fun conflictCanBeRebasedWhenLocalEditIsNewer() = runTest {
        val container = newContainer()
        container.initialize()
        val oldServer = Entry(
            uid = "shared-entry",
            bookUid = "book-main",
            accountUid = "account-cash",
            categoryUid = "category-food",
            amount = 1,
            type = EntryType.EXPENSE,
            note = "server",
            version = 5,
            updatedAt = nowMillis() - 10_000,
        )
        container.remoteApi.seedServerEntry(oldServer)

        // Local creates a change with baseVersion=null, but the server already has a higher version.
        container.database.createEntry(oldServer.copy(amount = 2, note = "local newer", version = 0, updatedAt = nowMillis()))
        val result = container.syncEngine.syncPendingOnce()
        val after = container.dashboard.observeDashboard("book-main").first()

        assertEquals(1, result.rebased)
        assertTrue(after.syncSummary.pending >= 1)
    }

    @Test
    fun remoteApiUsesIdempotencyKeyForRepeatedPushes() = runTest {
        val container = newContainer()
        container.initialize()
        container.entries.addIncome("book-main", 33, "Idempotent")
        val change = container.database.pendingChanges().first()

        val first = container.remoteApi.pushChange(change)
        val second = container.remoteApi.pushChange(change)

        assertNotNull(first)
        assertNotNull(second)
        assertEquals(1, container.remoteApi.serverEntryCount())
    }

    private fun newContainer(): AppContainer = AppContainer(databaseName = "test-${newUid("db")}.db")
}

/*
 * Production-readiness tests derived from the remaining checklist.
 * They intentionally verify contracts, not UI pixels or a real backend deployment.
 */
