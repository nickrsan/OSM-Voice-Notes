# Hybrid Voice Capture & Voice Assistant Integration

### End-User Guide: Capturing OpenStreetMap Voice Notes Hands-Free

You can capture geo-located OpenStreetMap Voice Notes while walking, cycling, or driving using four hands-free triggers:

1. **Google Assistant / Gemini Voice Command**:
   - Say: *"OK Google, capture an OpenStreetMap Voice Note"* or *"OK Google, create a note in OSM Voice Notes: Missing crosswalk on Main Street"*.
   - If your voice assistant passes the transcribed text directly, the app immediately locks your high-accuracy GPS coordinates, stages the note locally, and vibrates twice (`NOTE_STAGED`) without interrupting your navigation.
   - If launched without pre-transcribed text, the high-contrast **Voice Capture Overlay** opens automatically over the lock screen, locks your GPS coordinates, and records compressed `.m4a` audio.
2. **Android Quick Settings Tile (`OSM Voice Note`)**:
   - Swipe down the notification shade and tap **OSM Voice Note** to launch the capture overlay with one tap.
3. **Home Screen Widget (`VoiceNoteGlanceWidget`)**:
   - Tap **Mic: Capture Voice Note** on your home screen or lock screen widget.
4. **Spoken Hashtags**:
   - Say *"hashtag wheelchair"* or *"hashtag streetlamp"* while speaking; the app automatically normalizes spoken tags into `#wheelchair` and `#streetlamp`.

---

### End-User Guide: While you record

#### Permissions
The first time you record, Android asks for the **microphone** and your **location**, and once for **notifications**.

- Without the microphone nothing can be recorded. The app says so and offers **Open app permissions**.
- Without location the note is still recorded, and you place the pin on the map yourself.
- Notifications are optional.

#### How a recording ends
| You | What happens |
|---|---|
| Tap **Done Speaking** | The note is saved. |
| Stop speaking | The note is saved after 4 seconds of silence. |
| Say nothing | The recording ends after 10 seconds. The audio is still saved. |
| Keep talking | The recording ends at 2 minutes and is saved. |
| Leave the screen or lock the phone | The recording stops and is saved. Recording never continues in the background. |
| Tap **Cancel and discard** | The audio is deleted. |

A recording shorter than 1 second is dropped.

#### Settings
Under **Settings > Recording** you can:

- switch off **Stop when I stop speaking** (then only your tap and the 2-minute limit end a note);
- choose 2 to 10 seconds of silence;
- switch off the start and stop tones. The tones follow your media volume.

In a noisy place, such as a car with the radio on, the app may not notice that you stopped speaking. Tap to stop.

#### Getting the text
The note is saved as soon as the recording ends. Its text is added a little later, from the saved audio, one note at a time. You can start the next recording straight away.

| The note shows | Meaning |
|---|---|
| **Transcribing…** | The text is on its way. If you close the app now, it is finished the next time you open it. |
| Your words | Done. Check them before uploading. |
| **Audio only – no speech recognised** | No words were found. Play the audio and type the text. |
| **Couldn't transcribe** | Something went wrong. The review screen says what. |

On the review screen:

- **Transcribe again** retries a note that has no text.
- Text you type yourself is never replaced.
- **Upload** stays unavailable until the note has text.

Transcription needs **Android 13 or later** and a speech recognition service on the phone. If offline recognition for your language is missing, the note says so; install it in Android's voice input or speech settings, then tap **Transcribe again**.

---

### Developer Guide: `:feature:capture` & `:core:platform`

#### Key Interfaces
- `CaptureVoiceNoteUseCase`:
  - `captureAssistantPreTranscribedNote(preTranscribedText, captureSource, noteId)`: Acquires GPS via `LocationProvider.captureCurrentLocation()`, normalizes hashtags, persists a `VoiceNote` with `status = STAGED_NEEDS_REVIEW`, and posts an optional notification via `CaptureNotificationManager`.
  - `startInteractiveVoiceCapture(captureSource, noteId)`: Starts `LocationProvider.captureCurrentLocation()` and `LocationProvider.observeCaptureWindowLocations()` in parallel with `VoiceCaptureEngine.startCaptureSession(noteId)`, retaining the GPS fix with the smallest `accuracyMeters` captured during the speech window. It feeds every `AudioLevel` event to a `SilenceEndpointDetector` and stops the engine when that returns a `CaptureEndReason`.
  - `stopInteractiveCapture()` saves; `cancelInteractiveCapture()` deletes the audio.
- `VoiceCaptureEngine` (Android: `MediaRecorder`, 16 kHz mono AAC, the only microphone client):
  - `startCaptureSession(noteId)` emits `ListeningStarted`, an `AudioLevel` about every 100 ms, then `Completed` or `Error`. Starting a second session first saves the running one.
  - `stopCaptureSession()` finishes the file; `cancelCaptureSession()` deletes it.
- `SilenceEndpointDetector`: pure Kotlin. Speech is a level at least 0.12 above an adaptive noise floor (and at least 0.35) for 300 ms. The log records the noise floor and threshold at the end of each automatic stop, so the constants can be tuned from exported logs.
- `CapturePermissionController`: asked by `VoiceCaptureViewModel` before an interactive capture. On Android, every activity that records calls `ActivityCapturePermissionController.attach(this)` in `onCreate`.
- `VoiceCaptureViewModel`: call `onCaptureScreenHidden()` from the activity's `onStop` (unless changing configuration). Ask for `quickCaptureViewModel` from `AppContainer` in the quick capture activity, so rotation does not restart the recording.
- Transcription (separate from recording):
  - `CaptureVoiceNoteUseCase` stages an audio note with empty text and `TranscriptionStatus.PENDING`, then calls `TranscriptionScheduler.enqueue(noteId)`.
  - `TranscribeStagedNotesUseCase.transcribeNote` runs one note at a time and writes through `VoiceNoteRepository.applyTranscriptionResult`. `transcribeAllPending()` resumes leftovers; Android calls it once per process when an activity opens.
  - `SpeechTranscriber` is the platform contract. `AndroidAudioFileSpeechTranscriber` decodes the `.m4a` in memory (`M4aPcmDecoder`, no second file) and pipes it to `SpeechRecognizer` with `EXTRA_AUDIO_SOURCE` and a segmented session, preferring the on-device recognizer.
  - If a session ends early, another one continues with the rest of the audio. A watchdog ends a session after twice the audio length plus 15 seconds.
  - Recognizers are allowed to ignore supplied audio. The pipe shows whether the audio was read; if it was not, the result is discarded, because it would have come from the live microphone.
  - Notes without text (`VoiceNote.hasUploadableText`) are refused by `SyncApprovedNotesUseCase`.
- `VoiceCaptureIntentParser`:
  - Extracts `note_text`, `Intent.EXTRA_TEXT`, or `thing.name` from incoming Android App Actions (`shortcuts.xml`) and resolves the appropriate `CaptureSource`.
