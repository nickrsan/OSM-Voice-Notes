package org.osm.voicenotes.feature.review

import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class NoteTimeFormatTest {

    private val now = Instant.parse("2026-12-22T15:00:00Z")

    @Test
    fun notesFromTodayShowTheTime() {
        assertEquals("Today 9:05", formatNoteTime(Instant.parse("2026-12-22T09:05:00Z"), now, TimeZone.UTC))
    }

    @Test
    fun olderNotesShowTheDate() {
        assertEquals("3 Dec 18:30", formatNoteTime(Instant.parse("2026-12-03T18:30:00Z"), now, TimeZone.UTC))
    }
}
