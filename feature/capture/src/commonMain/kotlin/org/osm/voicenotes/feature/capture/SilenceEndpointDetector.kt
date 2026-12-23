package org.osm.voicenotes.feature.capture

/** Why a recording ended. */
enum class CaptureEndReason {
    USER_STOPPED,
    SILENCE_DETECTED,
    NO_SPEECH_TIMEOUT,
    MAX_DURATION_REACHED
}

/**
 * Decides from a stream of microphone levels when a recording should end.
 *
 * Speech is anything clearly above the background noise, which is estimated continuously: the
 * estimate drops quickly in quiet moments and rises slowly, so that a passing truck or a car
 * engine is absorbed into the background over some seconds. A sound must last [MIN_SPEECH_FRAMES]
 * readings to count, so that a tap or the app's own vibration is not mistaken for speech.
 *
 * One instance serves one recording.
 *
 * @param silenceTimeoutMillis silence after speech that ends the recording; null switches
 * stop-on-silence off, which also disables the no-speech timeout.
 * @param noSpeechTimeoutMillis how long to wait for any speech at all.
 * @param maxDurationMillis hard upper limit, applied in every mode.
 */
class SilenceEndpointDetector(
    private val silenceTimeoutMillis: Long?,
    private val noSpeechTimeoutMillis: Long = DEFAULT_NO_SPEECH_TIMEOUT_MILLIS,
    private val maxDurationMillis: Long = DEFAULT_MAX_DURATION_MILLIS
) {
    /** Current background noise estimate, on the same 0..1 scale as the input. */
    var noiseFloor: Float = 0f
        private set

    /** Level a reading has to reach to be treated as speech. */
    val speechThreshold: Float
        get() = maxOf(noiseFloor + SPEECH_MARGIN, MIN_SPEECH_LEVEL)

    private var hasNoiseEstimate = false
    private var consecutiveLoudFrames = 0
    private var lastSpeechMillis: Long? = null

    /**
     * Feeds one level reading taken [elapsedMillis] after the recording started.
     * Returns the reason once the recording should end, otherwise null.
     */
    fun onAudioLevel(normalizedLevel: Float, elapsedMillis: Long): CaptureEndReason? {
        if (elapsedMillis >= maxDurationMillis) return CaptureEndReason.MAX_DURATION_REACHED
        val silenceTimeout = silenceTimeoutMillis ?: return null

        // A level of zero means "no measurement yet" (the recorder's first reading), not silence.
        if (normalizedLevel > 0f) analyse(normalizedLevel, elapsedMillis)

        val lastSpeech = lastSpeechMillis
        return when {
            lastSpeech != null && elapsedMillis - lastSpeech >= silenceTimeout ->
                CaptureEndReason.SILENCE_DETECTED

            lastSpeech == null && elapsedMillis >= noSpeechTimeoutMillis ->
                CaptureEndReason.NO_SPEECH_TIMEOUT

            else -> null
        }
    }

    private fun analyse(level: Float, elapsedMillis: Long) {
        if (!hasNoiseEstimate) {
            // The user may already be talking, so the first estimate is capped. The cap is high on
            // purpose: the first pause between words corrects a high estimate, whereas a low one
            // would take steady road noise for speech and cut the recording off.
            noiseFloor = minOf(level, MAX_INITIAL_NOISE_FLOOR)
            hasNoiseEstimate = true
        }

        val isLoud = level >= speechThreshold
        consecutiveLoudFrames = if (isLoud) consecutiveLoudFrames + 1 else 0
        if (consecutiveLoudFrames >= MIN_SPEECH_FRAMES) lastSpeechMillis = elapsedMillis

        noiseFloor = when {
            level < noiseFloor -> level
            isLoud -> noiseFloor + (level - noiseFloor) * NOISE_RISE_WHILE_LOUD
            else -> noiseFloor + (level - noiseFloor) * NOISE_RISE_WHILE_QUIET
        }
    }

    companion object {
        const val DEFAULT_NO_SPEECH_TIMEOUT_MILLIS = 10_000L
        const val DEFAULT_MAX_DURATION_MILLIS = 120_000L

        /** About 7 dB above the background. */
        const val SPEECH_MARGIN = 0.12f

        /** About -39 dBFS: quieter sounds are never speech, however silent the room is. */
        const val MIN_SPEECH_LEVEL = 0.35f
        const val MAX_INITIAL_NOISE_FLOOR = 0.65f

        /** With a reading every 100 ms this is 300 ms of continuous sound. */
        const val MIN_SPEECH_FRAMES = 3
        private const val NOISE_RISE_WHILE_QUIET = 0.05f
        private const val NOISE_RISE_WHILE_LOUD = 0.005f
    }
}
