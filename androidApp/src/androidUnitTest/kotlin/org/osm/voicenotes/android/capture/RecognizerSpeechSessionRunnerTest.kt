package org.osm.voicenotes.android.capture

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.platform.PcmAudio
import org.osm.voicenotes.core.platform.RecognizerSpeechSessionRunner
import org.osm.voicenotes.core.testing.RecordingDiagnosticLogStore
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSpeechRecognizer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What is asked of Android's recognizer and how its callbacks are read, using Robolectric's fake. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RecognizerSpeechSessionRunnerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val audio = PcmAudio(ByteArray(32_000), 16_000)

    @AfterTest
    fun restoreMainDispatcherAndLog() {
        Dispatchers.resetMain()
        AppLog.reset()
    }

    private fun results(text: String) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text, "a worse guess"))
    }

    /** Starts a session and returns it together with the recognizer that serves it. */
    private fun TestScope.startSession(timeoutMillis: Long = 10_000L) =
        async { RecognizerSpeechSessionRunner(context).recognize(audio, 0, timeoutMillis) }.also {
            runCurrent()
            shadowOf(Looper.getMainLooper()).idle()
        }

    @Test
    fun asksForASegmentedSessionOverTheSuppliedAudio() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val session = startSession()
        val recognizer = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())

        val intent: Intent = assertNotNull(recognizer.lastRecognizerIntent)
        assertTrue(intent.hasExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE))
        assertEquals(16_000, intent.getIntExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 0))
        assertEquals(1, intent.getIntExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 0))
        assertEquals(
            RecognizerIntent.EXTRA_AUDIO_SOURCE,
            intent.getStringExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION)
        )

        recognizer.triggerOnResults(results("broken bench"))
        shadowOf(Looper.getMainLooper()).idle()
        val result = session.await()

        assertEquals(listOf("broken bench"), result.segments)
        assertNull(result.errorCode)
    }

    @Test
    fun logsOneSummaryInsteadOfEveryPartialResult() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val log = RecordingDiagnosticLogStore()
        AppLog.install(log)
        val session = startSession()
        val recognizer = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())

        repeat(3) { recognizer.triggerOnPartialResults(results("broken")) }
        recognizer.triggerOnResults(results("broken bench"))
        shadowOf(Looper.getMainLooper()).idle()
        session.await()

        val partialLines = log.entries.filter { it.message.contains("partial", ignoreCase = true) }
        assertEquals(listOf("Received 3 partial result(s)"), partialLines.map { it.message })
    }

    @Test
    fun reportsTheErrorCode() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val session = startSession()

        shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
            .triggerOnError(SpeechRecognizer.ERROR_SERVER)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(SpeechRecognizer.ERROR_SERVER, session.await().errorCode)
    }

    @Test
    fun theWatchdogEndsASilentRecognizer() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val session = startSession(timeoutMillis = 5_000L)

        advanceTimeBy(5_001L)

        val result = session.await()
        assertTrue(result.timedOut)
        assertTrue(result.segments.isEmpty())
    }
}
