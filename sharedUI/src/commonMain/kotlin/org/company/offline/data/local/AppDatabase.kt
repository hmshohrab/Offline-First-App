package org.company.offline.data.local

import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.TypeConverters
import org.company.offline.domain.Account
import org.company.offline.domain.Book
import org.company.offline.domain.Category
import org.company.offline.domain.ChangeLog
import org.company.offline.domain.Entry

object AppDatabaseSchema {
    const val VERSION = 2
}

@Database(
    entities = [Book::class, Account::class, Category::class, Entry::class, ChangeLog::class],
    version = AppDatabaseSchema.VERSION,
    exportSchema = true,
)
@TypeConverters(CashbookTypeConverters::class)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): CashbookDao
}

// The Room compiler generates the actual object for every Room-enabled target.
@Suppress("NO_ACTUAL_FOR_EXPECT", "KotlinNoActualForExpect")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}
