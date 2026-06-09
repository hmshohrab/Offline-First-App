package org.company.offline.sync

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.company.offline.data.local.ObservableCashbookDatabase
import org.company.offline.data.remote.CashbookRemoteApi
import org.company.offline.data.remote.PushResult
import org.company.offline.domain.Account
import org.company.offline.domain.Book
import org.company.offline.domain.Category
import org.company.offline.domain.ChangeLog
import org.company.offline.domain.ChangeOperation
import org.company.offline.domain.ChangeStatus
import org.company.offline.domain.EntityType
import org.company.offline.domain.Entry

class SyncEngine(
    private val database: ObservableCashbookDatabase,
    private val remoteApi: CashbookRemoteApi,
    private val conflictResolver: ConflictResolver = KeepConflictResolver(),
) {
    suspend fun syncPendingOnce(): SyncRunResult {
        val changes = database.pendingChanges().sortedWith(changeSyncOrder)
        if (changes.isEmpty()) return SyncRunResult(total = 0, applied = 0, failed = 0, conflicts = 0, rebased = 0)

        var applied = 0
        var failed = 0
        var conflicts = 0
        var rebased = 0
        for (change in changes) {
            database.markChangeStatus(change.id, ChangeStatus.SYNCING)
            try {
                when (val result = remoteApi.pushChange(change)) {
                    is PushResult.Applied -> {
                        result.serverPayload?.let { payload -> database.applyServerPayload(change.entityType, payload) }
                        database.markChangeStatus(change.id, ChangeStatus.SYNCED)
                        applied++
                    }
                    is PushResult.Conflict -> {
                        when (val resolution = conflictResolver.resolve(change, result)) {
                            is ConflictResolution.KeepConflict -> {
                                val error = buildString {
                                    append(resolution.reason)
                                    append("\nserverPayload=")
                                    append(resolution.serverPayload ?: result.serverPayload)
                                }
                                database.markChangeStatus(change.id, ChangeStatus.CONFLICT, error)
                                conflicts++
                            }
                            is ConflictResolution.RebaseLocalAndRetry -> {
                                database.rebaseChangeForRetry(change.id, resolution.serverVersion)
                                rebased++
                            }
                            is ConflictResolution.UseServer -> {
                                database.applyServerPayload(change.entityType, resolution.serverPayload)
                                database.markChangeStatus(change.id, ChangeStatus.SYNCED, resolution.reason)
                                applied++
                            }
                        }
                    }
                    is PushResult.Rejected -> {
                        database.markChangeStatus(change.id, ChangeStatus.FAILED, result.reason)
                        failed++
                    }
                }
            } catch (t: Throwable) {
                database.markChangeStatus(change.id, ChangeStatus.FAILED, t.message ?: t.toString())
                failed++
            }
        }
        return SyncRunResult(
            total = changes.size,
            applied = applied,
            failed = failed,
            conflicts = conflicts,
            rebased = rebased,
        )
    }

    private val changeSyncOrder = compareBy<ChangeLog>({ syncPriority(it) }, { it.createdAt }, { it.id })

    private fun syncPriority(change: ChangeLog): Int {
        val parentFirst = when (change.entityType) {
            EntityType.BOOK -> 10
            EntityType.ACCOUNT -> 20
            EntityType.CATEGORY -> 30
            EntityType.ENTRY -> 40
        }
        val childFirstDelete = when (change.entityType) {
            EntityType.ENTRY -> 10
            EntityType.CATEGORY -> 20
            EntityType.ACCOUNT -> 30
            EntityType.BOOK -> 40
        }
        return if (change.operation == ChangeOperation.DELETE) 100 + childFirstDelete else parentFirst
    }
}

interface ConflictResolver {
    suspend fun resolve(change: ChangeLog, conflict: PushResult.Conflict): ConflictResolution
}

sealed class ConflictResolution {
    data class KeepConflict(val reason: String, val serverPayload: String? = null) : ConflictResolution()
    data class RebaseLocalAndRetry(val serverVersion: Long) : ConflictResolution()
    data class UseServer(val serverPayload: String, val reason: String) : ConflictResolution()
}

class KeepConflictResolver : ConflictResolver {
    override suspend fun resolve(change: ChangeLog, conflict: PushResult.Conflict): ConflictResolution =
        ConflictResolution.KeepConflict(
            reason = "Server version ${conflict.serverVersion} is newer",
            serverPayload = conflict.serverPayload,
        )
}

/**
 * Practical default for a cashbook: if the local edit is newer than the server row, rebase it
 * onto the latest server version and retry later; otherwise accept the server row. Unknown merge
 * rules are surfaced as unresolved CONFLICT rows for the review UI.
 */
class UpdatedAtConflictResolver : ConflictResolver {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun resolve(change: ChangeLog, conflict: PushResult.Conflict): ConflictResolution {
        val localUpdatedAt = change.localUpdatedAtOrNull()
        val serverUpdatedAt = change.serverUpdatedAtOrNull(conflict.serverPayload)
        if (localUpdatedAt == null || serverUpdatedAt == null) {
            return ConflictResolution.KeepConflict(
                reason = "No auto-merge rule for ${change.entityType}",
                serverPayload = conflict.serverPayload,
            )
        }
        return if (localUpdatedAt > serverUpdatedAt) {
            ConflictResolution.RebaseLocalAndRetry(conflict.serverVersion)
        } else {
            ConflictResolution.UseServer(
                serverPayload = conflict.serverPayload,
                reason = "Server row is newer; applied server version ${conflict.serverVersion}",
            )
        }
    }

    private fun ChangeLog.localUpdatedAtOrNull(): Long? = when (entityType) {
        EntityType.BOOK -> json.decodeFromString<Book>(payload).updatedAt
        EntityType.ACCOUNT -> json.decodeFromString<Account>(payload).updatedAt
        EntityType.CATEGORY -> json.decodeFromString<Category>(payload).updatedAt
        EntityType.ENTRY -> json.decodeFromString<Entry>(payload).updatedAt
    }

    private fun ChangeLog.serverUpdatedAtOrNull(serverPayload: String): Long? = when (entityType) {
        EntityType.BOOK -> json.decodeFromString<Book>(serverPayload).updatedAt
        EntityType.ACCOUNT -> json.decodeFromString<Account>(serverPayload).updatedAt
        EntityType.CATEGORY -> json.decodeFromString<Category>(serverPayload).updatedAt
        EntityType.ENTRY -> json.decodeFromString<Entry>(serverPayload).updatedAt
    }
}

data class SyncRunResult(
    val total: Int,
    val applied: Int,
    val failed: Int,
    val conflicts: Int,
    val rebased: Int = 0,
)
