package org.osm.voicenotes.core.database

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import org.osm.voicenotes.core.model.VoiceNote

/**
 * Version 2 adds `transcriptionStatus`.
 *
 * Version 1 stored a placeholder sentence as the text of audio-only notes, which could be uploaded
 * by mistake. Notes that are still on the device with that placeholder lose it and are marked
 * `FAILED`, so that they can be transcribed again. Uploaded and discarded notes are history and
 * stay as they were.
 */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE voice_notes ADD COLUMN transcriptionStatus TEXT NOT NULL DEFAULT 'COMPLETED'"
        )
        val placeholder = VoiceNote.FALLBACK_AUDIO_ONLY_TEXT.replace("'", "''")
        connection.execSQL(
            """
            UPDATE voice_notes
            SET transcriptionStatus = 'FAILED',
                editedText = '',
                rawTranscription = CASE WHEN rawTranscription = '$placeholder' THEN '' ELSE rawTranscription END
            WHERE editedText = '$placeholder' AND status NOT IN ('UPLOADED', 'DISCARDED')
            """.trimIndent()
        )
    }
}
