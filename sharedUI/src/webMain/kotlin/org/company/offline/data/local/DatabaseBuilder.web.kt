package org.company.offline.data.local

import androidx.room3.Room
import androidx.room3.RoomDatabase

actual fun getDatabaseBuilder(databaseName: String): RoomDatabase.Builder<AppDatabase> {
    return Room.databaseBuilder<AppDatabase>(
        name = databaseName,
        factory = { AppDatabaseConstructor.initialize() },
    )
}
