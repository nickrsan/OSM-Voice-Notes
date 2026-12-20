# Hybrid Voice Capture & Voice Assistant Integration

### End-User Guide: Capturing OpenStreetMap Voice Notes Hands-Free

You can capture geo-located OpenStreetMap Voice Notes while walking, cycling, or driving using four hands-free triggers:

1. **Google Assistant / Gemini Voice Command**:
   - Say: *"OK Google, capture an OpenStreetMap Voice Note"* or *"OK Google, create a note in OSM Voice Notes: Missing crosswalk on Main Street"*.
   - If your voice assistant passes the transcribed text directly, the app immediately locks your high-accuracy GPS coordinates, stages the note locally, and vibrates twice (`NOTE_STAGED`) without interrupting your navigation.
   - If launched without pre-transcribed text, the high-contrast **Voice Capture Overlay** opens automatically over the lock screen, locks your GPS coordinates, records compressed `.m4a` audio, and transcribes your speech live.
2. **Android Quick Settings Tile (`OSM Voice Note`)**:
   - Swipe down the notification shade and tap **OSM Voice Note** to launch the capture overlay with one tap.
3. **Home Screen Widget (`VoiceNoteGlanceWidget`)**:
   - Tap **Mic: Capture Voice Note** on your home screen or lock screen widget.
4. **Spoken Hashtags**:
   - Say *"hashtag wheelchair"* or *"hashtag streetlamp"* while speaking; the app automatically normalizes spoken tags into `#wheelchair` and `#streetlamp`.

---

### Developer Guide: `:feature:capture` & `:core:platform`

#### Key Interfaces
- `CaptureVoiceNoteUseCase`:
  - `captureAssistantPreTranscribedNote(preTranscribedText, captureSource, noteId)`: Acquires GPS via `LocationProvider.captureCurrentLocation()`, normalizes hashtags, persists a `VoiceNote` with `status = STAGED_NEEDS_REVIEW`, and posts an optional notification via `CaptureNotificationManager`.
  - `startInteractiveVoiceCapture(captureSource, noteId)`: Starts `LocationProvider.captureCurrentLocation()` and `LocationProvider.observeCaptureWindowLocations()` in parallel with `VoiceCaptureEngine.startCaptureSession(noteId)`, retaining the GPS fix with the smallest `accuracyMeters` captured during the speech window.
- `VoiceCaptureIntentParser`:
  - Extracts `note_text`, `Intent.EXTRA_TEXT`, or `thing.name` from incoming Android App Actions (`shortcuts.xml`) and resolves the appropriate `CaptureSource`.
