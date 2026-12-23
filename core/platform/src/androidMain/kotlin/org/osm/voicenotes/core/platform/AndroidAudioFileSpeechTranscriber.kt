package org.osm.voicenotes.core.platform

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.coroutines.resume

/**
 * What one recognizer session made of the audio.
 *
 * @param segments recognised phrases, in order.
 * @param consumedUpToByte how far into the audio the recognizer probably got.
 * @param errorCode a `SpeechRecognizer.ERROR_*` code if the session ended with one.
 * @param timedOut the watchdog had to end the session.
 * @param wasAudioRead false if the recognizer evidently never read the supplied audio, which means
 * any text it returned came from somewhere else (for example the live microphone).
 */
data class SpeechSessionResult(
    val segments: List<String>,
    val consumedUpToByte: Int,
    val errorCode: Int? = null,
    val timedOut: Boolean = false,
    val wasAudioRead: Boolean = true
)

/** Default size of a Linux pipe buffer, about two seconds of 16 kHz audio. */
const val PIPE_CAPACITY_BYTES = 65_536

/**
 * Silence sent after every recording. It is slightly longer than the pipe can hold, so that even a
 * very short recording only goes through completely if the recognizer is really reading it.
 */
const val TRAILING_SILENCE_BYTES = PIPE_CAPACITY_BYTES + 4_096

/** How far a recognizer got, judged by how much could be written into the pipe. */
data class PipeProgress(val consumedUpToByte: Int, val wasAudioRead: Boolean)

/**
 * @param audioBytes length of the whole recording.
 * @param fromByte where in the recording this session started.
 * @param bytesWritten everything that went into the pipe, including trailing silence.
 */
fun estimatePipeProgress(audioBytes: Int, fromByte: Int, bytesWritten: Int): PipeProgress {
    // Whatever may still sit in the pipe has been written but not yet read by the recognizer.
    val certainlyRead = (bytesWritten - PIPE_CAPACITY_BYTES).coerceAtLeast(0)
    val consumed = minOf(audioBytes, fromByte + certainlyRead)
    return PipeProgress(
        consumedUpToByte = consumed - consumed % PcmAudio.BYTES_PER_SAMPLE,
        // An unread pipe accepts exactly its capacity and then blocks the writer.
        wasAudioRead = bytesWritten > PIPE_CAPACITY_BYTES
    )
}

/** Runs a single recognizer session over part of a recording. */
interface SpeechSessionRunner {
    /** False when the phone has no speech recognition service at all. */
    val isAvailable: Boolean

    suspend fun recognize(audio: PcmAudio, fromByte: Int, timeoutMillis: Long): SpeechSessionResult
}

/**
 * [SpeechTranscriber] that streams a saved recording into Android's `SpeechRecognizer`
 * (Android 13+). If a session ends before the audio does, another one continues with the rest.
 */
class AndroidAudioFileSpeechTranscriber(
    context: Context,
    private val decoder: PcmDecoder = M4aPcmDecoder(),
    private val sessionRunner: SpeechSessionRunner = RecognizerSpeechSessionRunner(context),
    private val sdkVersion: Int = Build.VERSION.SDK_INT
) : SpeechTranscriber {

    override suspend fun transcribeAudioFile(audioFilePath: String): TranscriptionResult {
        if (sdkVersion < Build.VERSION_CODES.TIRAMISU) {
            return failed("Transcribing a recording needs Android 13 or later.", isRetryable = false)
        }
        if (!sessionRunner.isAvailable) {
            return failed("No speech recognition service is available on this phone.", isRetryable = false)
        }

        val audio = try {
            withContext(Dispatchers.IO) { decoder.decode(File(audioFilePath)) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            AppLog.warn(TAG, "Unable to decode the recording", error)
            return failed("The recording could not be read.", isRetryable = false)
        }
        if (audio.bytes.isEmpty()) return TranscriptionResult.NoSpeech

        return recognizeAll(audio)
    }

    private suspend fun recognizeAll(audio: PcmAudio): TranscriptionResult {
        val segments = mutableListOf<String>()
        var offset = 0
        var failure: TranscriptionResult.Failed? = null

        for (sessionNumber in 1..MAX_SESSIONS) {
            val remainingMillis = audio.durationMillis * (audio.bytes.size - offset) / audio.bytes.size
            val result = sessionRunner.recognize(audio, offset, remainingMillis * 2 + WATCHDOG_MARGIN_MILLIS)
            AppLog.info(
                TAG,
                "Session $sessionNumber: from byte $offset to about ${result.consumedUpToByte} of ${audio.bytes.size}, " +
                    "${result.segments.size} segment(s), error ${result.errorCode}, timed out ${result.timedOut}, " +
                    "audio read ${result.wasAudioRead}"
            )

            // A stretch without words is not a failure of the recognizer.
            val isSilentStretch = result.errorCode == SpeechRecognizer.ERROR_NO_MATCH ||
                result.errorCode == SpeechRecognizer.ERROR_SPEECH_TIMEOUT

            if (!result.wasAudioRead && (result.errorCode == null || isSilentStretch)) {
                // Never attach text that did not come from the recording.
                return failed("This phone's speech recognizer does not accept recorded audio.", isRetryable = false)
            }
            segments.addAll(result.segments)

            if (result.errorCode != null && !isSilentStretch) {
                failure = describeError(result.errorCode)
                break
            }
            if (result.timedOut) {
                failure = failed("Speech recognition took too long.", isRetryable = true)
                break
            }
            val isFinished = result.consumedUpToByte >= audio.bytes.size
            val madeNoProgress = result.consumedUpToByte <= offset
            if (isFinished || madeNoProgress) break
            offset = result.consumedUpToByte
        }

        val text = segments.joinToString(" ").trim()
        return when {
            text.isNotEmpty() -> TranscriptionResult.Success(text)
            else -> failure ?: TranscriptionResult.NoSpeech
        }
    }

    private fun describeError(errorCode: Int): TranscriptionResult.Failed = when (errorCode) {
        ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE -> failed(
            "Offline speech recognition for your phone's language is not installed (error $errorCode).",
            isRetryable = errorCode == ERROR_LANGUAGE_UNAVAILABLE
        )

        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            failed("The microphone permission is needed to transcribe (error $errorCode).", isRetryable = true)

        else -> failed("Speech recognition failed (error $errorCode).", isRetryable = true)
    }

    private fun failed(reason: String, isRetryable: Boolean) = TranscriptionResult.Failed(reason, isRetryable)

    private companion object {
        const val TAG = "Speech"

        /** Added to twice the audio length before the watchdog gives up on a session. */
        const val WATCHDOG_MARGIN_MILLIS = 15_000L
        const val MAX_SESSIONS = 20

        // Added in API 31; repeated here so that the class loads on older versions.
        const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        const val ERROR_LANGUAGE_UNAVAILABLE = 13
    }
}

/**
 * [SpeechSessionRunner] backed by `SpeechRecognizer`, preferring the on-device recognizer. The
 * audio is written into a pipe that is handed to the recognizer with `EXTRA_AUDIO_SOURCE`.
 */
class RecognizerSpeechSessionRunner(context: Context) : SpeechSessionRunner {

    private val appContext = context.applicationContext

    override val isAvailable: Boolean
        get() = isOnDeviceAvailable() || SpeechRecognizer.isRecognitionAvailable(appContext)

    private fun isOnDeviceAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)

    /** Only called on Android 13+, which [AndroidAudioFileSpeechTranscriber] checks. */
    @SuppressLint("NewApi")
    override suspend fun recognize(audio: PcmAudio, fromByte: Int, timeoutMillis: Long): SpeechSessionResult =
        // SpeechRecognizer may only be used from the main thread.
        withContext(Dispatchers.Main) {
            val (readEnd, writeEnd) = ParcelFileDescriptor.createPipe()
            val bytesWritten = AtomicInteger(0)
            writeAudio(audio, fromByte, writeEnd, bytesWritten)

            val segments = mutableListOf<String>()
            // Partial results arrive by the hundred, so only their number is logged.
            val partialResultCount = AtomicInteger(0)
            var recognizer: SpeechRecognizer? = null
            try {
                val isOnDevice = isOnDeviceAvailable()
                val activeRecognizer = if (isOnDevice) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(appContext)
                }
                recognizer = activeRecognizer
                AppLog.info(TAG, "Using the ${if (isOnDevice) "on-device" else "default"} recognizer")

                val end = withTimeoutOrNull(timeoutMillis) {
                    listen(activeRecognizer, recognitionIntent(readEnd, audio.sampleRate), segments, partialResultCount)
                }
                AppLog.info(TAG, "Received ${partialResultCount.get()} partial result(s)")
                val progress = estimatePipeProgress(audio.bytes.size, fromByte, bytesWritten.get())
                SpeechSessionResult(
                    segments = segments.toList(),
                    consumedUpToByte = progress.consumedUpToByte,
                    errorCode = end?.errorCode,
                    timedOut = end == null,
                    wasAudioRead = progress.wasAudioRead
                )
            } finally {
                runCatching { recognizer?.destroy() }
                    .onFailure { AppLog.warn(TAG, "Unable to destroy the speech recognizer", it) }
                // Closing our end also releases the writer thread if nobody is reading.
                runCatching { readEnd.close() }
                    .onFailure { AppLog.warn(TAG, "Unable to close the audio pipe", it) }
            }
        }

    private fun writeAudio(audio: PcmAudio, fromByte: Int, writeEnd: ParcelFileDescriptor, written: AtomicInteger) {
        thread(name = "osm-transcription-audio", isDaemon = true) {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { output ->
                    var offset = fromByte
                    while (offset < audio.bytes.size) {
                        val length = minOf(CHUNK_BYTES, audio.bytes.size - offset)
                        output.write(audio.bytes, offset, length)
                        written.addAndGet(length)
                        offset += length
                    }
                    val silence = ByteArray(CHUNK_BYTES)
                    var silenceLeft = TRAILING_SILENCE_BYTES
                    while (silenceLeft > 0) {
                        val length = minOf(CHUNK_BYTES, silenceLeft)
                        output.write(silence, 0, length)
                        written.addAndGet(length)
                        silenceLeft -= length
                    }
                }
            }.onFailure {
                // Expected when the recognizer stops reading before the end.
                AppLog.info(TAG, "Audio pipe closed after ${written.get()} bytes: ${it.message}")
            }
        }
    }

    @SuppressLint("NewApi")
    private fun recognitionIntent(audioSource: ParcelFileDescriptor, sampleRate: Int) =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audioSource)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, sampleRate)
            // One session for the whole file, not just up to the first pause.
            putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
        }

    /** How a session ended; a null error code means it ended normally. */
    private class SessionEnd(val errorCode: Int?)

    private suspend fun listen(
        recognizer: SpeechRecognizer,
        intent: Intent,
        segments: MutableList<String>,
        partialResultCount: AtomicInteger
    ): SessionEnd = suspendCancellableCoroutine { continuation ->
        fun finish(errorCode: Int?) {
            if (continuation.isActive) continuation.resume(SessionEnd(errorCode))
        }

        fun collect(results: Bundle?) {
            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let(segments::add)
        }

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = AppLog.info(TAG, "onReadyForSpeech")
            override fun onBeginningOfSpeech() = AppLog.info(TAG, "onBeginningOfSpeech")
            override fun onEndOfSpeech() = AppLog.info(TAG, "onEndOfSpeech")

            // Level and buffer callbacks arrive many times a second and are not logged.
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                partialResultCount.incrementAndGet()
            }

            override fun onEvent(eventType: Int, params: Bundle?) = AppLog.info(TAG, "onEvent $eventType")

            override fun onResults(results: Bundle?) {
                AppLog.info(TAG, "onResults")
                collect(results)
                finish(errorCode = null)
            }

            override fun onSegmentResults(segmentResults: Bundle) {
                AppLog.info(TAG, "onSegmentResults")
                collect(segmentResults)
            }

            override fun onEndOfSegmentedSession() {
                AppLog.info(TAG, "onEndOfSegmentedSession")
                finish(errorCode = null)
            }

            override fun onError(error: Int) {
                AppLog.warn(TAG, "SpeechRecognizer error code $error")
                finish(error)
            }
        })
        recognizer.startListening(intent)
    }

    private companion object {
        const val TAG = "Speech"
        const val CHUNK_BYTES = 4_096
    }
}
