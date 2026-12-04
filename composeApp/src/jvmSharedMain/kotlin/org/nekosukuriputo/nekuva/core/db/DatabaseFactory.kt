package org.nekosukuriputo.nekuva.core.db

import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers

expect fun getDatabaseBuilder(): RoomDatabase.Builder<MangaDatabase>

fun getRoomDatabase(
    builder: RoomDatabase.Builder<MangaDatabase>
): MangaDatabase {
    return builder
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .addMigrations(MIGRATION_1_2)
        .addCallback(DatabasePrePopulateCallback())
        .build()
}

