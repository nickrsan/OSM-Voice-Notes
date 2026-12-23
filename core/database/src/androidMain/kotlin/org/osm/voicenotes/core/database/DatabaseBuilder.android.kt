package org.osm.voicenotes.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Creates a persistent Android [RoomDatabase.Builder] for [AppDatabase]
 * backed by the application context's database path.
 */
fun getAndroidDatabaseBuilder(context: Context): RoomDatabase.Builder<AppDatabase> {
    val appContext = context.applicationContext
    val dbFile = appContext.getDatabasePath(AppDatabase.DATABASE_NAME)
    return Room.databaseBuilder<AppDatabase>(
        context = appContext,
        name = dbFile.absolutePath
    )
}

/**
 * Convenience helper constructing a persistent Android [AppDatabase] and [VoiceNoteRepository].
 */
fun createAndroidVoiceNoteRepository(context: Context): VoiceNoteRepository {
    val database = AppDatabase.buildDatabase(getAndroidDatabaseBuilder(context))
    return DefaultVoiceNoteRepository(database.voiceNoteDao())
}
