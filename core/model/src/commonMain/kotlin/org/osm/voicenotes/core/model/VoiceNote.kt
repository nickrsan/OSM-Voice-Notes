package org.osm.voicenotes.core.model

import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable

/**
 * Core domain entity representing a staged or uploaded OpenStreetMap Voice Note.
 *
 * Preserves both the original [capturedLocation] (locked at the start of speech)
 * and the user-adjusted [refinedLatitude] / [refinedLongitude] from the interactive review map.
 */
@Serializable
data class VoiceNote(
    val id: String,
    val capturedLocation: GeoLocation,
    val refinedLatitude: Double,
    val refinedLongitude: Double,
    val rawTranscription: String,
    val editedText: String,
    val audioFilePath: String?,
    val audioDurationMillis: Long?,
    val status: NoteStatus,
    val captureSource: CaptureSource,
    val targetExistingOsmNoteId: Long? = null,
    val uploadedOsmNoteId: Long? = null,
    val uploadedAt: Instant? = null,
    val lastErrorMessage: String? = null,
    val photoFilePath: String? = null,
    val extractedHashtags: List<String> = emptyList(),
    val createdAt: Instant,
    val updatedAt: Instant,
    val transcriptionStatus: TranscriptionStatus = TranscriptionStatus.COMPLETED
) {
    /** False while there is no real text: such a note must not be sent to OpenStreetMap. */
    val hasUploadableText: Boolean
        get() = editedText.isNotBlank() && editedText != FALLBACK_AUDIO_ONLY_TEXT

    /** The note text, or a short explanation of why there is none. */
    val displayText: String
        get() = if (hasUploadableText) {
            editedText
        } else {
            when (transcriptionStatus) {
                TranscriptionStatus.PENDING -> "Transcribing…"
                TranscriptionStatus.NO_SPEECH -> "Audio only – no speech recognised"
                TranscriptionStatus.FAILED -> "Couldn't transcribe"
                TranscriptionStatus.COMPLETED -> "No text yet"
            }
        }

    /**
     * Distance in meters between the original GPS capture coordinates and the user's refined pin position.
     */
    val pinOffsetMeters: Double
        get() = GeoLocation.distanceMetersBetween(
            lat1 = capturedLocation.latitude,
            lon1 = capturedLocation.longitude,
            lat2 = refinedLatitude,
            lon2 = refinedLongitude
        )

    /**
     * True if a local `.m4a` audio file path is still attached and available for playback.
     */
    val hasPlayableAudio: Boolean
        get() = !audioFilePath.isNullOrBlank()

    /**
     * True if the note was staged without a valid GPS fix and requires manual pin placement before upload.
     */
    val requiresManualPinPlacement: Boolean
        get() = capturedLocation.isMissingFix &&
            refinedLatitude == 0.0 &&
            refinedLongitude == 0.0

    companion object {
        const val FALLBACK_AUDIO_ONLY_TEXT = "[Audio recorded - tap to listen and transcribe]"
    }
}

/**
 * Utility that converts spoken hashtag phrases (e.g., "hashtag wheelchair" or "hashtag streetlamp")
 * into standard OpenStreetMap hashtags (`#wheelchair`, `#streetlamp`) and extracts all hashtags.
 */
object VoiceHashtagParser {
    private val spokenHashtagRegex = Regex(
        pattern = """\b(?:hashtag|hash\s+tag)\s+([a-zA-Z0-9_-]+)""",
        option = RegexOption.IGNORE_CASE
    )
    private val hashtagTokenRegex = Regex("""#([a-zA-Z0-9_-]+)""")

    /**
     * Normalizes spoken "hashtag <word>" phrases into `#<word>` in the transcription text.
     */
    fun normalizeSpokenHashtags(inputText: String): String {
        if (inputText.isBlank()) return inputText
        return spokenHashtagRegex.replace(inputText) { matchResult ->
            val rawTag = matchResult.groupValues[1].lowercase()
            "#$rawTag"
        }
    }

    /**
     * Extracts unique lowercase hashtags (with leading `#`) from a normalized or edited note text.
     */
    fun extractHashtags(text: String): List<String> {
        val normalized = normalizeSpokenHashtags(text)
        return hashtagTokenRegex.findAll(normalized)
            .map { "#${it.groupValues[1].lowercase()}" }
            .distinct()
            .toList()
    }
}
