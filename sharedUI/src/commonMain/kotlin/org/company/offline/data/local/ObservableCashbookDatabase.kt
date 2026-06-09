package org.company.offline.data.local

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.company.offline.domain.Account
import org.company.offline.domain.Book
import org.company.offline.domain.Category
import org.company.offline.domain.ChangeLog
import org.company.offline.domain.ChangeOperation
import org.company.offline.domain.ChangeStatus
import org.company.offline.domain.ConflictReviewRow
import org.company.offline.domain.EntityType
import org.company.offline.domain.Entry
import org.company.offline.domain.EntryType
import org.company.offline.domain.RemoteSnapshot
import org.company.offline.domain.SyncSummary
import org.company.offline.domain.newUid
import org.company.offline.domain.nowMillis

class ObservableCashbookDatabase(private val database: AppDatabase) {
    private val dao = database.dao()
    private val json = Json { ignoreUnknownKeys = true }

    fun observeBooks(): Flow<List<Book>> =
        dao.observeBooks().map { it.filter { book -> book.deletedAt == null }.sortedBy { book -> book.name } }

    fun observeAccounts(bookUid: String): Flow<List<Account>> =
        dao.observeAccounts(bookUid).map { list -> list.filter { it.deletedAt == null }.sortedBy { it.name } }

    fun observeCategories(bookUid: String): Flow<List<Category>> =
        dao.observeCategories(bookUid).map { list -> list.filter { it.deletedAt == null }.sortedBy { it.name } }

    fun observeEntries(bookUid: String): Flow<List<Entry>> =
        dao.observeEntries(bookUid).map { list -> list.filter { it.deletedAt == null } }

    fun observeSyncSummary(): Flow<SyncSummary> = dao.observeChanges().map { list ->
        SyncSummary(
            pending = list.count { it.status == ChangeStatus.PENDING },
            syncing = list.count { it.status == ChangeStatus.SYNCING },
            synced = list.count { it.status == ChangeStatus.SYNCED },
            failed = list.count { it.status == ChangeStatus.FAILED },
            conflict = list.count { it.status == ChangeStatus.CONFLICT },
        )
    }

    fun observeConflictRows(): Flow<List<ConflictReviewRow>> = dao.observeConflicts().map { changes ->
        changes.map { change ->
            ConflictReviewRow(
                changeId = change.id,
                entityType = change.entityType,
                entityUid = change.entityUid,
                operation = change.operation,
                localPayload = change.payload,
                reason = change.errorMessage,
                attempts = change.attempts,
                updatedAt = change.updatedAt,
            )
        }
    }

    fun observeDashboard(bookUid: String): Flow<CashbookDashboard> {
        val core = combine(
            observeBooks(),
            observeAccounts(bookUid),
            observeCategories(bookUid),
            observeEntries(bookUid),
            observeSyncSummary(),
        ) { books, accounts, categories, entries, sync ->
            CashbookDashboard(
                book = books.firstOrNull { it.uid == bookUid },
                accounts = accounts,
                categories = categories,
                entries = entries,
                syncSummary = sync,
                conflicts = emptyList(),
                balance = entries.fold(0L) { total, entry ->
                    if (entry.type == EntryType.INCOME) total + entry.amount else total - entry.amount
                },
                income = entries.filter { it.type == EntryType.INCOME }.sumOf { it.amount },
                expense = entries.filter { it.type == EntryType.EXPENSE }.sumOf { it.amount },
            )
        }
        return combine(core, observeConflictRows()) { dashboard, conflicts ->
            dashboard.copy(conflicts = conflicts)
        }
    }

    suspend fun ensureSeedData(bookUid: String = DEFAULT_BOOK_UID) {
        val book = Book(uid = bookUid, name = "Main Cashbook", currency = "BDT")
        val account = Account(uid = DEFAULT_ACCOUNT_UID, bookUid = bookUid, name = "Cash")
        val incomeCategory = Category(uid = DEFAULT_INCOME_CATEGORY_UID, bookUid = bookUid, name = "Income", type = EntryType.INCOME)
        val expenseCategory = Category(uid = DEFAULT_EXPENSE_CATEGORY_UID, bookUid = bookUid, name = "Food", type = EntryType.EXPENSE)

        if (dao.getBookByUid(book.uid) == null) dao.upsertBook(book)
        if (dao.getAccountByUid(account.uid) == null) dao.upsertAccount(account)
        if (dao.getCategoryByUid(incomeCategory.uid) == null) dao.upsertCategory(incomeCategory)
        if (dao.getCategoryByUid(expenseCategory.uid) == null) dao.upsertCategory(expenseCategory)
    }

    suspend fun clearEntriesForBook(bookUid: String) {
        dao.hardDeleteEntriesForBook(bookUid)
    }

    suspend fun clearAllEntries() {
        dao.hardDeleteAllEntries()
    }

    /**
     * Applies a remote snapshot without destroying dirty local rows.
     *
     * Store-like reads may fetch a server list while the user has unsynced local edits. A hard
     * replace would make the app look like it lost local work. This method upserts remote rows,
     * preserves dirty local rows, and tombstones clean local rows that disappeared from the server.
     */
    suspend fun replaceEntries(bookUid: String, remoteEntries: List<Entry>) {
        val now = nowMillis()
        val currentEntries = dao.getEntriesForBook(bookUid)
        val dirtyEntryUids = dao.getDirtyChanges()
            .filter { it.entityType == EntityType.ENTRY }
            .map { it.entityUid }
            .toSet()
        val remoteByUid = remoteEntries.associateBy { it.uid }

        remoteEntries.forEach { remote ->
            val local = currentEntries.firstOrNull { it.uid == remote.uid }
            val shouldApplyRemote = local == null || local.uid !in dirtyEntryUids || remote.version >= local.version
            if (shouldApplyRemote) dao.upsertEntry(remote)
        }

        currentEntries
            .filter { local -> local.uid !in dirtyEntryUids && local.uid !in remoteByUid && local.deletedAt == null }
            .forEach { cleanLocalMissingRemotely ->
                dao.upsertEntry(
                    cleanLocalMissingRemotely.copy(
                        deletedAt = now,
                        updatedAt = now,
                        version = cleanLocalMissingRemotely.version + 1,
                    )
                )
            }
    }

    suspend fun applyRemoteSnapshot(snapshot: RemoteSnapshot) {
        snapshot.books.forEach { dao.upsertBook(it) }
        snapshot.accounts.forEach { dao.upsertAccount(it) }
        snapshot.categories.forEach { dao.upsertCategory(it) }
        val affectedBookUids = (snapshot.books.map { it.uid } + snapshot.accounts.map { it.bookUid } +
            snapshot.categories.map { it.bookUid } + snapshot.entries.map { it.bookUid }).toSet()
        if (affectedBookUids.isEmpty()) return
        affectedBookUids.forEach { bookUid ->
            replaceEntries(bookUid, snapshot.entries.filter { it.bookUid == bookUid })
        }
    }

    suspend fun createBook(book: Book) = saveBookWithChange(book, ChangeOperation.CREATE)
    suspend fun updateBook(book: Book) = saveBookWithChange(book, ChangeOperation.UPDATE)

    suspend fun createAccount(account: Account) = saveAccountWithChange(account, ChangeOperation.CREATE)
    suspend fun updateAccount(account: Account) = saveAccountWithChange(account, ChangeOperation.UPDATE)

    suspend fun createCategory(category: Category) = saveCategoryWithChange(category, ChangeOperation.CREATE)
    suspend fun updateCategory(category: Category) = saveCategoryWithChange(category, ChangeOperation.UPDATE)

    suspend fun createEntry(entry: Entry) {
        saveEntryWithChange(entry = entry, operation = ChangeOperation.CREATE)
    }

    suspend fun updateEntry(entry: Entry) {
        saveEntryWithChange(entry = entry, operation = ChangeOperation.UPDATE)
    }

    suspend fun upsertEntry(
        entry: Entry,
        enqueueChange: Boolean = true,
        operation: ChangeOperation = ChangeOperation.UPDATE,
    ) {
        if (enqueueChange) saveEntryWithChange(entry, operation) else dao.upsertEntry(entry)
    }

    suspend fun applyRemoteEntry(entry: Entry) {
        dao.upsertEntry(entry)
    }

    suspend fun tombstoneBook(uid: String) {
        val existing = dao.getBookByUid(uid) ?: return
        val now = nowMillis()
        val deleted = existing.copy(deletedAt = existing.deletedAt ?: now, updatedAt = now, version = existing.version + 1)
        dao.upsertBook(deleted)
        appendChange(EntityType.BOOK, deleted.uid, ChangeOperation.DELETE, json.encodeToString(deleted), existing.version)
    }

    suspend fun tombstoneAccount(uid: String) {
        val existing = dao.getAccountByUid(uid) ?: return
        val now = nowMillis()
        val deleted = existing.copy(deletedAt = existing.deletedAt ?: now, updatedAt = now, version = existing.version + 1)
        dao.upsertAccount(deleted)
        appendChange(EntityType.ACCOUNT, deleted.uid, ChangeOperation.DELETE, json.encodeToString(deleted), existing.version)
    }

    suspend fun tombstoneCategory(uid: String) {
        val existing = dao.getCategoryByUid(uid) ?: return
        val now = nowMillis()
        val deleted = existing.copy(deletedAt = existing.deletedAt ?: now, updatedAt = now, version = existing.version + 1)
        dao.upsertCategory(deleted)
        appendChange(EntityType.CATEGORY, deleted.uid, ChangeOperation.DELETE, json.encodeToString(deleted), existing.version)
    }

    suspend fun tombstoneEntry(uid: String) {
        val existing = dao.getEntryByUid(uid) ?: return
        val now = nowMillis()
        val deleted = existing.copy(
            deletedAt = existing.deletedAt ?: now,
            updatedAt = now,
            version = existing.version + 1,
        )
        dao.upsertEntry(deleted)
        appendChange(
            entityType = EntityType.ENTRY,
            entityUid = deleted.uid,
            operation = ChangeOperation.DELETE,
            payload = json.encodeToString(deleted),
            baseVersion = existing.version,
        )
    }

    suspend fun pendingChanges(): List<ChangeLog> = dao.getRetryableChanges()

    suspend fun markChangeStatus(id: Long, status: ChangeStatus, error: String? = null) {
        val change = dao.getChangeById(id) ?: return
        dao.upsertChange(
            change.copy(
                status = status,
                attempts = if (status == ChangeStatus.SYNCING) change.attempts + 1 else change.attempts,
                errorMessage = error,
                updatedAt = nowMillis(),
            )
        )
    }

    suspend fun rebaseChangeForRetry(id: Long, serverVersion: Long) {
        val change = dao.getChangeById(id) ?: return
        dao.upsertChange(
            change.copy(
                baseVersion = serverVersion,
                status = ChangeStatus.PENDING,
                errorMessage = "Rebased on server version $serverVersion; retry will push local edit again.",
                updatedAt = nowMillis(),
            )
        )
    }

    suspend fun resolveConflictUseServer(id: Long, serverPayload: String? = null) {
        val change = dao.getChangeById(id) ?: return
        val payload = serverPayload ?: change.errorMessage?.substringAfter("serverPayload=", missingDelimiterValue = "")?.takeIf { it.isNotBlank() }
        if (payload != null) applyServerPayload(change.entityType, payload)
        dao.upsertChange(change.copy(status = ChangeStatus.SYNCED, errorMessage = "Resolved by accepting server", updatedAt = nowMillis()))
    }

    suspend fun resolveConflictKeepLocal(id: Long, serverVersion: Long? = null) {
        val change = dao.getChangeById(id) ?: return
        dao.upsertChange(
            change.copy(
                baseVersion = serverVersion ?: change.baseVersion,
                status = ChangeStatus.PENDING,
                errorMessage = "Resolved by retrying local payload",
                updatedAt = nowMillis(),
            )
        )
    }

    suspend fun applyServerPayload(entityType: EntityType, payload: String) {
        when (entityType) {
            EntityType.ENTRY -> dao.upsertEntry(json.decodeFromString<Entry>(payload))
            EntityType.BOOK -> dao.upsertBook(json.decodeFromString<Book>(payload))
            EntityType.ACCOUNT -> dao.upsertAccount(json.decodeFromString<Account>(payload))
            EntityType.CATEGORY -> dao.upsertCategory(json.decodeFromString<Category>(payload))
        }
    }

    private suspend fun saveBookWithChange(book: Book, operation: ChangeOperation) {
        val existing = dao.getBookByUid(book.uid)
        val now = nowMillis()
        val toSave = book.copy(version = (existing?.version ?: book.version) + 1, updatedAt = now, deletedAt = book.deletedAt ?: existing?.deletedAt)
        dao.upsertBook(toSave)
        appendChange(EntityType.BOOK, toSave.uid, operation, json.encodeToString(toSave), existing?.version)
    }

    private suspend fun saveAccountWithChange(account: Account, operation: ChangeOperation) {
        val existing = dao.getAccountByUid(account.uid)
        val now = nowMillis()
        val toSave = account.copy(version = (existing?.version ?: account.version) + 1, updatedAt = now, deletedAt = account.deletedAt ?: existing?.deletedAt)
        dao.upsertAccount(toSave)
        appendChange(EntityType.ACCOUNT, toSave.uid, operation, json.encodeToString(toSave), existing?.version)
    }

    private suspend fun saveCategoryWithChange(category: Category, operation: ChangeOperation) {
        val existing = dao.getCategoryByUid(category.uid)
        val now = nowMillis()
        val toSave = category.copy(version = (existing?.version ?: category.version) + 1, updatedAt = now, deletedAt = category.deletedAt ?: existing?.deletedAt)
        dao.upsertCategory(toSave)
        appendChange(EntityType.CATEGORY, toSave.uid, operation, json.encodeToString(toSave), existing?.version)
    }

    private suspend fun saveEntryWithChange(entry: Entry, operation: ChangeOperation) {
        val existing = dao.getEntryByUid(entry.uid)
        val now = nowMillis()
        val nextVersion = (existing?.version ?: entry.version) + 1
        val toSave = entry.copy(
            version = nextVersion,
            updatedAt = now,
            deletedAt = entry.deletedAt ?: existing?.deletedAt,
        )
        dao.upsertEntry(toSave)
        appendChange(
            entityType = EntityType.ENTRY,
            entityUid = toSave.uid,
            operation = operation,
            payload = json.encodeToString(toSave),
            baseVersion = existing?.version,
        )
    }

    private suspend fun appendChange(
        entityType: EntityType,
        entityUid: String,
        operation: ChangeOperation,
        payload: String,
        baseVersion: Long?,
    ) {
        val changeSetId = newUid("changeset")
        dao.upsertChange(
            ChangeLog(
                changeSetId = changeSetId,
                idempotencyKey = "$changeSetId-$entityType-$entityUid-$operation",
                entityType = entityType,
                entityUid = entityUid,
                operation = operation,
                payload = payload,
                baseVersion = baseVersion,
            )
        )
    }

    companion object {
        const val DEFAULT_BOOK_UID = "book-main"
        const val DEFAULT_ACCOUNT_UID = "account-cash"
        const val DEFAULT_INCOME_CATEGORY_UID = "category-salary"
        const val DEFAULT_EXPENSE_CATEGORY_UID = "category-food"
    }
}

data class CashbookDashboard(
    val book: Book?,
    val accounts: List<Account>,
    val categories: List<Category>,
    val entries: List<Entry>,
    val syncSummary: SyncSummary,
    val conflicts: List<ConflictReviewRow>,
    val balance: Long,
    val income: Long,
    val expense: Long,
)
