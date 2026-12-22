package org.osm.voicenotes.core.database

import android.content.ContextWrapper
import androidx.room.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.runBlocking
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.TranscriptionStatus
import org.osm.voicenotes.core.model.VoiceNote
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Opens a database written by version 1 of the app (built from the exported `1.json` schema)
 * with the current code.
 */
class MigrationTest {

    private val databaseFile = File.createTempFile("osm-migration", ".db").also { it.delete() }

    @AfterTest
    fun deleteDatabase() {
        databaseFile.parentFile?.listFiles()
            ?.filter { it.name.startsWith(databaseFile.name) }
            ?.forEach { it.delete() }
    }

    private fun createVersion1Database(userVersion: Int = 1, fill: (SQLiteConnection) -> Unit) {
        val schema = File("schemas/org.osm.voicenotes.core.database.AppDatabase/1.json").readText()
        val connection = BundledSQLiteDriver().open(databaseFile.absolutePath)
        try {
            // The statements are taken from the exported schema, so they are exactly what
            // version 1 ran.
            Regex("\"createSql\": \"((?:CREATE)[^\"]*)\"").findAll(schema).forEach { match ->
                connection.execSQL(match.groupValues[1].replace("\${TABLE_NAME}", "voice_notes"))
            }
            connection.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            connection.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                    "VALUES(42, '6f55652f62e88720a8a9ec9266c24ae4')"
            )
            fill(connection)
            connection.execSQL("PRAGMA user_version = $userVersion")
        } finally {
            connection.close()
        }
    }

    private fun SQLiteConnection.insertNote(id: String, text: String, status: NoteStatus) {
        val escaped = text.replace("'", "''")
        execSQL(
            "INSERT INTO voice_notes (id, capturedLatitude, capturedLongitude, gpsAccuracyMeters, " +
                "isMissingFix, capturedAtEpochMillis, refinedLatitude, refinedLongitude, rawTranscription, " +
                "editedText, audioFilePath, status, captureSource, hashtagsCsv, createdAtEpochMillis, " +
                "updatedAtEpochMillis) VALUES ('$id', 47.6, -122.3, 5.0, 0, 1000, 47.6, -122.3, '$escaped', " +
                "'$escaped', '/data/audio/$id.m4a', '${status.name}', 'IN_APP_BUTTON', '', 1000, 1000)"
        )
    }

    private fun openWithCurrentCode(): AppDatabase = AppDatabase.buildDatabase(
        Room.databaseBuilder(ContextWrapper(null), AppDatabase::class.java, databaseFile.absolutePath)
    )

    @Test
    fun keepsExistingNotesAndClearsThePlaceholderText() = runBlocking {
        val placeholder = VoiceNote.FALLBACK_AUDIO_ONLY_TEXT
        createVersion1Database { connection ->
            connection.insertNote("text", "broken bench", NoteStatus.STAGED_NEEDS_REVIEW)
            connection.insertNote("audio-only", placeholder, NoteStatus.STAGED_NEEDS_REVIEW)
            connection.insertNote("queued", placeholder, NoteStatus.QUEUED_FOR_UPLOAD)
            connection.insertNote("sent", placeholder, NoteStatus.UPLOADED)
        }

        val database = openWithCurrentCode()
        try {
            val repository = DefaultVoiceNoteRepository(database.voiceNoteDao())

            val kept = repository.getNoteById("text")!!
            assertEquals("broken bench", kept.editedText)
            assertEquals(TranscriptionStatus.COMPLETED, kept.transcriptionStatus)

            listOf("audio-only", "queued").forEach { id ->
                val cleared = repository.getNoteById(id)!!
                assertEquals("", cleared.editedText)
                assertEquals("", cleared.rawTranscription)
                assertEquals(TranscriptionStatus.FAILED, cleared.transcriptionStatus)
                assertEquals("/data/audio/$id.m4a", cleared.audioFilePath)
            }

            val history = repository.getNoteById("sent")!!
            assertEquals(placeholder, history.editedText)
            assertEquals(TranscriptionStatus.COMPLETED, history.transcriptionStatus)
        } finally {
            database.close()
        }
    }

    @Test
    fun aVersionWithoutAMigrationFailsInsteadOfDeletingNotes() {
        createVersion1Database(userVersion = 99) { connection ->
            connection.insertNote("precious", "do not lose me", NoteStatus.STAGED_NEEDS_REVIEW)
        }

        val database = openWithCurrentCode()
        try {
            assertFailsWith<Exception> {
                runBlocking { database.voiceNoteDao().getVoiceNoteById("precious") }
            }
        } finally {
            database.close()
        }

        val connection = BundledSQLiteDriver().open(databaseFile.absolutePath)
        try {
            val statement = connection.prepare("SELECT COUNT(*) FROM voice_notes")
            statement.step()
            assertEquals(1L, statement.getLong(0))
            statement.close()
        } finally {
            connection.close()
        }
    }
}
