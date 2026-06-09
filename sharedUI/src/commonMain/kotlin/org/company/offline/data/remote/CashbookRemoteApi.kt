package org.company.offline.data.remote

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.company.offline.domain.Account
import org.company.offline.domain.Book
import org.company.offline.domain.Category
import org.company.offline.domain.ChangeLog
import org.company.offline.domain.ChangeOperation
import org.company.offline.domain.EntityType
import org.company.offline.domain.Entry
import org.company.offline.domain.RemoteSnapshot
import org.company.offline.domain.nowMillis

interface CashbookRemoteApi {
    suspend fun fetchSnapshot(bookUid: String): RemoteSnapshot
    suspend fun fetchEntries(bookUid: String): List<Entry> = fetchSnapshot(bookUid).entries
    suspend fun pushChange(change: ChangeLog): PushResult
}

sealed class PushResult {
    data class Applied(
        val serverVersion: Long,
        val serverPayload: String? = null,
        val alreadyProcessed: Boolean = false,
    ) : PushResult()

    data class Conflict(
        val serverVersion: Long,
        val serverPayload: String,
    ) : PushResult()

    data class Rejected(val reason: String) : PushResult()
}

/**
 * Deterministic in-memory server used for previews and tests.
 *
 * It models production sync guarantees without pretending to be your backend:
 * - idempotency keys prevent duplicate creates on retry,
 * - baseVersion implements optimistic concurrency,
 * - delete operations create tombstones,
 * - all cashbook entities sync in parent-before-child order.
 */
class InMemoryCashbookRemoteApi : CashbookRemoteApi {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val remoteBooks = mutableMapOf<String, Book>()
    private val remoteAccounts = mutableMapOf<String, Account>()
    private val remoteCategories = mutableMapOf<String, Category>()
    private val remoteEntries = mutableMapOf<String, Entry>()
    private val processedResults = mutableMapOf<String, PushResult.Applied>()

    var online: Boolean = true

    override suspend fun fetchSnapshot(bookUid: String): RemoteSnapshot {
        delay(NETWORK_DELAY_MS)
        ensureOnline()
        return mutex.withLock {
            RemoteSnapshot(
                books = remoteBooks.values
                    .filter { it.uid == bookUid && it.deletedAt == null }
                    .sortedBy { it.name },
                accounts = remoteAccounts.values
                    .filter { it.bookUid == bookUid && it.deletedAt == null }
                    .sortedBy { it.name },
                categories = remoteCategories.values
                    .filter { it.bookUid == bookUid && it.deletedAt == null }
                    .sortedBy { it.name },
                entries = remoteEntries.values
                    .filter { it.bookUid == bookUid && it.deletedAt == null }
                    .sortedByDescending { it.occurredAt },
            )
        }
    }

    override suspend fun pushChange(change: ChangeLog): PushResult {
        delay(NETWORK_DELAY_MS)
        ensureOnline()
        return mutex.withLock {
            processedResults[change.idempotencyKey]?.let { processed ->
                return@withLock processed.copy(alreadyProcessed = true)
            }

            val result = when (change.entityType) {
                EntityType.BOOK -> applyBookChange(change)
                EntityType.ACCOUNT -> applyAccountChange(change)
                EntityType.CATEGORY -> applyCategoryChange(change)
                EntityType.ENTRY -> applyEntryChange(change)
            }
            if (result is PushResult.Applied) processedResults[change.idempotencyKey] = result
            result
        }
    }

    suspend fun seedServerSnapshot(snapshot: RemoteSnapshot) {
        mutex.withLock {
            snapshot.books.forEach { remoteBooks[it.uid] = it }
            snapshot.accounts.forEach { remoteAccounts[it.uid] = it }
            snapshot.categories.forEach { remoteCategories[it.uid] = it }
            snapshot.entries.forEach { remoteEntries[it.uid] = it }
        }
    }

    suspend fun seedServerEntry(entry: Entry) {
        mutex.withLock { remoteEntries[entry.uid] = entry }
    }

    suspend fun serverEntry(uid: String): Entry? = mutex.withLock { remoteEntries[uid] }

    suspend fun serverEntryCount(): Int = mutex.withLock { remoteEntries.size }

    suspend fun serverSnapshot(bookUid: String): RemoteSnapshot = fetchSnapshot(bookUid)

    private fun applyBookChange(change: ChangeLog): PushResult {
        val incoming = json.decodeFromString<Book>(change.payload)
        val server = remoteBooks[incoming.uid]
        conflict(server?.version, change.baseVersion, server?.let { json.encodeToString(it) })?.let { return it }
        val saved = when (change.operation) {
            ChangeOperation.CREATE, ChangeOperation.UPDATE -> incoming.nextServerVersion(server?.version)
            ChangeOperation.DELETE -> incoming.copy(deletedAt = incoming.deletedAt ?: nowMillis()).nextServerVersion(server?.version)
        }
        remoteBooks[incoming.uid] = saved
        return PushResult.Applied(saved.version, json.encodeToString(saved))
    }

    private fun applyAccountChange(change: ChangeLog): PushResult {
        val incoming = json.decodeFromString<Account>(change.payload)
        val server = remoteAccounts[incoming.uid]
        conflict(server?.version, change.baseVersion, server?.let { json.encodeToString(it) })?.let { return it }
        val saved = when (change.operation) {
            ChangeOperation.CREATE, ChangeOperation.UPDATE -> incoming.nextServerVersion(server?.version)
            ChangeOperation.DELETE -> incoming.copy(deletedAt = incoming.deletedAt ?: nowMillis()).nextServerVersion(server?.version)
        }
        remoteAccounts[incoming.uid] = saved
        return PushResult.Applied(saved.version, json.encodeToString(saved))
    }

    private fun applyCategoryChange(change: ChangeLog): PushResult {
        val incoming = json.decodeFromString<Category>(change.payload)
        val server = remoteCategories[incoming.uid]
        conflict(server?.version, change.baseVersion, server?.let { json.encodeToString(it) })?.let { return it }
        val saved = when (change.operation) {
            ChangeOperation.CREATE, ChangeOperation.UPDATE -> incoming.nextServerVersion(server?.version)
            ChangeOperation.DELETE -> incoming.copy(deletedAt = incoming.deletedAt ?: nowMillis()).nextServerVersion(server?.version)
        }
        remoteCategories[incoming.uid] = saved
        return PushResult.Applied(saved.version, json.encodeToString(saved))
    }

    private fun applyEntryChange(change: ChangeLog): PushResult {
        val incoming = json.decodeFromString<Entry>(change.payload)
        val server = remoteEntries[incoming.uid]
        conflict(server?.version, change.baseVersion, server?.let { json.encodeToString(it) })?.let { return it }
        val saved = when (change.operation) {
            ChangeOperation.CREATE, ChangeOperation.UPDATE -> incoming.nextServerVersion(server?.version)
            ChangeOperation.DELETE -> incoming.copy(deletedAt = incoming.deletedAt ?: nowMillis()).nextServerVersion(server?.version)
        }
        remoteEntries[incoming.uid] = saved
        return PushResult.Applied(saved.version, json.encodeToString(saved))
    }

    private fun conflict(serverVersion: Long?, baseVersion: Long?, serverPayload: String?): PushResult.Conflict? {
        if (serverVersion == null || serverPayload == null) return null
        return if (baseVersion == null || serverVersion > baseVersion) {
            PushResult.Conflict(serverVersion = serverVersion, serverPayload = serverPayload)
        } else {
            null
        }
    }

    private fun Book.nextServerVersion(currentVersion: Long?): Book = copy(
        version = (currentVersion ?: 0) + 1,
        updatedAt = nowMillis(),
    )

    private fun Account.nextServerVersion(currentVersion: Long?): Account = copy(
        version = (currentVersion ?: 0) + 1,
        updatedAt = nowMillis(),
    )

    private fun Category.nextServerVersion(currentVersion: Long?): Category = copy(
        version = (currentVersion ?: 0) + 1,
        updatedAt = nowMillis(),
    )

    private fun Entry.nextServerVersion(currentVersion: Long?): Entry = copy(
        version = (currentVersion ?: 0) + 1,
        updatedAt = nowMillis(),
    )

    private fun ensureOnline() {
        if (!online) error("Network unavailable. Local DB remains usable; change will stay in outbox.")
    }

    private companion object {
        const val NETWORK_DELAY_MS = 80L
    }
}
