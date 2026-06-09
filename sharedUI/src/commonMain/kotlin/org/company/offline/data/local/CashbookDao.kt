package org.company.offline.data.local

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow
import org.company.offline.domain.Account
import org.company.offline.domain.Book
import org.company.offline.domain.Category
import org.company.offline.domain.ChangeLog
import org.company.offline.domain.Entry

@Dao
interface CashbookDao {
    @Query("SELECT * FROM Book")
    fun observeBooks(): Flow<List<Book>>

    @Query("SELECT * FROM Account WHERE bookUid = :bookUid")
    fun observeAccounts(bookUid: String): Flow<List<Account>>

    @Query("SELECT * FROM Category WHERE bookUid = :bookUid")
    fun observeCategories(bookUid: String): Flow<List<Category>>

    @Query("SELECT * FROM Entry WHERE bookUid = :bookUid ORDER BY occurredAt DESC")
    fun observeEntries(bookUid: String): Flow<List<Entry>>

    @Query("SELECT * FROM ChangeLog ORDER BY createdAt ASC")
    fun observeChanges(): Flow<List<ChangeLog>>

    @Query("SELECT * FROM ChangeLog WHERE status = 'CONFLICT' ORDER BY updatedAt DESC")
    fun observeConflicts(): Flow<List<ChangeLog>>

    @Query("SELECT * FROM Book WHERE uid = :uid LIMIT 1")
    suspend fun getBookByUid(uid: String): Book?

    @Query("SELECT * FROM Account WHERE uid = :uid LIMIT 1")
    suspend fun getAccountByUid(uid: String): Account?

    @Query("SELECT * FROM Category WHERE uid = :uid LIMIT 1")
    suspend fun getCategoryByUid(uid: String): Category?

    @Query("SELECT * FROM Entry WHERE uid = :uid LIMIT 1")
    suspend fun getEntryByUid(uid: String): Entry?

    @Query("SELECT * FROM Entry WHERE bookUid = :bookUid")
    suspend fun getEntriesForBook(bookUid: String): List<Entry>

    @Upsert
    suspend fun upsertBook(book: Book)

    @Upsert
    suspend fun upsertAccount(account: Account)

    @Upsert
    suspend fun upsertCategory(category: Category)

    @Upsert
    suspend fun upsertEntry(entry: Entry)

    @Upsert
    suspend fun upsertEntries(entries: List<Entry>)

    @Upsert
    suspend fun upsertChange(change: ChangeLog)

    @Query("DELETE FROM Entry WHERE bookUid = :bookUid")
    suspend fun hardDeleteEntriesForBook(bookUid: String)

    @Query("DELETE FROM Entry")
    suspend fun hardDeleteAllEntries()

    @Query("SELECT * FROM ChangeLog WHERE status IN ('PENDING', 'FAILED') ORDER BY createdAt ASC")
    suspend fun getRetryableChanges(): List<ChangeLog>

    @Query("SELECT * FROM ChangeLog WHERE status IN ('PENDING', 'SYNCING', 'FAILED', 'CONFLICT') ORDER BY createdAt ASC")
    suspend fun getDirtyChanges(): List<ChangeLog>

    @Query("SELECT * FROM ChangeLog WHERE id = :id")
    suspend fun getChangeById(id: Long): ChangeLog?

    @Query("SELECT * FROM ChangeLog WHERE idempotencyKey = :idempotencyKey LIMIT 1")
    suspend fun getChangeByIdempotencyKey(idempotencyKey: String): ChangeLog?

    @Query("DELETE FROM ChangeLog WHERE id = :id")
    suspend fun deleteChangeById(id: Long)

}
