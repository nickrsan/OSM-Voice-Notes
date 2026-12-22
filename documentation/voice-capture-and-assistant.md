# Voice Capture & Assistant Integration (`voice-capture-and-assistant.md`)

See also [`voice-capture.md`](./voice-capture.md) for the complete end-user and developer reference covering:
- Android Google Assistant / Gemini App Actions (`shortcuts.xml` Built-In Intents `actions.intent.CREATE_THING` and `actions.intent.RECORD_AUDIO`)
- iOS `AppIntents` / Siri Shortcuts (`iosApp/VoiceNoteAppShortcuts.swift`)
- Android Quick Settings Tile (`VoiceNoteTileService`) and Home Screen Glance Widget (`VoiceNoteGlanceWidget`)
- Simultaneous GPS coordinate locking (`LocationProvider.captureCurrentLocation` + `observeCaptureWindowLocations`) and `.m4a` recording and staging (`CaptureVoiceNoteUseCase`), with transcription from the saved file afterwards (`TranscribeStagedNotesUseCase`).
