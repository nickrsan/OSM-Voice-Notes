package org.osm.voicenotes.feature.capture

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import org.osm.voicenotes.core.database.VoiceNoteRepository
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.VoiceHashtagParser
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.platform.CaptureCue
import org.osm.voicenotes.core.platform.CaptureNotificationManager
import org.osm.voicenotes.core.platform.HapticFeedbackController
import org.osm.voicenotes.core.platform.LocationProvider
import org.osm.voicenotes.core.platform.SettingsStorage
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
 *   listening for higher-accuracy GPS fixes during the speech window and recording `.m4a` audio + live STT.
 */
class CaptureVoiceNoteUseCase(
    private val repository: VoiceNoteRepository,
    private val locationProvider: LocationProvider,
    private val voiceCaptureEngine: VoiceCaptureEngine,
    private val notificationManager: CaptureNotificationManager,
    private val hapticController: HapticFeedbackController,
    private val settingsStorage: SettingsStorage,
    private val clock: Clock = Clock.System
) {

    /**
     * Handles Branch A: Google Assistant / Gemini / Siri intent that already includes transcribed text.
     */
    suspend fun captureAssistantPreTranscribedNote(
        preTranscribedText: String,
        captureSource: CaptureSource = CaptureSource.ASSISTANT_WITH_TEXT,
        noteId: String = generateNoteId()
    ): Result<VoiceNote> {
        val cleanedInput = preTranscribedText.trim()
        if (cleanedInput.isEmpty()) {
            hapticController.performCue(CaptureCue.CAPTURE_ERROR)
            return Result.failure(IllegalArgumentException("Pre-transcribed assistant text cannot be empty"))
        }

        val startedAt = clock.now()
        val timeoutMillis = settingsStorage.settings.value.gpsTimeoutMillis
        val resolvedLocation = locationProvider.captureCurrentLocation(timeoutMillis)
            .onSuccess { hapticController.performCue(CaptureCue.LOCATION_LOCKED) }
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
        hapticController.performCue(CaptureCue.NOTE_STAGED)

        if (settingsStorage.settings.value.postCaptureNotificationEnabled) {
            notificationManager.postNoteStagedNotification(stagedNote)
        }

        return Result.success(stagedNote)
    }

    /**
     * Handles Branch B: Simultaneous high-accuracy GPS lock + `.m4a` audio recording + live SpeechRecognizer.
     */
    fun startInteractiveVoiceCapture(
        captureSource: CaptureSource,
        noteId: String = generateNoteId()
    ): Flow<CaptureSessionProgress> = channelFlow {
        val sessionStartedAt = clock.now()
        var bestLocation: GeoLocation? = null

        hapticController.performCue(CaptureCue.RECORDING_STARTED)
        send(CaptureSessionProgress.AcquiringLocationAndListening(noteId = noteId, lockedLocation = null))

        coroutineScope {
            // 1. Immediately request initial high-accuracy GPS fix at the start of the voice command
            val initialLocationJob = launch {
                val timeoutMillis = settingsStorage.settings.value.gpsTimeoutMillis
                val initialFix = locationProvider.captureCurrentLocation(timeoutMillis).getOrNull()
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

            // 3. Collect simultaneous audio recording + speech recognition events until terminal event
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

                            if (rawText.isEmpty() && !hasValidAudio) {
                                event.audioFilePath?.let { voiceCaptureEngine.deleteAudioFile(it) }
                                hapticController.performCue(CaptureCue.CAPTURE_ERROR)
                                send(
                                    CaptureSessionProgress.CaptureAborted(
                                        reason = "No speech detected and audio recording was too short."
                                    )
                                )
                                return@collect
                            }

                            val resolvedRawTranscript = rawText.ifEmpty { VoiceNote.FALLBACK_AUDIO_ONLY_TEXT }
                            val resolvedEditedText = if (rawText.isNotEmpty()) {
                                VoiceHashtagParser.normalizeSpokenHashtags(rawText)
                            } else {
                                VoiceNote.FALLBACK_AUDIO_ONLY_TEXT
                            }

                            val stagedNote = VoiceNote(
                                id = noteId,
                                capturedLocation = finalLocation,
                                refinedLatitude = finalLocation.latitude,
                                refinedLongitude = finalLocation.longitude,
                                rawTranscription = resolvedRawTranscript,
                                editedText = resolvedEditedText,
                                audioFilePath = event.audioFilePath,
                                audioDurationMillis = event.durationMillis,
                                status = NoteStatus.STAGED_NEEDS_REVIEW,
                                captureSource = captureSource,
                                extractedHashtags = VoiceHashtagParser.extractHashtags(resolvedEditedText),
                                createdAt = sessionStartedAt,
                                updatedAt = clock.now()
                            )

                            repository.upsertNote(stagedNote)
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

                            // Edge case: noisy environment where STT fails (e.g., ERROR_NO_MATCH),
                            // but raw audio (>1s) or partial text was captured. Stage the note so observation is never lost.
                            if (partial.isNotEmpty() || hasRecordedAudio) {
                                val finalLocation = bestLocation
                                    ?: GeoLocation.missingLocationPlaceholder(sessionStartedAt)
                                val rawTranscript = partial.ifEmpty { VoiceNote.FALLBACK_AUDIO_ONLY_TEXT }
                                val editedText = if (partial.isNotEmpty()) {
                                    VoiceHashtagParser.normalizeSpokenHashtags(partial)
                                } else {
                                    VoiceNote.FALLBACK_AUDIO_ONLY_TEXT
                                }

                                val stagedNote = VoiceNote(
                                    id = noteId,
                                    capturedLocation = finalLocation,
                                    refinedLatitude = finalLocation.latitude,
                                    refinedLongitude = finalLocation.longitude,
                                    rawTranscription = rawTranscript,
                                    editedText = editedText,
                                    audioFilePath = event.audioFilePath,
                                    audioDurationMillis = event.durationMillis.takeIf { it > 0L },
                                    status = NoteStatus.STAGED_NEEDS_REVIEW,
                                    captureSource = captureSource,
                                    extractedHashtags = VoiceHashtagParser.extractHashtags(editedText),
                                    createdAt = sessionStartedAt,
                                    updatedAt = clock.now()
                                )

                                repository.upsertNote(stagedNote)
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
            windowLocationJob.cancel()
        }
    }

    suspend fun stopInteractiveCapture() {
        voiceCaptureEngine.stopCaptureSession()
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

    private fun generateNoteId(): String {
        val timestamp = clock.now().toEpochMilliseconds()
        val randomSuffix = Random.nextInt(1000, 9999)
        return "note_${timestamp}_$randomSuffix"
    }
}
