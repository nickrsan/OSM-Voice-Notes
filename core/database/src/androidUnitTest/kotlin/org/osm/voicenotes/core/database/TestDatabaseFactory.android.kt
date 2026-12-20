package org.osm.voicenotes.core.database

import android.content.ContextWrapper
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers

actual fun createInMemoryTestDatabase(): AppDatabase {
    val context = ContextWrapper(null)
    return Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .allowMainThreadQueries()
        .build()
}
