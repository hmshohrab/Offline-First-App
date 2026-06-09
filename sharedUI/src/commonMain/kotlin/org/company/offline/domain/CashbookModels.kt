package org.company.offline.domain

import androidx.room3.Entity
import androidx.room3.PrimaryKey
 import kotlinx.serialization.Serializable
import kotlin.time.Clock

@Entity
@Serializable
data class Book(
    @PrimaryKey val uid: String,
    val name: String,
    val currency: String = "BDT",
    val version: Long = 0,
    val updatedAt: Long = nowMillis(),
    val deletedAt: Long? = null,
)

@Entity
@Serializable
data class Account(
    @PrimaryKey val uid: String,
    val bookUid: String,
    val name: String,
    val openingBalance: Long = 0,
    val version: Long = 0,
    val updatedAt: Long = nowMillis(),
    val deletedAt: Long? = null,
)

@Entity
@Serializable
data class Category(
    @PrimaryKey val uid: String,
    val bookUid: String,
    val name: String,
    val type: EntryType,
    val version: Long = 0,
    val updatedAt: Long = nowMillis(),
    val deletedAt: Long? = null,
)

@Entity
@Serializable
data class Entry(
    @PrimaryKey val uid: String,
    val bookUid: String,
    val accountUid: String,
    val categoryUid: String,
    val amount: Long,
    val type: EntryType,
    val note: String = "",
    val occurredAt: Long = nowMillis(),
    val version: Long = 0,
    val updatedAt: Long = nowMillis(),
    val deletedAt: Long? = null,
)

@Serializable
enum class EntryType { INCOME, EXPENSE }

@Serializable
enum class EntityType { BOOK, ACCOUNT, CATEGORY, ENTRY }

@Serializable
enum class ChangeOperation { CREATE, UPDATE, DELETE }

@Serializable
enum class ChangeStatus { PENDING, SYNCING, SYNCED, FAILED, CONFLICT }

@Entity
@Serializable
data class ChangeLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val changeSetId: String,
    val idempotencyKey: String,
    val entityType: EntityType,
    val entityUid: String,
    val operation: ChangeOperation,
    val payload: String,
    /** Entity version observed before this local mutation. Used for optimistic concurrency. */
    val baseVersion: Long?,
    val status: ChangeStatus = ChangeStatus.PENDING,
    val attempts: Int = 0,
    val errorMessage: String? = null,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis(),
)

@Serializable
data class SyncSummary(
    val pending: Int = 0,
    val syncing: Int = 0,
    val synced: Int = 0,
    val failed: Int = 0,
    val conflict: Int = 0,
)

/**
 * Server snapshot for one cashbook. This is the production-friendly shape used by fresh sync:
 * parents come before children, and tombstones are allowed so the client can reconcile deletes.
 */
@Serializable
data class RemoteSnapshot(
    val books: List<Book> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val entries: List<Entry> = emptyList(),
)

@Serializable
data class AuthTokens(
    val accessToken: String,
    val refreshToken: String? = null,
)

@Serializable
data class ConflictReviewRow(
    val changeId: Long,
    val entityType: EntityType,
    val entityUid: String,
    val operation: ChangeOperation,
    val localPayload: String,
    val reason: String?,
    val attempts: Int,
    val updatedAt: Long,
)

fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

fun newUid(prefix: String): String = "$prefix-${nowMillis()}-${RandomId.next()}"

private object RandomId {
    private var counter = 0L
    fun next(): Long {
        counter += 1
        return counter
    }
}
