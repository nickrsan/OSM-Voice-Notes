package org.osm.voicenotes.android.capture

import android.content.Context
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.osm.voicenotes.core.platform.AndroidAudioFileSpeechTranscriber
import org.osm.voicenotes.core.platform.PIPE_CAPACITY_BYTES
import org.osm.voicenotes.core.platform.PcmAudio
import org.osm.voicenotes.core.platform.PcmDecoder
import org.osm.voicenotes.core.platform.SpeechSessionResult
import org.osm.voicenotes.core.platform.SpeechSessionRunner
import org.osm.voicenotes.core.platform.TRAILING_SILENCE_BYTES
import org.osm.voicenotes.core.platform.TranscriptionResult
import org.osm.voicenotes.core.platform.downmixToMono
import org.osm.voicenotes.core.platform.estimatePipeProgress
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The continuation, watchdog and error rules around Android's recognizer, with it replaced. */
@RunWith(RobolectricTestRunner::class)
class AudioFileSpeechTranscriberTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** Ten seconds of 16 kHz audio. */
    private val audio = PcmAudio(ByteArray(320_000), 16_000)

    private class ScriptedRunner(
        private val results: List<SpeechSessionResult>,
        override val isAvailable: Boolean = true
    ) : SpeechSessionRunner {
        val offsets = mutableListOf<Int>()
        val timeouts = mutableListOf<Long>()

        override suspend fun recognize(audio: PcmAudio, fromByte: Int, timeoutMillis: Long): SpeechSessionResult {
            offsets.add(fromByte)
            timeouts.add(timeoutMillis)
            return results[offsets.lastIndex]
        }
    }

    private fun transcriber(
        runner: SpeechSessionRunner,
        sdkVersion: Int = 35,
        decoder: PcmDecoder = PcmDecoder { audio }
    ) = AndroidAudioFileSpeechTranscriber(context, decoder, runner, sdkVersion)

    private fun session(
        vararg segments: String,
        consumed: Int = 320_000,
        errorCode: Int? = null,
        timedOut: Boolean = false,
        wasAudioRead: Boolean = true
    ) = SpeechSessionResult(segments.toList(), consumed, errorCode, timedOut, wasAudioRead)

    @Test
    fun joinsTheSegmentsOfOneSession() = runTest {
        val runner = ScriptedRunner(listOf(session("there is a bench", "next to the path")))

        val result = transcriber(runner).transcribeAudioFile("note.m4a")

        assertEquals(TranscriptionResult.Success("there is a bench next to the path"), result)
        // Twice ten seconds of audio plus fifteen seconds.
        assertEquals(listOf(35_000L), runner.timeouts)
    }

    @Test
    fun continuesWithTheRestWhenTheRecognizerStopsEarly() = runTest {
        val runner = ScriptedRunner(
            listOf(session("first part", consumed = 100_000), session("second part"))
        )

        val result = transcriber(runner).transcribeAudioFile("note.m4a")

        assertEquals(TranscriptionResult.Success("first part second part"), result)
        assertEquals(listOf(0, 100_000), runner.offsets)
    }

    @Test
    fun stopsWhenASessionMakesNoProgress() = runTest {
        val runner = ScriptedRunner(listOf(session(consumed = 0)))

        assertEquals(TranscriptionResult.NoSpeech, transcriber(runner).transcribeAudioFile("note.m4a"))
        assertEquals(1, runner.offsets.size)
    }

    @Test
    fun aStretchWithoutWordsIsNotAnErrorAndLaterSpeechIsStillFound() = runTest {
        val runner = ScriptedRunner(
            listOf(
                session(consumed = 160_000, errorCode = SpeechRecognizer.ERROR_SPEECH_TIMEOUT),
                session("after the pause")
            )
        )

        val result = transcriber(runner).transcribeAudioFile("note.m4a")

        assertEquals(TranscriptionResult.Success("after the pause"), result)
    }

    @Test
    fun noMatchForTheWholeFileIsNoSpeech() = runTest {
        val runner = ScriptedRunner(listOf(session(errorCode = SpeechRecognizer.ERROR_NO_MATCH)))

        assertEquals(TranscriptionResult.NoSpeech, transcriber(runner).transcribeAudioFile("note.m4a"))
    }

    @Test
    fun textIsRejectedWhenTheRecognizerNeverReadTheRecording() = runTest {
        // A recognizer that ignores the file would have listened to the live microphone instead.
        val runner = ScriptedRunner(listOf(session("something said just now", consumed = 0, wasAudioRead = false)))

        val result = assertIs<TranscriptionResult.Failed>(transcriber(runner).transcribeAudioFile("note.m4a"))

        assertContains(result.reason, "does not accept recorded audio")
        assertFalse(result.isRetryable)
    }

    @Test
    fun recognizerErrorsAreReportedWithTheirCode() = runTest {
        val runner = ScriptedRunner(listOf(session(consumed = 0, errorCode = 13, wasAudioRead = false)))

        val result = assertIs<TranscriptionResult.Failed>(transcriber(runner).transcribeAudioFile("note.m4a"))

        assertContains(result.reason, "not installed")
        assertContains(result.reason, "13")
    }

    @Test
    fun textFoundBeforeAFailureIsKept() = runTest {
        val runner = ScriptedRunner(
            listOf(session("half of it", consumed = 100_000, errorCode = SpeechRecognizer.ERROR_SERVER))
        )

        val result = transcriber(runner).transcribeAudioFile("note.m4a")

        assertEquals(TranscriptionResult.Success("half of it"), result)
    }

    @Test
    fun theWatchdogEndingASessionIsARetryableFailure() = runTest {
        val runner = ScriptedRunner(listOf(session(consumed = 0, timedOut = true)))

        val result = assertIs<TranscriptionResult.Failed>(transcriber(runner).transcribeAudioFile("note.m4a"))

        assertTrue(result.isRetryable)
    }

    @Test
    fun explainsWhyTranscriptionIsImpossible() = runTest {
        val runner = ScriptedRunner(emptyList())

        val tooOld = assertIs<TranscriptionResult.Failed>(
            transcriber(runner, sdkVersion = 32).transcribeAudioFile("note.m4a")
        )
        val noService = assertIs<TranscriptionResult.Failed>(
            transcriber(ScriptedRunner(emptyList(), isAvailable = false)).transcribeAudioFile("note.m4a")
        )
        val unreadable = assertIs<TranscriptionResult.Failed>(
            transcriber(runner, decoder = { throw IOException("corrupt") }).transcribeAudioFile("note.m4a")
        )

        assertContains(tooOld.reason, "Android 13")
        assertContains(noService.reason, "No speech recognition service")
        assertContains(unreadable.reason, "could not be read")
        assertTrue(runner.offsets.isEmpty())
    }

    @Test
    fun anUnreadPipeIsRecognisedEvenForAVeryShortRecording() {
        // Nobody reads: the writer blocks once the pipe is full.
        val unread = estimatePipeProgress(audioBytes = 32_000, fromByte = 0, bytesWritten = PIPE_CAPACITY_BYTES)

        assertFalse(unread.wasAudioRead)
        assertEquals(0, unread.consumedUpToByte)
    }

    @Test
    fun aFullyWrittenStreamMeansTheWholeRecordingWasRead() {
        for (audioBytes in listOf(32_000, 320_000)) {
            val progress = estimatePipeProgress(audioBytes, 0, audioBytes + TRAILING_SILENCE_BYTES)

            assertTrue(progress.wasAudioRead)
            assertEquals(audioBytes, progress.consumedUpToByte)
        }
    }

    @Test
    fun aSessionThatStoppedEarlyResumesBeforeAnythingItMayNotHaveRead() {
        val progress = estimatePipeProgress(
            audioBytes = 320_000,
            fromByte = 100_000,
            bytesWritten = PIPE_CAPACITY_BYTES + 50_001
        )

        // Rounded down to a whole 16-bit sample.
        assertEquals(150_000, progress.consumedUpToByte)
        assertTrue(progress.wasAudioRead)
    }

    @Test
    fun stereoIsAveragedToMono() {
        // Two frames: (100, 300) and (-200, -400), little-endian.
        val stereo = byteArrayOf(100, 0, 44, 1, 56, -1, 112, -2)

        val mono = downmixToMono(stereo, channelCount = 2)

        // 200 and -300.
        assertContentEquals(byteArrayOf(-56, 0, -44, -2), mono)
        assertContentEquals(stereo, downmixToMono(stereo, channelCount = 1))
    }
}
