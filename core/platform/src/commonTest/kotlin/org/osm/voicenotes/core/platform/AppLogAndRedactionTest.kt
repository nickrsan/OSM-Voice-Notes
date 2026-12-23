package org.osm.voicenotes.core.platform

import kotlinx.datetime.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppLogAndRedactionTest {

    private class ListSink : DiagnosticLogSink {
        val entries = mutableListOf<LogEntry>()
        override fun write(entry: LogEntry) {
            entries.add(entry)
        }
    }

    @AfterTest
    fun detachSink() {
        AppLog.reset()
    }

    @Test
    fun forwardsEntriesWithLevelAndTagToTheInstalledSink() {
        val sink = ListSink()
        AppLog.install(sink)

        AppLog.info("Capture", "started")
        AppLog.warn("Gps", "no fix")
        AppLog.error("Crash", "boom", IllegalStateException("broken"))

        assertEquals(listOf(LogLevel.INFO, LogLevel.WARN, LogLevel.ERROR), sink.entries.map { it.level })
        assertEquals(listOf("Capture", "Gps", "Crash"), sink.entries.map { it.tag })
        assertContains(sink.entries.last().message, "IllegalStateException")
        assertContains(sink.entries.last().message, "broken")
    }

    @Test
    fun dropsEntriesWhenNoSinkIsInstalled() {
        val sink = ListSink()
        AppLog.info("Capture", "before install")
        AppLog.install(sink)

        assertTrue(sink.entries.isEmpty())
    }

    @Test
    fun aFailingSinkNeverBreaksTheCaller() {
        AppLog.install(object : DiagnosticLogSink {
            override fun write(entry: LogEntry) = throw IllegalStateException("disk full")
        })

        AppLog.info("Capture", "still fine")
    }

    @Test
    fun hidesNoteTextAndRoundsCoordinatesByDefault() {
        assertEquals("<12 chars>", LogRedaction.noteText("broken bench"))
        assertEquals("~47.606, ~-122.332", LogRedaction.coordinates(47.6062123, -122.3321456))
    }

    @Test
    fun keepsNoteTextAndExactCoordinatesInFullDetailMode() {
        AppLog.install(ListSink(), isFullDetailEnabled = { true })

        assertEquals("\"broken bench\"", LogRedaction.noteText("broken bench"))
        assertEquals("47.6062123, -122.3321456", LogRedaction.coordinates(47.6062123, -122.3321456))
    }

    @Test
    fun removesCredentialsInBothDetailModes() {
        val secrets = listOf(
            "Authorization: Bearer abcdef1234567890",
            "header value Bearer abcdef1234567890",
            "osmvoicenotes://oauth/callback?code=abcdef1234567890&state=fedcba0987654321",
            "grant_type=authorization_code&code_verifier=abcdef1234567890",
            "{\"access_token\": \"abcdef1234567890\"}",
            "Unexpected JSON token. JSON input: .....ss_token\":\"abcdef1234567890"
        )

        for (fullDetail in listOf(false, true)) {
            for (secret in secrets) {
                val scrubbed = LogRedaction.scrub(secret, fullDetail)
                assertFalse("abcdef1234567890" in scrubbed, "Leaked with fullDetail=$fullDetail: $scrubbed")
                assertFalse("fedcba0987654321" in scrubbed, "Leaked with fullDetail=$fullDetail: $scrubbed")
            }
        }
    }

    @Test
    fun removesUrlParametersUnlessFullDetailIsOn() {
        val failure = "Request timeout [url=https://api.example.org/api/0.6/notes.json?lat=47.6062&text=broken%20bench, ms=1]"

        val redacted = LogRedaction.scrub(failure, fullDetail = false)
        assertContains(redacted, "https://api.example.org/api/0.6/notes.json?<redacted>")
        assertFalse("47.6062" in redacted)
        assertFalse("bench" in redacted)

        assertContains(LogRedaction.scrub(failure, fullDetail = true), "lat=47.6062&text=broken%20bench")
    }

    @Test
    fun leavesOrdinaryDiagnosticMessagesUntouched() {
        val message = "SpeechRecognizer error code 9"

        assertEquals(message, LogRedaction.scrub(message, fullDetail = false))
    }

    @Test
    fun amplitudeIsMappedToADecibelScale() {
        assertEquals(0f, normalizeAmplitude(0))
        assertEquals(0f, normalizeAmplitude(1))
        assertEquals(1f, normalizeAmplitude(32_767))
        // A tenth of full scale is -20 dB, two thirds of the way up the 60 dB range.
        assertEquals(0.667f, normalizeAmplitude(3_277), 0.001f)
    }

    @Test
    fun logLineIndentsContinuationLines() {
        val entry = LogEntry(
            timestamp = Instant.parse("2026-12-22T22:20:00Z"),
            level = LogLevel.WARN,
            tag = "Gps",
            message = "first\nsecond"
        )

        assertEquals("2026-12-22T22:20:00Z W/Gps: first\n\tsecond", entry.toLogLine())
    }
}
