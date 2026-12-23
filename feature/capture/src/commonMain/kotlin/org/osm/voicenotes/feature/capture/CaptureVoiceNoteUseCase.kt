package org.osm.voicenotes.feature.capture

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import org.osm.voicenotes.core.database.VoiceNoteRepository
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.TranscriptionStatus
import org.osm.voicenotes.core.model.VoiceHashtagParser
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.platform.CaptureCue
import org.osm.voicenotes.core.platform.CaptureNotificationManager
import org.osm.voicenotes.core.platform.HapticFeedbackController
import org.osm.voicenotes.core.platform.LocationProvider
import org.osm.voicenotes.core.platform.LogRedaction
import org.osm.voicenotes.core.platform.SettingsStorage
import org.osm.voicenotes.core.platform.TranscriptionScheduler
import org.osm.voicenotes.core.platform.VoiceCaptureEngine
import org.osm.voicenotes.core.platform.VoiceCaptureEvent
import kotlin.random.Random

/**
 * Progress states emitted by [CaptureVoiceNoteUseCase] during field voice note capture.
 */
sealed interface CaptureSessionProgress {
    data class AcquiringLocationAndListening(
        val noteId: String,
        val lockedLocation: GeoLocation?
    ) : CaptureSessionProgress

    data class LiveTranscriptionUpdate(
        val noteId: String,
        val partialText: String,
        val audioAmplitude: Float,
        val lockedLocation: GeoLocation?
    ) : CaptureSessionProgress

    /** Audio is being recorded; emitted for every microphone level reading. */
    data class Recording(
        val noteId: String,
        val elapsedMillis: Long,
        val audioLevel: Float,
        val lockedLocation: GeoLocation?
    ) : CaptureSessionProgress

    data class NoteStaged(
        val stagedNote: VoiceNote
    ) : CaptureSessionProgress

    data class CaptureAborted(
        val reason: String
    ) : CaptureSessionProgress
}

/**
 * Domain use case orchestrating the Hybrid Voice Capture pipeline:
 * - **Branch A ([captureAssistantPreTranscribedNote])**: Assistant intent supplies pre-transcribed text;
 *   locks high-accuracy GPS immediately and stages the note without opening the microphone.
 * - **Branch B ([startInteractiveVoiceCapture])**: Locks initial GPS at speech start while continuously
 *   listening for higher-accuracy GPS fixes during the speech window and recording `.m4a` audio.
 *   The recording ends on [stopInteractiveCapture] or when [SilenceEndpointDetector] says so.
 *   The note is staged at once and its text is added later, through [TranscriptionScheduler].
 */
class CaptureVoiceNoteUseCase(
    private val repository: VoiceNoteRepository,
    private val locationProvider: LocationProvider,
    private val voiceCaptureEngine: VoiceCaptureEngine,
    private val notificationManager: CaptureNotificationManager,
    private val hapticController: HapticFeedbackController,
    private val settingsStorage: SettingsStorage,
    private val transcriptionScheduler: TranscriptionScheduler,
    private val clock: Clock = Clock.System
) {

    /** Lets a stop request reach a session whose recorder has not started yet. */
    private class InteractiveSession {
        var isStopRequested = false
    }

    private var activeSession: InteractiveSession? = null

    /** The current position, or null when none can be had. Used before a recording starts. */
    suspend fun currentLocation(): GeoLocation? =
        locationProvider.captureCurrentLocation(settingsStorage.settings.value.gpsTimeoutMillis)
            .onFailure { AppLog.warn("Gps", "No location before recording", it) }
            .getOrNull()

    /**
     * Handles Branch A: an intent that already carries the note text (shared text, or an assistant that supplies it).
     */
    suspend fun captureAssistantPreTranscribedNote(
        preTranscribedText: String,
        captureSource: CaptureSource = CaptureSource.ASSISTANT_WITH_TEXT,
        noteId: String = generateNoteId()
    ): Result<VoiceNote> {
        val cleanedInput = preTranscribedText.trim()
        if (cleanedInput.isEmpty()) {
            AppLog.warn("Capture", "Ignored empty text from $captureSource")
            hapticController.performCue(CaptureCue.CAPTURE_ERROR)
            return Result.failure(IllegalArgumentException("Pre-transcribed assistant text cannot be empty"))
        }

        val startedAt = clock.now()
        val timeoutMillis = settingsStorage.settings.value.gpsTimeoutMillis
        val resolvedLocation = locationProvider.captureCurrentLocation(timeoutMillis)
            .onSuccess {
                logLocationFix(it)
                hapticController.performCue(CaptureCue.LOCATION_LOCKED)
            }
            .onFailure { AppLog.warn("Gps", "No location for the note", it) }
            .getOrElse { GeoLocation.missingLocationPlaceholder(startedAt) }

        val normalizedText = VoiceHashtagParser.normalizeSpokenHashtags(cleanedInput)
        val hashtags = VoiceHashtagParser.extractHashtags(normalizedText)

        val stagedNote = VoiceNote(
            id = noteId,
            capturedLocation = resolvedLocation,
            refinedLatitude = resolvedLocation.latitude,
            refinedLongitude = resolvedLocation.longitude,
            rawTranscription = cleanedInput,
            editedText = normalizedText,
            audioFilePath = null,
            audioDurationMillis = null,
            status = NoteStatus.STAGED_NEEDS_REVIEW,
            captureSource = captureSource,
            extractedHashtags = hashtags,
            createdAt = startedAt,
            updatedAt = clock.now()
        )

        repository.upsertNote(stagedNote)
        logStagedNote(stagedNote)
        hapticController.performCue(CaptureCue.NOTE_STAGED)

        if (settingsStorage.settings.value.postCaptureNotificationEnabled) {
            notificationManager.postNoteStagedNotification(stagedNote)
        }

        return Result.success(stagedNote)
    }

    /**
     * Handles Branch B: Simultaneous high-accuracy GPS lock + `.m4a` audio recording.
     */
    fun startInteractiveVoiceCapture(
        captureSource: CaptureSource,
        noteId: String = generateNoteId()
    ): Flow<CaptureSessionProgress> = channelFlow {
        val sessionStartedAt = clock.now()
        var bestLocation: GeoLocation? = null

        val settings = settingsStorage.settings.value
        val session = InteractiveSession()
        activeSession = session
        val endpointDetector = SilenceEndpointDetector(
            silenceTimeoutMillis = (settings.silenceTimeoutSeconds * 1_000L)
                .takeIf { settings.autoStopOnSilenceEnabled }
        )

        AppLog.info("Capture", "Recording $noteId started from $captureSource")
        hapticController.performCue(CaptureCue.RECORDING_STARTED)
        send(CaptureSessionProgress.AcquiringLocationAndListening(noteId = noteId, lockedLocation = null))

        coroutineScope {
            // 1. Immediately request initial high-accuracy GPS fix at the start of the voice command
            val initialLocationJob = launch {
                val timeoutMillis = settingsStorage.settings.value.gpsTimeoutMillis
                val initialFix = locationProvider.captureCurrentLocation(timeoutMillis)
                    .onSuccess { logLocationFix(it) }
                    .onFailure { AppLog.warn("Gps", "No initial location fix", it) }
                    .getOrNull()
                if (initialFix != null) {
                    bestLocation = selectBetterLocation(bestLocation, initialFix)
                    hapticController.performCue(CaptureCue.LOCATION_LOCKED)
                    send(
                        CaptureSessionProgress.AcquiringLocationAndListening(
                            noteId = noteId,
                            lockedLocation = bestLocation
                        )
                    )
                }
            }

            // 2. Continuously monitor for improved GPS accuracy fixes throughout the capture window
            val windowLocationJob = launch {
                locationProvider.observeCaptureWindowLocations().collect { candidateFix ->
                    val updatedBest = selectBetterLocation(bestLocation, candidateFix)
                    if (updatedBest != bestLocation) {
                        bestLocation = updatedBest
                    }
                }
            }

            // Let the start tone finish, so that it is not part of the recording.
            if (settings.captureSoundCuesEnabled) delay(START_TONE_MILLIS)

            // 3. Collect audio recording events until the terminal event
            voiceCaptureEngine.startCaptureSession(noteId)
                .transformWhile { event ->
                    emit(event)
                    event !is VoiceCaptureEvent.Completed && event !is VoiceCaptureEvent.Error
                }
                .collect { event ->
                    when (event) {
                        is VoiceCaptureEvent.ListeningStarted -> {
                            send(
                                CaptureSessionProgress.AcquiringLocationAndListening(
                                    noteId = noteId,
                                    lockedLocation = bestLocation
                                )
                            )
                            // The user tapped stop while the start tone was still playing.
                            if (session.isStopRequested) voiceCaptureEngine.stopCaptureSession()
                        }

                        is VoiceCaptureEvent.AudioLevel -> {
                            send(
                                CaptureSessionProgress.Recording(
                                    noteId = noteId,
                                    elapsedMillis = event.elapsedMillis,
                                    audioLevel = event.normalizedLevel,
                                    lockedLocation = bestLocation
                                )
                            )
                            val endReason = endpointDetector.onAudioLevel(event.normalizedLevel, event.elapsedMillis)
                            if (endReason != null && !session.isStopRequested) {
                                session.isStopRequested = true
                                AppLog.info(
                                    "Capture",
                                    "Recording $noteId ends: $endReason after ${event.elapsedMillis}ms " +
                                        "(noise floor ${endpointDetector.noiseFloor}, " +
                                        "speech threshold ${endpointDetector.speechThreshold})"
                                )
                                voiceCaptureEngine.stopCaptureSession()
                            }
                        }

                        is VoiceCaptureEvent.PartialTranscription -> {
                            send(
                                CaptureSessionProgress.LiveTranscriptionUpdate(
                                    noteId = noteId,
                                    partialText = VoiceHashtagParser.normalizeSpokenHashtags(event.text),
                                    audioAmplitude = event.audioAmplitude,
                                    lockedLocation = bestLocation
                                )
                            )
                        }

                        is VoiceCaptureEvent.Completed -> {
                            initialLocationJob.join()
                            windowLocationJob.cancel()

                            val finalLocation = bestLocation
                                ?: GeoLocation.missingLocationPlaceholder(sessionStartedAt)

                            val rawText = event.finalTranscription.trim()
                            val hasValidAudio = !event.audioFilePath.isNullOrBlank() && event.durationMillis >= 1_000L
                            AppLog.info(
                                "Capture",
                                "Recording $noteId finished after ${event.durationMillis}ms, usable audio: $hasValidAudio, " +
                                    "text: ${LogRedaction.noteText(rawText)}"
                            )

                            if (rawText.isEmpty() && !hasValidAudio) {
                                AppLog.warn("Capture", "Recording $noteId aborted: no speech and audio too short")
                                event.audioFilePath?.let { voiceCaptureEngine.deleteAudioFile(it) }
                                hapticController.performCue(CaptureCue.CAPTURE_ERROR)
                                send(
                                    CaptureSessionProgress.CaptureAborted(
                                        reason = "No speech detected and audio recording was too short."
                                    )
                                )
                                return@collect
                            }

                            val resolvedEditedText = VoiceHashtagParser.normalizeSpokenHashtags(rawText)

                            val stagedNote = VoiceNote(
                                id = noteId,
                                capturedLocation = finalLocation,
                                refinedLatitude = finalLocation.latitude,
                                refinedLongitude = finalLocation.longitude,
                                rawTranscription = rawText,
                                editedText = resolvedEditedText,
                                audioFilePath = event.audioFilePath,
                                audioDurationMillis = event.durationMillis,
                                status = NoteStatus.STAGED_NEEDS_REVIEW,
                                captureSource = captureSource,
                                extractedHashtags = VoiceHashtagParser.extractHashtags(resolvedEditedText),
                                createdAt = sessionStartedAt,
                                updatedAt = clock.now(),
                                transcriptionStatus = transcriptionStatusFor(rawText, event.audioFilePath)
                            )

                            repository.upsertNote(stagedNote)
                            logStagedNote(stagedNote)
                            queueTranscription(stagedNote)
                            hapticController.performCue(CaptureCue.NOTE_STAGED)
                            if (settingsStorage.settings.value.postCaptureNotificationEnabled) {
                                notificationManager.postNoteStagedNotification(stagedNote)
                            }
                            send(CaptureSessionProgress.NoteStaged(stagedNote))
                        }

                        is VoiceCaptureEvent.Error -> {
                            initialLocationJob.join()
                            windowLocationJob.cancel()

                            val partial = event.partialText?.trim().orEmpty()
                            val hasRecordedAudio = !event.audioFilePath.isNullOrBlank() && event.durationMillis >= 1_000L
                            AppLog.warn(
                                "Capture",
                                "Recording $noteId ended with an error after ${event.durationMillis}ms: ${event.reason}"
                            )

                            // Edge case: noisy environment where STT fails (e.g., ERROR_NO_MATCH),
                            // but raw audio (>1s) or partial text was captured. Stage the note so observation is never lost.
                            if (partial.isNotEmpty() || hasRecordedAudio) {
                                val finalLocation = bestLocation
                                    ?: GeoLocation.missingLocationPlaceholder(sessionStartedAt)
                                val editedText = VoiceHashtagParser.normalizeSpokenHashtags(partial)

                                val stagedNote = VoiceNote(
                                    id = noteId,
                                    capturedLocation = finalLocation,
                                    refinedLatitude = finalLocation.latitude,
                                    refinedLongitude = finalLocation.longitude,
                                    rawTranscription = partial,
                                    editedText = editedText,
                                    audioFilePath = event.audioFilePath,
                                    audioDurationMillis = event.durationMillis.takeIf { it > 0L },
                                    status = NoteStatus.STAGED_NEEDS_REVIEW,
                                    captureSource = captureSource,
                                    extractedHashtags = VoiceHashtagParser.extractHashtags(editedText),
                                    createdAt = sessionStartedAt,
                                    updatedAt = clock.now(),
                                    transcriptionStatus = transcriptionStatusFor(partial, event.audioFilePath)
                                )

                                repository.upsertNote(stagedNote)
                                logStagedNote(stagedNote)
                                queueTranscription(stagedNote)
                                hapticController.performCue(CaptureCue.NOTE_STAGED)
                                if (settingsStorage.settings.value.postCaptureNotificationEnabled) {
                                    notificationManager.postNoteStagedNotification(stagedNote)
                                }
                                send(CaptureSessionProgress.NoteStaged(stagedNote))
                            } else {
                                event.audioFilePath?.let { voiceCaptureEngine.deleteAudioFile(it) }
                                hapticController.performCue(CaptureCue.CAPTURE_ERROR)
                                send(CaptureSessionProgress.CaptureAborted(reason = event.reason))
                            }
                        }
                    }
                }
            initialLocationJob.cancel()
            windowLocationJob.cancel()
        }
    }

    /** Ends the current recording and saves it, at the user's request. */
    suspend fun stopInteractiveCapture() {
        activeSession?.isStopRequested = true
        AppLog.info("Capture", "Recording ends: ${CaptureEndReason.USER_STOPPED}")
        voiceCaptureEngine.stopCaptureSession()
    }

    /** Ends the current recording and throws the audio away. */
    suspend fun cancelInteractiveCapture() {
        AppLog.info("Capture", "Recording cancelled by the user")
        voiceCaptureEngine.cancelCaptureSession()
    }

    /**
     * Retains the location fix with the smallest horizontal error radius (`accuracyMeters`)
     * acquired during the voice capture window.
     */
    private fun selectBetterLocation(currentBest: GeoLocation?, candidate: GeoLocation): GeoLocation {
        if (currentBest == null || currentBest.isMissingFix) return candidate
        if (candidate.isMissingFix) return currentBest
        return if (candidate.accuracyMeters < currentBest.accuracyMeters) candidate else currentBest
    }

    /** Audio without text still needs transcribing; text from the engine is already final. */
    private fun transcriptionStatusFor(text: String, audioFilePath: String?): TranscriptionStatus =
        if (text.isEmpty() && !audioFilePath.isNullOrBlank()) {
            TranscriptionStatus.PENDING
        } else {
            TranscriptionStatus.COMPLETED
        }

    private fun queueTranscription(note: VoiceNote) {
        if (note.transcriptionStatus == TranscriptionStatus.PENDING) {
            transcriptionScheduler.enqueue(note.id)
        }
    }

    /** Records how good a GPS fix was; the position itself follows the redaction setting. */
    private fun logLocationFix(location: GeoLocation) {
        AppLog.info(
            "Gps",
            "Fix ±${location.accuracyMeters.toInt()}m at " +
                LogRedaction.coordinates(location.latitude, location.longitude)
        )
    }

    private fun logStagedNote(note: VoiceNote) {
        AppLog.info(
            "Capture",
            "Note ${note.id} staged (missing GPS: ${note.capturedLocation.isMissingFix}): " +
                LogRedaction.noteText(note.editedText)
        )
    }

    private fun generateNoteId(): String {
        val timestamp = clock.now().toEpochMilliseconds()
        val randomSuffix = Random.nextInt(1000, 9999)
        return "note_${timestamp}_$randomSuffix"
    }

    private companion object {
        /** A little longer than the start tone itself. */
        const val START_TONE_MILLIS = 250L
    }
}
