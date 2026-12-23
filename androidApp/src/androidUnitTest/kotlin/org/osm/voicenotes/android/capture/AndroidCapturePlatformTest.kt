package org.osm.voicenotes.android.capture

import android.content.Context
import android.media.ToneGenerator
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.osm.voicenotes.core.platform.AndroidHapticFeedbackController
import org.osm.voicenotes.core.platform.AndroidVoiceCaptureEngine
import org.osm.voicenotes.core.platform.CaptureCue
import org.osm.voicenotes.core.platform.VoiceCaptureEvent
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.ShadowToneGenerator
import java.io.File
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The Android recorder and cues, run against Robolectric's `MediaRecorder` and `ToneGenerator`. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AndroidCapturePlatformTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun audioFile(noteId: String) = File(context.filesDir, "staged_voice_notes/$noteId.m4a")

    @Test
    fun reportsLevelsUntilStoppedAndThenCompletesWithTheFile() = runTest {
        val engine = AndroidVoiceCaptureEngine(context)
        val events = mutableListOf<VoiceCaptureEvent>()
        val session = launch { engine.startCaptureSession("note_1").collect { events.add(it) } }
        runCurrent()

        advanceTimeBy(350L)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(3))
        engine.stopCaptureSession()
        advanceUntilIdle()

        assertTrue(session.isCompleted)
        assertEquals(VoiceCaptureEvent.ListeningStarted, events.first())
        assertEquals(3, events.filterIsInstance<VoiceCaptureEvent.AudioLevel>().size)
        val completed = assertIs<VoiceCaptureEvent.Completed>(events.last())
        assertEquals(audioFile("note_1").absolutePath, completed.audioFilePath)
        assertEquals(3_000L, completed.durationMillis)
        assertEquals("", completed.finalTranscription)
    }

    @Test
    fun cancellingDeletesThePartialFileAndCompletesNothing() = runTest {
        val engine = AndroidVoiceCaptureEngine(context)
        val events = mutableListOf<VoiceCaptureEvent>()
        val session = launch { engine.startCaptureSession("note_2").collect { events.add(it) } }
        runCurrent()
        // Robolectric's recorder writes nothing, so stand in for the partial recording.
        audioFile("note_2").writeText("partial audio")

        engine.cancelCaptureSession()
        advanceUntilIdle()

        assertTrue(session.isCompleted)
        assertFalse(audioFile("note_2").exists())
        assertTrue(events.none { it is VoiceCaptureEvent.Completed })
    }

    @Test
    fun startingANewSessionFirstSavesTheRunningOne() = runTest {
        val engine = AndroidVoiceCaptureEngine(context)
        val firstEvents = mutableListOf<VoiceCaptureEvent>()
        launch { engine.startCaptureSession("note_3").collect { firstEvents.add(it) } }
        runCurrent()

        val second = launch { engine.startCaptureSession("note_4").collect { } }
        runCurrent()

        assertIs<VoiceCaptureEvent.Completed>(firstEvents.last())
        engine.cancelCaptureSession()
        advanceUntilIdle()
        assertTrue(second.isCompleted)
    }

    @Test
    fun playsTonesForStartAndStopButNotWhileRecording() {
        val cues = AndroidHapticFeedbackController(context) { true }

        cues.performCue(CaptureCue.RECORDING_STARTED)
        cues.performCue(CaptureCue.LOCATION_LOCKED)
        cues.performCue(CaptureCue.NOTE_STAGED)

        assertEquals(
            listOf(ToneGenerator.TONE_PROP_BEEP, ToneGenerator.TONE_PROP_BEEP2),
            ShadowToneGenerator.getPlayedTones().map { it.type() }
        )
    }

    @Test
    fun playsNoTonesWhenSoundIsSwitchedOff() {
        val cues = AndroidHapticFeedbackController(context) { false }

        cues.performCue(CaptureCue.RECORDING_STARTED)

        assertTrue(ShadowToneGenerator.getPlayedTones().isEmpty())
    }
}
