package org.osm.voicenotes.core.database

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

/**
 * Room KMP database definition for OpenStreetMap Voice Notes.
 */
@Database(
    entities = [VoiceNoteEntity::class],
    version = 2,
    exportSchema = true
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun voiceNoteDao(): VoiceNoteDao

    companion object {
        const val DATABASE_NAME = "osm_voice_notes.db"

        /**
         * Configures a platform-supplied [RoomDatabase.Builder] with [BundledSQLiteDriver]
         * and the IO coroutine context for consistent multiplatform SQLite behavior.
         *
         * Every version change needs a migration here. There is deliberately no destructive
         * fallback: a missing migration must fail loudly rather than delete staged notes.
         */
        fun buildDatabase(builder: Builder<AppDatabase>): AppDatabase {
            return builder
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}

/**
 * Room KMP compiler-generated constructor hook.
 */
@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}
