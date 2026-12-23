# OpenStreetMap Voice Notes — Architecture & Data Layer

### Overview
OpenStreetMap Voice Notes is a **Compose Multiplatform (CMP)** application targeting **Android** and **iOS** that lets mappers and everyday commuters capture geo-located voice notes hands-free, stage both raw audio (`.m4a`) and speech transcriptions locally with high-accuracy GPS coordinates, and review/refine each note on an interactive MapLibre map before uploading to OpenStreetMap under their own OSM account.

---

### Module Topology (Vertical Feature Modules)

The codebase uses Gradle convention plugins (`build-logic`) to maintain strict encapsulation across vertical feature and core modules:

- **`:androidApp`**: Android application shell, `VoiceCaptureActivity` (transparent overlay, also the "Record Note" launcher alias), `AppShortcutPublisher` (long-press shortcuts), `VoiceNoteTileService` (Quick Settings Tile), `VoiceNoteGlanceWidget` (Home Screen Widget), and `NoteUploadWorker` (`WorkManager`).
- **`:iosApp`**: iOS application entry point and `AppIntents` / Siri Shortcuts bridge (`VoiceNoteAppShortcuts.swift`).
- **`:composeApp`**: Shared navigation host, dependency container (`AppContainer`), and top-level Compose application shell (`App()`).
- **`:core:model`**: Pure Kotlin Multiplatform domain entities (`VoiceNote`, `GeoLocation` / `Coordinates`, `NoteStatus`, `CaptureSource`, `GpsConfidence`, `NearbyOsmNote`, `OsmUserProfile`, `OsmEnvironment`, `AppSettings`, `VoiceHashtagParser`).
- **`:core:database`**: Room KMP persistence layer (`AppDatabase`, `VoiceNoteEntity`, `VoiceNoteDao`, `VoiceNoteRepository`) backed by `BundledSQLiteDriver`.
- **`:core:platform`**: Platform contracts and `expect`/`actual` implementations for `LocationProvider`, `VoiceCaptureEngine`, `AudioFilePlayer`, `CaptureNotificationManager`, `SecureAuthStorage`, and `BackgroundSyncScheduler`.
- **`:core:network`**: Ktor client implementation for OpenStreetMap API v0.6 (`OsmNotesApiClient`) and OAuth 2.0 Authorization Code flow with PKCE (`OsmOAuthClient`).
- **`:core:ui`**: Shared Material 3 high-contrast theme, GPS confidence badges, accessible controls, and OpenStreetMap attribution components.
- **`:core:testing`**: Deterministic fakes (`FakeLocationProvider`, `FakeVoiceCaptureEngine`, `FakeAudioFilePlayer`, `FakeOsmNotesApiClient`, `FakeCaptureNotificationManager`, `FakeBackgroundSyncScheduler`, `InMemoryVoiceNoteRepository`) for headless unit and integration tests.
- **`:feature:capture`**: `CaptureVoiceNoteUseCase`, `SilenceEndpointDetector`, `TranscribeStagedNotesUseCase`, `VoiceCaptureViewModel`, and `VoiceCaptureOverlayScreen` (eyes-free field capture mode).
- **`:feature:map`**: `expect`/`actual` `OsmMapView` wrapping MapLibre Native, offline tile cache management, accuracy circles, nearby OSM note markers, and a centred pin that reports its position when the map is panned under it (`PinCameraSync`).
- **`:feature:review`**: `StagedNotesListScreen`, `NoteReviewDetailScreen`, `NoteReviewViewModel`, audio playback scrub bar, duplicate-note warning banner, and accessible 5-meter cardinal pin-nudge buttons.
- **`:feature:auth`**: `OsmAuthViewModel` and `OsmAccountScreen` for OAuth 2.0 PKCE login, Sandbox/Production environment display, and token management.
- **`:feature:settings`**: `SettingsViewModel` and `SettingsScreen` for configuring OSM Sandbox vs. Production, post-capture notifications, offline tile cache limits, and audio retention overrides.

---

### Core Domain & Database Contracts (`:core:model` & `:core:database`)

#### `VoiceNote` Lifecycle States (`NoteStatus`)
1. `CAPTURING`: Active voice recording and high-accuracy GPS acquisition in progress.
2. `STAGED_NEEDS_REVIEW`: Saved locally in Room KMP with coordinates, transcription, and `.m4a` audio file path awaiting user review.
3. `QUEUED_FOR_UPLOAD`: Reviewed and approved by the user; waiting for online sync via `BackgroundSyncScheduler` (`WorkManager` on Android).
4. `UPLOADING`: Actively transmitting to `POST /api/0.6/notes.json` or `POST /api/0.6/notes/{id}/comment.json`.
5. `UPLOADED`: Remote OSM Note ID recorded and local `.m4a` audio file purged from storage.
6. `UPLOAD_FAILED`: Retriable or authentication failure recorded in `lastErrorMessage` while preserving local audio and text.
7. `DISCARDED`: User discarded the staged note and local audio was deleted.

#### Transcription State (`TranscriptionStatus`)
Stored separately from `NoteStatus`, because a note can be reviewed while its text is still pending: `PENDING`, `COMPLETED`, `NO_SPEECH`, `FAILED`. A note without text cannot be uploaded, whatever its state.

```mermaid
graph LR
  Record[Recording ends] --> Pending[PENDING note saved]
  Pending --> Queue[TranscribeStagedNotesUseCase]
  Queue --> Done[COMPLETED]
  Queue --> Silent[NO_SPEECH]
  Queue --> Failed[FAILED]
  Silent -->|Transcribe again| Pending
  Failed -->|Transcribe again| Pending
```

#### Schema Versions
The database is at version 2 (`transcriptionStatus` column, `MIGRATION_1_2` in `Migrations.kt`). There is no destructive fallback: every new version needs a migration, or the app fails to open the database instead of deleting notes. Exported schemas are in `core/database/schemas/`.

#### Database Usage (`VoiceNoteRepository`)
Developers interacting with staged notes should inject `VoiceNoteRepository`:
- `observeActiveNotes()`: Reactive `Flow<List<VoiceNote>>` ordered newest-first, excluding `DISCARDED` notes.
- `upsertNote(note)`: Inserts or updates a staged note.
- `updateRefinedLocation(noteId, refinedLatitude, refinedLongitude)`: Updates the map pin coordinates while preserving the original `capturedLocation` for offset calculation.
- `getNotesByTranscriptionStatus(status)` and `applyTranscriptionResult(noteId, rawTranscription, status)`: the latter fills `editedText` only while it is blank and ignores discarded notes.
- `markUploaded(noteId, uploadedOsmNoteId, clearAudioPath)`: Atomically transitions the note to `UPLOADED` and clears `audioFilePath`.
