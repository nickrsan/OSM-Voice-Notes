package org.osm.voicenotes.android.intent

import android.content.Intent
import org.osm.voicenotes.core.model.CaptureSource

/**
 * Result of parsing an incoming launcher icon / Quick Settings Tile / Widget / Shortcut / share [Intent].
 */
data class ParsedCaptureIntent(
    val preTranscribedText: String?,
    val captureSource: CaptureSource
)

/**
 * Extracts text supplied with an intent and identifies the [CaptureSource] of incoming Android
 * intents: the "Record Note" launcher icon, shared text (`Intent.EXTRA_TEXT`), Quick Settings
 * Tile, Home Widget, or App Shortcut.
 */
object VoiceCaptureIntentParser {
    const val ACTION_CAPTURE_VOICE_NOTE = "org.osm.voicenotes.action.CAPTURE_VOICE_NOTE"
    const val EXTRA_NOTE_TEXT = "note_text"
    const val EXTRA_THING_NAME = "thing.name"
    const val EXTRA_CAPTURE_SOURCE = "capture_source"

    fun parse(intent: Intent?): ParsedCaptureIntent {
        if (intent == null) {
            return ParsedCaptureIntent(
                preTranscribedText = null,
                captureSource = CaptureSource.IN_APP_BUTTON
            )
        }
        val extrasMap = mapOf(
            EXTRA_NOTE_TEXT to intent.getStringExtra(EXTRA_NOTE_TEXT),
            Intent.EXTRA_TEXT to intent.getStringExtra(Intent.EXTRA_TEXT),
            EXTRA_THING_NAME to intent.getStringExtra(EXTRA_THING_NAME),
            "query" to intent.getStringExtra("query"),
            EXTRA_CAPTURE_SOURCE to intent.getStringExtra(EXTRA_CAPTURE_SOURCE)
        )
        return parse(action = intent.action, extras = extrasMap)
    }

    fun parse(action: String?, extras: Map<String, String?>): ParsedCaptureIntent {
        val candidateText = listOfNotNull(
            extras[EXTRA_NOTE_TEXT],
            extras[Intent.EXTRA_TEXT],
            extras[EXTRA_THING_NAME],
            extras["query"]
        ).map { it.trim() }.firstOrNull { it.isNotEmpty() }

        val explicitSourceName = extras[EXTRA_CAPTURE_SOURCE]
        val parsedExplicitSource = explicitSourceName?.let { raw ->
            runCatching { CaptureSource.valueOf(raw) }.getOrNull()
        }

        val resolvedSource = when {
            candidateText != null -> CaptureSource.ASSISTANT_WITH_TEXT
            parsedExplicitSource == CaptureSource.ASSISTANT_WITH_TEXT -> CaptureSource.ASSISTANT_VOICE_FALLBACK
            parsedExplicitSource != null -> parsedExplicitSource
            // Only the "Record Note" launcher alias sends MAIN to the capture screen.
            action == Intent.ACTION_MAIN -> CaptureSource.LAUNCHER_ICON
            action == Intent.ACTION_INSERT || action == Intent.ACTION_SEND ->
                CaptureSource.ASSISTANT_VOICE_FALLBACK
            else -> CaptureSource.APP_SHORTCUT
        }

        return ParsedCaptureIntent(
            preTranscribedText = candidateText,
            captureSource = resolvedSource
        )
    }
}
