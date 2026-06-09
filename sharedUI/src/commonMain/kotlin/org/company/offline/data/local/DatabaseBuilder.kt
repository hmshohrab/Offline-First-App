package org.company.offline.data.local

import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

expect fun getDatabaseBuilder(databaseName: String): RoomDatabase.Builder<AppDatabase>

fun getDatabase(databaseName: String = "cashbook.db"): AppDatabase {
    return getDatabaseBuilder(databaseName)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()
}
