# Voice Capture & Assistant Integration (`voice-capture-and-assistant.md`)

See also [`voice-capture.md`](./voice-capture.md) for the complete end-user and developer reference covering:
- Starting a note by voice with *"Hey Google, open Record Note"*, the second launcher icon, and the long-press shortcuts (what a future AppFunctions integration would need is in [`gemini-appfunctions-followup.md`](./gemini-appfunctions-followup.md))
- iOS `AppIntents` / Siri Shortcuts (`iosApp/VoiceNoteAppShortcuts.swift`)
- Android Quick Settings Tile (`VoiceNoteTileService`) and Home Screen Glance Widget (`VoiceNoteGlanceWidget`)
- Simultaneous GPS coordinate locking (`LocationProvider.captureCurrentLocation` + `observeCaptureWindowLocations`) and `.m4a` recording and staging (`CaptureVoiceNoteUseCase`), with transcription from the saved file afterwards (`TranscribeStagedNotesUseCase`).
