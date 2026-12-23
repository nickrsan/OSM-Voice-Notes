package org.osm.voicenotes.android.intent

import android.content.Intent
import org.osm.voicenotes.core.model.CaptureSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VoiceCaptureIntentParserTest {

    @Test
    fun parsesAssistantIntentWithPreTranscribedNoteText() {
        val parsed = VoiceCaptureIntentParser.parse(
            action = Intent.ACTION_INSERT,
            extras = mapOf(
                VoiceCaptureIntentParser.EXTRA_NOTE_TEXT to "Missing stop sign at Elm and 2nd",
                VoiceCaptureIntentParser.EXTRA_CAPTURE_SOURCE to CaptureSource.ASSISTANT_WITH_TEXT.name
            )
        )
        assertEquals("Missing stop sign at Elm and 2nd", parsed.preTranscribedText)
        assertEquals(CaptureSource.ASSISTANT_WITH_TEXT, parsed.captureSource)
    }

    @Test
    fun fallsBackToInteractiveVoiceCaptureWhenAssistantOmitsText() {
        val parsed = VoiceCaptureIntentParser.parse(
            action = Intent.ACTION_INSERT,
            extras = mapOf(
                VoiceCaptureIntentParser.EXTRA_CAPTURE_SOURCE to CaptureSource.ASSISTANT_WITH_TEXT.name
            )
        )
        assertNull(parsed.preTranscribedText)
        assertEquals(CaptureSource.ASSISTANT_VOICE_FALLBACK, parsed.captureSource)
    }

    @Test
    fun recognisesTheRecordNoteLauncherIcon() {
        val parsed = VoiceCaptureIntentParser.parse(action = Intent.ACTION_MAIN, extras = emptyMap())

        assertNull(parsed.preTranscribedText)
        assertEquals(CaptureSource.LAUNCHER_ICON, parsed.captureSource)
    }

    @Test
    fun preservesQuickSettingsTileAndWidgetCaptureSources() {
        val tileParsed = VoiceCaptureIntentParser.parse(
            action = VoiceCaptureIntentParser.ACTION_CAPTURE_VOICE_NOTE,
            extras = mapOf(
                VoiceCaptureIntentParser.EXTRA_CAPTURE_SOURCE to CaptureSource.QUICK_SETTINGS_TILE.name
            )
        )
        val widgetParsed = VoiceCaptureIntentParser.parse(
            action = VoiceCaptureIntentParser.ACTION_CAPTURE_VOICE_NOTE,
            extras = mapOf(
                VoiceCaptureIntentParser.EXTRA_CAPTURE_SOURCE to CaptureSource.HOME_WIDGET.name
            )
        )

        assertEquals(CaptureSource.QUICK_SETTINGS_TILE, tileParsed.captureSource)
        assertEquals(CaptureSource.HOME_WIDGET, widgetParsed.captureSource)
    }
}
