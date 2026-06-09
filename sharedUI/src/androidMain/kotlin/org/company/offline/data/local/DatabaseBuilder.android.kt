package org.company.offline.data.local

import android.content.Context
import androidx.room3.Room
import androidx.room3.RoomDatabase

lateinit var appContext: Context

actual fun getDatabaseBuilder(databaseName: String): RoomDatabase.Builder<AppDatabase> {
    return Room.databaseBuilder<AppDatabase>(
        context = appContext,
        name = databaseName,
    )
}
