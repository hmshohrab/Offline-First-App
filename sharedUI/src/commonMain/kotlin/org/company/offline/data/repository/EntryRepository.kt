package org.company.offline.data.repository

import kotlinx.coroutines.flow.Flow
import org.company.offline.data.local.EntriesSourceOfTruth
import org.company.offline.data.local.ObservableCashbookDatabase
import org.company.offline.data.local.ObservableCashbookDatabase.Companion.DEFAULT_ACCOUNT_UID
import org.company.offline.data.local.ObservableCashbookDatabase.Companion.DEFAULT_BOOK_UID
import org.company.offline.data.local.ObservableCashbookDatabase.Companion.DEFAULT_EXPENSE_CATEGORY_UID
import org.company.offline.data.local.ObservableCashbookDatabase.Companion.DEFAULT_INCOME_CATEGORY_UID
import org.company.offline.data.remote.CashbookRemoteApi
import org.company.offline.domain.Entry
import org.company.offline.domain.EntryType
import org.company.offline.domain.newUid
import org.company.offline.storelike.Fetcher
import org.company.offline.storelike.MemoryCache
import org.company.offline.storelike.OfflineStore
import org.company.offline.storelike.StoreReadRequest
import org.company.offline.storelike.StoreReadResponse
import org.company.offline.storelike.Validator

class EntryRepository(
    private val database: ObservableCashbookDatabase,
    remoteApi: CashbookRemoteApi,
) {
    private val store = OfflineStore(
        fetcher = Fetcher<String, List<Entry>> { bookUid -> remoteApi.fetchEntries(bookUid) },
        sourceOfTruth = EntriesSourceOfTruth(database),
        memoryCache = MemoryCache(ttlMillis = 60_000),
        validator = Validator { entries -> entries.all { it.deletedAt == null } },
    )

    fun streamEntries(bookUid: String = DEFAULT_BOOK_UID, refresh: Boolean = false): Flow<StoreReadResponse<List<Entry>>> =
        store.stream(StoreReadRequest.cached(bookUid, refresh = refresh))

    fun freshEntries(bookUid: String = DEFAULT_BOOK_UID): Flow<StoreReadResponse<List<Entry>>> =
        store.stream(StoreReadRequest.fresh(bookUid))

    suspend fun addExpense(bookUid: String = DEFAULT_BOOK_UID, amount: Long, note: String): Entry {
        database.ensureSeedData(bookUid)
        val entry = Entry(
            uid = newUid("entry"),
            bookUid = bookUid,
            accountUid = DEFAULT_ACCOUNT_UID,
            categoryUid = DEFAULT_EXPENSE_CATEGORY_UID,
            amount = amount,
            type = EntryType.EXPENSE,
            note = note,
        )
        database.createEntry(entry)
        return entry
    }

    suspend fun addIncome(bookUid: String = DEFAULT_BOOK_UID, amount: Long, note: String): Entry {
        database.ensureSeedData(bookUid)
        val entry = Entry(
            uid = newUid("entry"),
            bookUid = bookUid,
            accountUid = DEFAULT_ACCOUNT_UID,
            categoryUid = DEFAULT_INCOME_CATEGORY_UID,
            amount = amount,
            type = EntryType.INCOME,
            note = note,
        )
        database.createEntry(entry)
        return entry
    }

    suspend fun updateEntry(entry: Entry) {
        database.updateEntry(entry)
    }

    suspend fun deleteEntry(uid: String) = database.tombstoneEntry(uid)
}
