package org.company.offline.data.local

import androidx.room3.Room
import androidx.room3.RoomDatabase
import java.io.File

actual fun getDatabaseBuilder(databaseName: String): RoomDatabase.Builder<AppDatabase> {
    val safeName = databaseName.replace(Regex("[^A-Za-z0-9_.-]"), "_")
    val dbFile = File(System.getProperty("java.io.tmpdir"), safeName)
    return Room.databaseBuilder<AppDatabase>(
        name = dbFile.absolutePath,
    )
}
