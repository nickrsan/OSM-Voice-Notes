package org.osm.voicenotes.feature.capture

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SilenceEndpointDetectorTest {

    private companion object {
        const val QUIET = 0.2f
        const val SPEECH = 0.75f
    }

    private var elapsed = 0L

    /** Feeds [level] every 100 ms for [durationMillis]; returns the first decision and its time. */
    private fun SilenceEndpointDetector.feed(level: Float, durationMillis: Long): Pair<CaptureEndReason, Long>? {
        val end = elapsed + durationMillis
        while (elapsed < end) {
            elapsed += 100L
            onAudioLevel(level, elapsed)?.let { return it to elapsed }
        }
        return null
    }

    @Test
    fun endsAfterTheConfiguredSilenceFollowingSpeech() {
        val detector = SilenceEndpointDetector(silenceTimeoutMillis = 4_000L)

        assertNull(detector.feed(QUIET, 1_000L))
        assertNull(detector.feed(SPEECH, 2_000L))
        val decision = detector.feed(QUIET, 10_000L)

        // Speech stopped at 3.0 s.
        assertEquals(CaptureEndReason.SILENCE_DETECTED to 7_000L, decision)
    }

    @Test
    fun pausesShorterThanTheTimeoutDoNotEndTheRecording() {
        val detector = SilenceEndpointDetector(silenceTimeoutMillis = 4_000L)

        repeat(5) {
            assertNull(detector.feed(SPEECH, 2_000L))
            assertNull(detector.feed(QUIET, 3_500L))
        }
    }

    @Test
    fun endsWhenNothingIsSaid() {
        val detector = SilenceEndpointDetector(silenceTimeoutMillis = 4_000L)

        val decision = detector.feed(QUIET, 20_000L)

        assertEquals(CaptureEndReason.NO_SPEECH_TIMEOUT to 10_000L, decision)
    }

    @Test
    fun endsAtTheMaximumLengthEvenWhileSpeaking() {
        val detector = SilenceEndpointDetector(silenceTimeoutMillis = 4_000L)
        var decision: Pair<CaptureEndReason, Long>? = null

        while (decision == null) {
            decision = detector.feed(SPEECH, 2_000L) ?: detector.feed(QUIET, 1_000L)
        }

        assertEquals(CaptureEndReason.MAX_DURATION_REACHED to 120_000L, decision)
    }

    @Test
    fun withStopOnSilenceOffOnlyTheMaximumLengthApplies() {
        val detector = SilenceEndpointDetector(silenceTimeoutMillis = null)

        val decision = detector.feed(QUIET, 130_000L)

        assertEquals(CaptureEndReason.MAX_DURATION_REACHED to 120_000L, decision)
    }

    @Test
    fun steadyRoadNoiseIsNotSpeech() {
        val detector = SilenceEndpointDetector(silenceTimeoutMillis = 4_000L)

        // The recorder's first reading is always zero.
        assertNull(detector.onAudioLevel(0f, 0L))
        val decision = detector.feed(0.6f, 20_000L)

        assertEquals(CaptureEndReason.NO_SPEECH_TIMEOUT to 10_000L, decision)
    }

    @Test
    fun noiseThatStartsDuringARecordingIsEventuallyTreatedAsBackground() {
        val detector = SilenceEndpointDetector(silenceTimeoutMillis = 4_000L)
        assertNull(detector.feed(QUIET, 1_000L))
        assertNull(detector.feed(SPEECH, 1_000L))

        val decision = detector.feed(0.5f, 60_000L)

        assertEquals(CaptureEndReason.SILENCE_DETECTED, decision?.first)
        assertTrue(decision!!.second < 40_000L)
        assertTrue(detector.noiseFloor > QUIET)
    }

    @Test
    fun aShortBuzzSuchAsTheVibrationCueIsNotSpeech() {
        val detector = SilenceEndpointDetector(silenceTimeoutMillis = 4_000L)
        assertNull(detector.feed(QUIET, 500L))
        assertNull(detector.feed(SPEECH, 200L))

        val decision = detector.feed(QUIET, 20_000L)

        assertEquals(CaptureEndReason.NO_SPEECH_TIMEOUT, decision?.first)
    }

    @Test
    fun speechThatStartsImmediatelyIsRecognisedAfterTheFirstPause() {
        val detector = SilenceEndpointDetector(silenceTimeoutMillis = 2_000L)
        assertNull(detector.feed(0.7f, 1_000L))
        assertNull(detector.feed(QUIET, 300L))
        assertNull(detector.feed(0.7f, 1_000L))

        val decision = detector.feed(QUIET, 10_000L)

        assertEquals(CaptureEndReason.SILENCE_DETECTED, decision?.first)
    }
}
