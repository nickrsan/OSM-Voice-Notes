---
sessionId: session-261220-172737-1sop
---

# Requirements

### Overview & Goals
Build a **Compose Multiplatform (CMP)** application—targeting **Android first** and structured for **iOS**—that enables mappers and everyday travelers to capture geo-located **OpenStreetMap (OSM) Voice Notes** hands-free while on the move, stage them locally with audio and transcribed text, and review/refine them on an interactive map before uploading to OpenStreetMap under their own OSM account.

### Scope

#### In Scope
- **Compose Multiplatform Architecture**: Shared UI, ViewModels, domain logic, Room KMP persistence, and Ktor networking across Android and iOS, organized into vertical feature modules and core foundational modules.
- **Hybrid Voice Assistant & Quick Capture**:
  - Integration with Android **Google Assistant / Gemini** via App Actions (`shortcuts.xml` Built-in Intents & custom voice shortcuts) for commands like *"OK Google, capture an OpenStreetMap Voice Note"*.
  - Hybrid intent handling: accept pre-transcribed text when provided directly by the voice assistant, or launch an immediate in-app capture overlay that records raw audio alongside on-device Speech-to-Text (`SpeechRecognizer`).
  - **Quick Capture Triggers**: Android Quick Settings Tile (`TileService`), Home Screen Widget (`GlanceAppWidget`), and lock-screen/launcher App Shortcut for one-tap capture.
  - Future-ready iOS `AppIntents` / Siri Shortcuts bridge via `:core:platform`.
- **Simultaneous GPS + Audio + Text Staging**:
  - High-accuracy GPS coordinate capture (latitude, longitude, horizontal accuracy in meters, timestamp) triggered immediately at the moment the voice command begins.
  - Local staging of both the **raw audio recording** (`.m4a`) and **transcribed text** in a local Room KMP database, with automatic deletion of the raw audio file once the note is uploaded to OpenStreetMap.
- **Interactive Review & Map Refinement**:
  - Staged notes queue showing pending, queued, and uploaded notes.
  - Audio playback controls in the review screen so users can listen back to recordings made in noisy outdoor/driving environments.
  - **Interactive MapLibre Map Preview** with a **draggable pin** to correct GPS lag or road offset before uploading, plus offline tile caching around captured coordinates.
  - **Nearby OSM Notes Check**: Automatic query of existing open OSM notes near the captured coordinates during review so users can avoid submitting duplicates or append a comment to an existing note instead.
- **OpenStreetMap OAuth 2.0 & Offline Upload Queue**:
  - In-app OAuth 2.0 Authorization Code flow with PKCE against OpenStreetMap (supporting both the OSM Development Sandbox `master.apis.dev.openstreetmap.org` and Production `www.openstreetmap.org`).
  - Individual review & approval workflow with an **offline upload queue** (`WorkManager` on Android) that automatically uploads approved notes when connectivity is restored and purges staged audio files post-upload.

#### Out of Scope (Initial Release)
- Direct editing of OpenStreetMap vector ways/nodes/tags (this app focuses specifically on the OSM Notes API v0.6, complementary to full editors like Vespucci or StreetComplete).
- Server-side backend owned by this project (the app communicates directly with official OpenStreetMap OAuth2 and API v0.6 endpoints and tile servers).

---

### User Stories
- **US-1 (Hands-Free Voice Capture)**: As a cyclist, pedestrian, or driver, I want to say *"OK Google, capture an OpenStreetMap Voice Note"* (or tap a Quick Settings tile/widget) and speak my observation so that the exact coordinates at that moment, my voice recording, and the transcribed text are saved locally without taking my eyes off the road.
- **US-2 (Notification & Staging)**: As a mapper, I want an optional silent notification after capturing a voice note and a clear list of staged notes when I open the app so that I remember to review and upload my field notes later.
- **US-3 (Audio Verification & Text Editing)**: As a user reviewing a note captured in a windy or noisy environment, I want to play back the original audio recording while editing the transcribed text so that my submitted OSM note is accurate and clear.
- **US-4 (Draggable Pin & Nearby Notes Check)**: As a conscientious OSM contributor, I want to see my staged note on an OpenStreetMap view, drag the pin to the exact building or intersection I meant, and see any existing open OSM notes nearby so that I don't file duplicate notes at the same location.
- **US-5 (Authenticated OSM Upload & Offline Queue)**: As a registered OpenStreetMap user, I want to log in with my OSM account and approve notes individually (even when offline, having them upload automatically once online) so that notes are attributed to my OSM profile and local audio files are cleaned up after upload.

---

### Functional Requirements

#### 1. Voice Capture & Triggers
1. **Assistant Intent Handling**:
   - Support `actions.intent.CREATE_THING` / `actions.intent.RECORD_AUDIO` and custom capability shortcuts in `shortcuts.xml`.
   - **Branch A (Intent includes transcribed text)**: Immediately acquire a fresh high-accuracy GPS fix (with configurable timeout fallback to last known location < 30s old), persist the staged note with status `STAGED_NEEDS_REVIEW`, and show a brief confirmation toast/overlay + optional notification.
   - **Branch B (Intent launches capture without text, or triggered via Tile/Widget/In-App FAB)**: Immediately request high-accuracy GPS fix while starting simultaneous microphone capture (saving compressed `.m4a` audio to app-private storage and running on-device speech recognition).
2. **Coordinates Timestamp Integrity**:
   - Coordinates MUST be locked when the capture starts (not when the user finishes speaking or approves the note later), since the user may be moving. Both `capturedAtEpochMillis` and `gpsAccuracyMeters` are stored with the coordinates.

#### 2. Staged Note Review & Duplicate Prevention
1. **Staged List & Statuses**:
   - Notes progress through clear states: `CAPTURING` -> `STAGED_NEEDS_REVIEW` -> `QUEUED_FOR_UPLOAD` -> `UPLOADING` -> `UPLOADED` (or `UPLOAD_FAILED` / `DISCARDED`).
2. **Map Refinement & Nearby Notes**:
   - Opening a staged note centers the MapLibre view on the captured coordinates, renders a translucent circle for `gpsAccuracyMeters`, and allows dragging the marker (`refinedLatitude`, `refinedLongitude`) while preserving the original `capturedLatitude`/`capturedLongitude` for reference.
   - Queries `GET /api/0.6/notes.json?bbox={minLon},{minLat},{maxLon},{maxLat}&closed=0` within a 150-meter radius and renders nearby open notes on the map. Tapping a nearby note lets the user either inspect it or choose **"Add as Comment to Note #ID"** instead of creating a new note.

#### 3. OpenStreetMap Authentication & Upload Lifecycle
1. **OAuth 2.0 with PKCE**:
   - Requests scopes `write_notes` and `read_prefs` (to display user's OSM display name and avatar).
   - Supports toggling between **OSM Sandbox** (`https://master.apis.dev.openstreetmap.org`) for safe testing and **OSM Production** (`https://api.openstreetmap.org`).
2. **Audio Retention & Post-Upload Purge**:
   - While a note is in `STAGED_NEEDS_REVIEW`, `QUEUED_FOR_UPLOAD`, or `UPLOAD_FAILED`, its `.m4a` audio file remains playable in the review screen.
   - Immediately upon receiving HTTP 200 from `POST /api/0.6/notes.json` (or `/comment.json`), the local audio file is deleted from disk and `audioFilePath` is cleared in Room KMP.

---

### UI, Accessibility & Additional Feature Recommendations

#### UI Considerations
- **Two-Mode UX Design**:
  1. **Field Capture Mode (Eyes-Free / Low-Cognitive-Load)**: High-contrast bottom sheet overlay with huge touch targets (`>= 64dp`), voice waveform animation, immediate spoken/haptic confirmation (*"Location locked. Speak your note"* -> *"Note staged"*), and auto-dismiss after silence so the user never has to tap "Save" while moving.
  2. **Desk Review Mode (Information-Rich)**: Split or collapsible layout showing the interactive MapLibre view on top, audio scrub bar in the middle, editable text field + nearby-notes warning banner below, and prominent "Approve & Upload" CTA at the bottom.
- **GPS Confidence Indicator**: Color-coded badge on staged notes (`Green <= 10m`, `Amber 10–35m`, `Red > 35m`) alerting the reviewer when a note was taken with weak GPS signal and likely needs pin adjustment on the map.

#### Accessibility Considerations
- **Screen Reader (TalkBack / VoiceOver) First-Class Support**:
  - Merge semantic nodes on staged note cards so TalkBack announces: *"Staged note captured today at 2:15 PM, accuracy 6 meters, transcription: Missing crosswalk on Main Street, audio recording available, 1 nearby open OSM note"*.
  - Provide accessible keyboard/button nudges (**Move Pin North / South / East / West by 5 meters**) in the review screen as an accessible alternative to dragging the map pin via touch gestures.
- **Haptic & Audio Cues**: Distinct vibration patterns for *Recording Started*, *Location Locked*, *Note Staged*, and *Capture Error* so eyes-free capture works reliably even when phone volume is low.
- **Dynamic Type & Contrast**: Support system font scaling up to 200% and WCAG AAA contrast ratios in outdoor sunlight mode.

#### Recommended High-Value Additional Features (Tracked in `FEATURES.md`)
1. **Compass Heading & Movement Speed Metadata**: Capture device bearing/heading and speed (`m/s`) from the GPS fix at capture time so the review map can draw an arrow showing which direction the user was traveling when they said *"on my right"*.
2. **Voice-Activated Tagging / Hashtags**: Automatically parse spoken phrases like *"hashtag wheelchair"* or *"hashtag streetlamp"* into standard OSM note hashtags (`#wheelchair`, `#streetlamp`).
3. **Quick Photo Follow-Up**: Optional button on the post-capture notification and review screen to attach a local reference photo (used by the user during review to remember details, or uploaded/linked if desired).

# Technical Design

### Current Implementation
The repository (`/workspaces/osm-voice-notes`) is currently a greenfield project containing only `AGENTS.md`, which defines strict engineering quality, testing, documentation (`documentation/`), feature tracking (`FEATURES.md`), investigation scripting (`.junie/investigations/`), and work summary reporting (`.junie/reports/`) standards.

---

### Key Decisions

#### 1. UI & Business Logic Sharing: Compose Multiplatform (CMP)
- **Decision**: Share all screens, navigation, ViewModels, domain use cases, local persistence, and OSM networking in Compose Multiplatform (`commonMain`), using `expect`/`actual` contracts in `:core:platform` for OS-specific voice assistant intents, audio recording/STT, GPS, secure token storage, and background work.
- **Rationale**: Prevents duplicating complex review workflows, state machines, and OSM API logic across Android and future iOS targets while allowing native integration with Google Assistant / Gemini on Android and Siri / App Intents on iOS.

#### 2. Voice Capture Architecture: Hybrid Intent + Fallback Pipeline
- **Decision**: Support both pre-transcribed text passed by Google Assistant Built-in Intents and an in-app simultaneous Audio + Speech-to-Text fallback when launched without text (or from a Quick Settings Tile / Widget / Shortcut).
- **Rationale**: Maximizes compatibility across different Android OEMs and voice assistants (Gemini vs. classic Google Assistant vs. offline devices) while guaranteeing that raw audio + transcription + immediate GPS coordinates are always captured when recorded in-app.

#### 3. Gradle Module Topology: Vertical Feature Modules vs. Alternatives
Per your request, here is the architectural comparison of **Vertical Feature Modules** (selected) against the alternative KMP module structures, along with specific mitigations for its risks:

| Dimension | Vertical Feature Modules (Selected) | Layered Core Modules | Single Shared Module |
| :--- | :--- | :--- | :--- |
| **Structure** | `:composeApp` shell + `:feature:capture`, `:feature:review`, `:feature:map`, `:feature:auth`, `:feature:settings` + `:core:*` modules | `:composeApp` (all UI) + `:core:domain`, `:core:data`, `:core:platform` | Single `:composeApp` with packages (`ui`, `domain`, `data`, `platform`) |
| **Key Benefits** | - **Strict Encapsulation**: `:feature:capture` (lightweight overlay launched by Assistant) cannot accidentally depend on heavy `:feature:map` (MapLibre native SDK) unless needed.<br>- **Incremental Build & Test Speed**: Modifying `:feature:review` only recompiles and re-runs tests for `:feature:review`.<br>- **Parallel / Agent-Friendly Work**: Aligns with `AGENTS.md` rule to prefer small, isolated patches with focused unit tests per module. | - Simpler navigation wiring since all screens live in `:composeApp`.<br>- Fewer `build.gradle.kts` files to maintain initially. | - Fastest day-1 setup with zero cross-module visibility boilerplate. |
| **Risks & Trade-offs** | - **Risk 1 (Gradle Configuration Overhead)**: Repeating KMP target blocks (`androidTarget()`, `iosArm64()`, `iosSimulatorArm64()`) across 10+ modules.<br>- **Risk 2 (Cross-Feature Navigation Coupling)**: `:feature:review` needs to navigate to `:feature:auth` if the user is not logged in.<br>- **Risk 3 (iOS Framework Export)**: Exporting too many modules to iOS can complicate Xcode framework linking. | - `:composeApp` grows into a monolith where UI features become tightly coupled over time. | - High risk of circular package dependencies and slow full-project rebuilds as the app grows. |
| **Recommended Mitigations** | 1. **Convention Plugins (`build-logic`)**: Create a single `kmp-feature-convention` and `kmp-library-convention` plugin in `build-logic/` so each feature module's `build.gradle.kts` is only ~15 lines.<br>2. **Type-Safe Navigation Contracts in `:core:ui` / `:composeApp`**: Features expose route entry functions and emit navigation callbacks rather than importing sibling feature modules.<br>3. **Umbrella Export in `:composeApp`**: Only `:composeApp` exports the unified `ComposeApp.framework` to `iosApp`, wrapping the internal modules cleanly. | N/A | N/A |

#### 4. Map & Persistence Stack: MapLibre Native + Room KMP + Ktor
- **Decision**: Use **MapLibre Native** wrapped in a Compose Multiplatform `expect`/`actual` `OsmMapView` (`AndroidView` on Android, `UIKitView` on iOS), **Room KMP** (`2.7.x+` with `BundledSQLiteDriver`) for local database storage, and **Ktor Client** (`3.x`) for OSM API v0.6 and OAuth 2.0.
- **Rationale**: MapLibre provides smooth 60fps vector/raster OSM rendering, native offline tile packs, and draggable marker APIs without proprietary Google Maps SDK lock-in; Room KMP offers compile-time SQL verification and reactive `Flow` queries directly in `commonMain`.

---

### Data Models / Contracts

#### Core Domain Models (`:core:model`)
```kotlin
package org.osm.voicenotes.core.model

import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable

@Serializable
enum class NoteStatus {
    CAPTURING,
    STAGED_NEEDS_REVIEW,
    QUEUED_FOR_UPLOAD,
    UPLOADING,
    UPLOADED,
    UPLOAD_FAILED,
    DISCARDED
}

@Serializable
enum class CaptureSource {
    ASSISTANT_WITH_TEXT,
    ASSISTANT_VOICE_FALLBACK,
    QUICK_SETTINGS_TILE,
    HOME_WIDGET,
    APP_SHORTCUT,
    IN_APP_BUTTON
}

@Serializable
data class GeoLocation(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val bearingDegrees: Float? = null,
    val speedMetersPerSecond: Float? = null,
    val capturedAt: Instant
)

@Serializable
data class VoiceNote(
    val id: String,
    val capturedLocation: GeoLocation,
    val refinedLatitude: Double,
    val refinedLongitude: Double,
    val rawTranscription: String,
    val editedText: String,
    val audioFilePath: String?,
    val audioDurationMillis: Long?,
    val status: NoteStatus,
    val captureSource: CaptureSource,
    val targetExistingOsmNoteId: Long? = null, // Non-null if user chooses to comment on a nearby note
    val uploadedOsmNoteId: Long? = null,
    val uploadedAt: Instant? = null,
    val lastErrorMessage: String? = null,
    val createdAt: Instant,
    val updatedAt: Instant
)

@Serializable
data class NearbyOsmNote(
    val osmNoteId: Long,
    val latitude: Double,
    val longitude: Double,
    val distanceMeters: Double,
    val status: String, // "open" or "closed"
    val initialCommentText: String,
    val createdAtIso: String
)
```

#### Platform Bridges (`:core:platform`)
```kotlin
package org.osm.voicenotes.core.platform

import kotlinx.coroutines.flow.Flow
import org.osm.voicenotes.core.model.GeoLocation

/** Acquires a fresh high-accuracy GPS fix at the exact start of voice capture. */
interface LocationProvider {
    suspend fun captureCurrentLocation(timeoutMillis: Long = 8_000L): Result<GeoLocation>
}

sealed interface VoiceCaptureEvent {
    data object ListeningStarted : VoiceCaptureEvent
    data class PartialTranscription(val text: String, val audioAmplitude: Float) : VoiceCaptureEvent
    data class Completed(
        val finalTranscription: String,
        val audioFilePath: String?,
        val durationMillis: Long
    ) : VoiceCaptureEvent
    data class Error(val reason: String, val partialText: String?, val audioFilePath: String?) : VoiceCaptureEvent
}

/** Coordinates simultaneous raw audio file recording (.m4a) and on-device Speech-to-Text. */
interface VoiceCaptureEngine {
    fun startCaptureSession(noteId: String): Flow<VoiceCaptureEvent>
    suspend fun stopCaptureSession()
    suspend fun deleteAudioFile(audioFilePath: String): Boolean
}

/** Schedules background upload of approved notes when network connectivity is available. */
interface BackgroundSyncScheduler {
    fun enqueuePendingUploads()
}
```

#### OSM API v0.6 & OAuth 2.0 Client (`:core:network`)
```kotlin
package org.osm.voicenotes.core.network

import org.osm.voicenotes.core.model.NearbyOsmNote

interface OsmNotesApiClient {
    suspend fun fetchNearbyOpenNotes(
        latitude: Double,
        longitude: Double,
        radiusMeters: Double = 150.0
    ): Result<List<NearbyOsmNote>>

    suspend fun createNote(
        latitude: Double,
        longitude: Double,
        text: String
    ): Result<Long> // Returns created OSM Note ID

    suspend fun commentOnNote(
        osmNoteId: Long,
        text: String
    ): Result<Long>
}
```

---

### Components
- **`:androidApp` (Android Entry & System Integration)**:
  - `VoiceCaptureActivity`: Lightweight transparent-theme Compose activity declared with `showWhenLocked="true"` and `turnScreenOn="true"`, handling Google Assistant App Actions (`shortcuts.xml`) and Quick Capture intents without loading the heavy main map screen.
  - `VoiceNoteTileService`: Android Quick Settings Tile for 1-tap voice note capture from the notification shade.
  - `VoiceNoteGlanceWidget`: Home screen widget with a large microphone button and badge count of staged notes awaiting review.
  - `NoteUploadWorker`: `CoroutineWorker` managed by `WorkManager` that runs `SyncApprovedNotesUseCase` whenever `NetworkType.CONNECTED` is satisfied.
- **`:feature:capture`**:
  - `CaptureVoiceNoteUseCase`: Immediately requests `LocationProvider.captureCurrentLocation()` in parallel with either storing the Assistant's pre-transcribed text or collecting `VoiceCaptureEngine.startCaptureSession()`.
  - `VoiceCaptureOverlayScreen`: High-contrast hands-free UI with waveform visualizer, live partial transcript, GPS lock indicator, andaccessible TalkBack announcements.
- **`:feature:review` & `:feature:map`**:
  - `StagedNotesListScreen`: Displays pending notes (`STAGED_NEEDS_REVIEW`), queued offline uploads (`QUEUED_FOR_UPLOAD`), and upload history (`UPLOADED`), with GPS accuracy badges.
  - `NoteReviewDetailScreen`: Combines `OsmMapView` (draggable pin + accuracy circle + nearby open OSM note pins), `AudioPlayerBar` (play/pause/seek raw audio), editable text field, and accessible pin-nudge buttons.
- **`:feature:auth`**:
  - `OsmOAuthManager`: Implements OAuth 2.0 PKCE flow using Custom Tabs (`ASWebAuthenticationSession` on iOS) with deep link callback `osmvoicenotes://oauth/callback`, storing tokens in encrypted storage.

---

### File Structure
```text
/workspaces/osm-voice-notes
├── AGENTS.md                                    # Existing guidelines (plus recommended enhancements)
├── FEATURES.md                                  # Running feature inventory required by AGENTS.md
├── settings.gradle.kts
├── build.gradle.kts
├── gradle/
│   └── libs.versions.toml                       # Version catalog (Kotlin, CMP, Room KMP, Ktor, MapLibre, Koin)
├── build-logic/                                 # Convention plugins to keep vertical feature modules concise
│   └── convention/src/main/kotlin/
│       ├── KmpLibraryConventionPlugin.kt
│       └── KmpFeatureConventionPlugin.kt
├── documentation/                               # User & Developer documentation required by AGENTS.md
│   ├── architecture.md
│   ├── voice-capture-and-assistant.md
│   ├── osm-api-and-oauth.md
│   └── user-guide-review-and-upload.md
├── .junie/
│   ├── investigations/                          # Sequential investigation scripts (1_<desc>.py/.sh)
│   └── reports/                                 # Completed task summaries (summary_<date>_<time>.md)
├── androidApp/                                  # Android application entry point & OS integrations
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── res/xml/shortcuts.xml                # Google Assistant App Actions BII & launcher shortcuts
│       └── kotlin/org/osm/voicenotes/android/
│           ├── MainActivity.kt
│           ├── VoiceCaptureActivity.kt
│           ├── tile/VoiceNoteTileService.kt
│           ├── widget/VoiceNoteGlanceWidget.kt
│           └── sync/NoteUploadWorker.kt
├── iosApp/                                      # iOS application entry point & AppIntents bridge stub
├── composeApp/                                  # Shared navigation host & DI graph assembly
│   └── src/commonMain/kotlin/org/osm/voicenotes/
│       ├── App.kt
│       └── di/AppModule.kt
├── core/
│   ├── model/                                   # Pure Kotlin domain entities (VoiceNote, GeoLocation, etc.)
│   ├── database/                                # Room KMP database, Entities, DAOs, TypeConverters
│   ├── network/                                 # Ktor OSM API v0.6 client & OAuth 2.0 PKCE client
│   ├── platform/                                # expect/actual Location, Audio+STT, AuthStorage, Sync
│   ├── ui/                                      # Shared Compose theme, accessible components, icons
│   └── testing/                                 # Fakes (FakeLocationProvider, FakeVoiceEngine, FakeOsmApi)
└── feature/
    ├── capture/                                 # Hands-free capture overlay & CaptureVoiceNoteUseCase
    ├── review/                                  # Staged notes list, review detail, audio player, upload queue
    ├── map/                                     # expect/actual MapLibre OsmMapView & tile caching
    ├── auth/                                    # OSM OAuth 2.0 login UI & account state
    └── settings/                                # Sandbox/Prod toggle, notification & audio retention prefs
```

---

### Architecture Diagram
```mermaid
graph TD
    subgraph Triggers["Platform Capture Triggers"]
        GA["Google Assistant / Gemini BII"]
        QS["Quick Settings Tile / Widget"]
    end

    subgraph FeatureCapture[":feature:capture"]
        VCA["VoiceCaptureOverlay & ViewModel"]
        CUC["CaptureVoiceNoteUseCase"]
    end

    subgraph CorePlatform[":core:platform (expect / actual)"]
        LOC["LocationProvider (Fused / CoreLocation)"]
        VCE["VoiceCaptureEngine (AudioRecord + SpeechRecognizer)"]
        AUD["AudioFilePlayer & FileCleaner"]
        SYN["BackgroundSyncScheduler (WorkManager / BGTask)"]
    end

    subgraph CoreData[":core:database & :core:network"]
        RDB[("Room KMP Database + Local .m4a Files")]
        KTOR["Ktor OsmNotesApiClient & OAuth2 PKCE"]
    end

    subgraph FeatureReviewMap[":feature:review & :feature:map"]
        REV["StagedNotesList & NoteReviewScreen"]
        MAP["MapLibre OsmMapView (Draggable Pin + Nearby Notes)"]
    end

    subgraph External["OpenStreetMap Services"]
        OSM_AUTH["OSM OAuth 2.0 Server"]
        OSM_API["OSM Notes API v0.6"]
    end

    GA -->|Intent with or without text| VCA
    QS -->|Launch Capture Intent| VCA
    VCA --> CUC
    CUC -->|Immediate GPS Lock| LOC
    CUC -->|If no text: Record .m4a + Live STT| VCE
    CUC -->|Stage Audio + Text + Coords| RDB
    RDB -->|Flow of Staged Notes| REV
    REV <-->|Pin Drag & Nearby Markers| MAP
    REV -->|Play Staged Audio| AUD
    REV -->|Fetch Nearby Open Notes| KTOR
    REV -->|Approve Note| SYN
    SYN -->|Online Upload| KTOR
    KTOR -->|Purge .m4a on HTTP 200| AUD
    KTOR <--> OSM_AUTH
    KTOR <--> OSM_API
```

---

### Risks & Mitigations
1. **Concurrent Microphone Access on Android (SpeechRecognizer + Audio File Recording)**:
   - *Risk*: Prior to Android 12 (API 31), Android restricted simultaneous access to the microphone between `SpeechRecognizer` and `MediaRecorder`/`AudioRecord`.
   - *Mitigation*: On Android 12+ (API 31+), use concurrent audio capture sharing (`AudioRecord` + `SpeechRecognizer` or `RecognitionSupport`). On Android 10–11, use `RecognizerIntent.EXTRA_AUDIO_SOURCE` (or capture raw PCM via `AudioRecord` to `.wav`/`.m4a` and feed the audio pipe / run local Whisper/SpeechRecognizer fallback) so both audio and transcription succeed reliably without mic contention.
2. **GPS Cold-Start Delay During Quick Voice Capture**:
   - *Risk*: A user says *"Capture an OpenStreetMap Voice Note"* while moving, and the voice note finishes in 4 seconds before cold GPS converges to <10m accuracy.
   - *Mitigation*: Request `Priority.PRIORITY_HIGH_ACCURACY` immediately when `VoiceCaptureActivity` starts, record the initial fix right away, and continue listening for accuracy improvements throughout the recording session plus up to 3 seconds post-speech, keeping the fix with the best accuracy captured during the speech window.
3. **Accidental Test Spam on Live OpenStreetMap**:
   - *Risk*: Developers or automated tests uploading test notes to the live production OpenStreetMap database.
   - *Mitigation*: Default debug builds to the official **OSM Development Sandbox** (`https://master.apis.dev.openstreetmap.org`) and display a clear visual banner when Production mode is enabled.

# Testing & Review Strategy

### Validation Approach
In strict accordance with `AGENTS.md` (*"All generated code should have unit tests added. Additionally, any other potentially relevant tests, including integration or end to end tests should be created. Please do not declare the task complete until you have generated all new tests, patched any existing tests as necessary, and run all tests to confirm that they pass"*), every module will include deterministic unit and integration tests using shared fakes in `:core:testing`.

---

### Key Scenarios

#### 1. Hybrid Voice Capture & Coordinate Timestamp Integrity
- **Scenario 1A (Assistant Pre-Transcribed Intent)**: Invoking `CaptureVoiceNoteUseCase` with pre-populated text from Google Assistant locks GPS via `FakeLocationProvider`, creates a `VoiceNote` with `status = STAGED_NEEDS_REVIEW`, `captureSource = ASSISTANT_WITH_TEXT`, `audioFilePath = null`, and emits a staging notification event.
- **Scenario 1B (In-App Audio + Live STT Fallback)**: Invoking `CaptureVoiceNoteUseCase` without intent text triggers `FakeVoiceCaptureEngine`, emits partial transcriptions, saves a `.m4a` file path and final transcription alongside the GPS coordinates locked at session start, and transitions to `STAGED_NEEDS_REVIEW`.
- **Scenario 1C (Moving User GPS Refinement)**: If an initial coarse location (`45m` accuracy) is followed 1.5 seconds later during recording by a high-accuracy fix (`6m` accuracy), the staged note stores the higher-accuracy fix from the capture window.

#### 2. Interactive Review, Pin Adjustment & Duplicate Detection
- **Scenario 2A (Draggable Map Pin Refinement)**: Dragging the map marker in `NoteReviewViewModel` updates `refinedLatitude` and `refinedLongitude` while keeping `capturedLocation` unchanged, and a "Reset to Original GPS" action restores `refinedLatitude`/`refinedLongitude` to `capturedLocation`.
- **Scenario 2B (Nearby Open OSM Notes Warning)**: Opening a staged note triggers `OsmNotesApiClient.fetchNearbyOpenNotes()`. When an existing open note is found within 150m, the UI state exposes the nearby note list and allows switching the approval mode from **"Create New Note"** to **"Comment on Note #ID"**.
- **Scenario 2C (Accessible Pin Nudge Controls)**: Activating the accessible North/South/East/West nudge actions adjusts `refinedLatitude`/`refinedLongitude` by ~5 meters per press and updates the distance-from-original readout.

#### 3. OAuth 2.0, Offline Upload Queue & Audio Purge
- **Scenario 3A (Online Approval & Audio Cleanup)**: Approving a staged note while authenticated and online calls `POST /api/0.6/notes.json` (via Ktor `MockEngine`), updates note status to `UPLOADED` with the returned `osmNoteId`, and invokes `VoiceCaptureEngine.deleteAudioFile()` to remove the staged `.m4a` file.
- **Scenario 3B (Offline Queueing & Background Sync)**: Approving a staged note while offline sets `status = QUEUED_FOR_UPLOAD` and keeps the `.m4a` file intact until `NoteUploadWorker` succeeds once connectivity returns.

---

### Edge Cases
- **Noisy Environment / Empty Speech Transcription**: If `SpeechRecognizer` returns an empty transcript or error (`ERROR_NO_MATCH`) but raw audio was recorded (>1 second), the note is STILL staged with `rawTranscription = "[Audio recorded - tap to listen and transcribe]"` and a valid `audioFilePath` so the user never loses a field observation.
- **GPS Timeout / Location Permission Denied**: If GPS fails or times out, stage the audio + text with a `MISSING_LOCATION` flag so the user can manually place the pin on the map during review rather than discarding their spoken note.
- **OAuth Token Expiration / HTTP 401**: If uploading a note returns HTTP 401, transition the note back to `QUEUED_FOR_UPLOAD`, prompt the user to re-authenticate in `:feature:auth`, and preserve both edited text and audio.
- **OSM API Rate Limiting (HTTP 429) or Server Error (HTTP 5xx)**: `NoteUploadWorker` backs off exponentially without deleting the local note or audio file.

---

### Test Suite Matrix
| Test Layer | Location | Tools & Fakes Used |
| :--- | :--- | :--- |
| **Domain & ViewModel Unit Tests** | `feature/*/src/commonTest` | `kotlin.test`, `kotlinx-coroutines-test`, `Turbine` (Flow assertions), `:core:testing` fakes |
| **Database Integration Tests** | `core/database/src/commonTest` & `androidUnitTest` | Room KMP in-memory `BundledSQLiteDriver` testing DAO queries, status transitions, and migrations |
| **OSM API & OAuth Network Tests** | `core/network/src/commonTest` | Ktor `MockEngine` simulating OSM `/api/0.6/notes.json`, bbox queries, OAuth2 token exchange, and HTTP 401/429/500 responses |
| **Compose UI & Accessibility Tests** | `feature/*/src/androidInstrumentedTest` & `commonTest` | `ComposeTestRule`, semantic tree assertions (`assertHasClickAction`, content descriptions, TalkBack node merging) |
| **Worker & Intent End-to-End Tests** | `androidApp/src/androidTest` | `WorkManagerTestInitHelper` (`TestListenableWorkerBuilder`) + Android `ActivityScenario` for `VoiceCaptureActivity` intent handling |

# Repository & AGENTS.md Recommendations

### Review of Current `AGENTS.md` Rules
We reviewed `/workspaces/osm-voice-notes/AGENTS.md` (lines 1–48). The existing guidelines establish a strong foundation that our plan incorporates directly:
1. **Ask Before Assuming (`lines 3–7`, `20–21`)**: Ask when uncertain of architectural choices or when a test failure might require changing a configuration file rather than the test.
2. **Patch Over Regenerate (`lines 9–11`)**: Prefer surgical patches over regenerating whole files; ask for confirmation if a file ever needs full regeneration.
3. **Mandatory Unit, Integration & E2E Tests (`lines 13–18`)**: Every new class/feature must include unit tests plus relevant integration/E2E tests, and all tests must be executed and passing before declaring any task complete.
4. **Session Summary Reports (`lines 23–26`)**: Every completed task must produce `.junie/reports/summary_<date>_<time>.md` containing the input prompt, how it was understood, and all actions/code generated.
5. **Expressive Code & Intent Comments (`lines 28–30`)**: Favor clear, descriptive variable names and regular comments explaining the *why* behind code blocks.
6. **Bundled Investigation Scripts (`lines 32–37`)**: Place exploratory scripts in `.junie/investigations/1_<description>.py` (or `.sh`/`.kts`) and bundle related checks to minimize approval prompts.
7. **Dual Documentation (`lines 39–41`)**: Maintain end-user documentation for interactive elements and developer documentation for API/code interfaces inside `documentation/`.
8. **Feature Inventory Tracking (`lines 43–47`)**: Consult `FEATURES.md` before changes, append new features to `FEATURES.md`, and verify no existing feature regressed.

---

### Recommended Additions to `AGENTS.md` & Repository Governance
Because this project is a **Compose Multiplatform**, **location/voice-sensitive**, and **OpenStreetMap-connected** application, we recommend appending the following project-specific sections to `AGENTS.md` (with your approval during implementation):

#### 1. OpenStreetMap API Safety & Tile Usage Policy Compliance
- **Sandbox Default Rule**: All automated tests, local debug builds, and agent verification runs MUST target the **OpenStreetMap Development Sandbox** (`https://master.apis.dev.openstreetmap.org`) or a local Ktor `MockEngine`. Never run automated tests or agent scripts against production `https://api.openstreetmap.org`.
- **Custom User-Agent Requirement**: OSM's API and Tile Usage Policy strictly require a descriptive `User-Agent` header (e.g., `OSM-Voice-Notes-KMP/0.1.0 (https://github.com/<org>/osm-voice-notes)`). Never use default Ktor/OkHttp User-Agent strings, which OSM servers block.
- **Map Attribution Requirement**: Every screen displaying OpenStreetMap data or tiles must visibly render `© OpenStreetMap contributors` with a link to `https://www.openstreetmap.org/copyright`.

#### 2. Compose Multiplatform (`commonMain` vs. `androidMain` / `iosMain`) Boundaries
- **No Platform Leaks in `commonMain`**: Never import `android.*` or `java.*` APIs inside `commonMain`. Use `kotlinx-datetime`, `kotlinx-coroutines`, `kotlinx-io`/`okio`, and Ktor/Room KMP in shared code, and isolate OS-specific APIs behind interfaces in `:core:platform`.
- **Deterministic Fakes for Hardware Dependencies**: Any `expect`/`actual` hardware service (GPS location, microphone recording, SpeechRecognizer, OAuth browser launch) must have a corresponding deterministic fake in `:core:testing` (`FakeLocationProvider`, `FakeVoiceCaptureEngine`, `FakeOsmNotesApiClient`) so full capture-to-upload flows can be tested headlessly in CI/container environments without physical GPS or microphone hardware.

#### 3. Privacy, Audio Lifecycle & Secrets Hygiene
- **Zero Committed Secrets**: OAuth 2.0 Client IDs / Redirect URIs for production must be loaded via `local.properties` / `BuildConfig` / environment variables and never hardcoded in git-tracked source files if confidential.
- **Strict Audio Cleanup Verification**: Any modification to the note upload or discard pipeline must include a test asserting that the staged `.m4a` file is deleted from local storage when a note transitions to `UPLOADED` or `DISCARDED`.

#### 4. Accessibility & Eyes-Free Safety Standards
- **Semantics & Touch Target Gate**: Every interactive Compose element in `:feature:capture` and `:feature:review` must specify `contentDescription` / semantics properties and maintain minimum touch target sizes (`48.dp` standard, `64.dp` in Field Capture Overlay) and keyboard/button alternatives for map pin dragging.

#### 5. Recommended Repository Files to Add in Stage 1
- `FEATURES.md`: Initialized with the baseline feature matrix and status checklist.
- `.gitignore`: Configured for Kotlin/Gradle, Android Studio, Xcode/`iosApp`, `.kotlin/`, `local.properties`, and temporary test outputs.
- `config/detekt/detekt.yml`: Static analysis rules enforcing expressive naming, KDoc/comment coverage, and coroutine best practices aligned with `AGENTS.md`.

# Delivery Steps

### ✓ Step 1: Scaffold KMP Vertical Modules, Governance Files, and Room KMP Database
The repository is initialized with a Compose Multiplatform vertical-feature Gradle structure, core domain models, Room KMP database, and required governance files (`FEATURES.md`, `documentation/`, `.junie/`).

- Initialize the Kotlin Multiplatform / Compose Multiplatform Gradle setup (`settings.gradle.kts`, `gradle/libs.versions.toml`, root `build.gradle.kts`) with `:androidApp`, `:composeApp`, `:core:*` (`:core:model`, `:core:database`, `:core:network`, `:core:platform`, `:core:ui`, `:core:testing`), and `:feature:*` (`:feature:capture`, `:feature:review`, `:feature:map`, `:feature:auth`, `:feature:settings`) modules.
- Create `FEATURES.md` at the repository root and initial architecture/API docs under `documentation/` to satisfy `AGENTS.md` requirements.
- Implement core data models (`VoiceNote`, `NoteStatus`, `Coordinates`, `NearbyOsmNote`, `OsmUserProfile`) in `:core:model`.
- Configure Room KMP (`AppDatabase`, `VoiceNoteEntity`, `VoiceNoteDao`) with `BundledSQLiteDriver` in `:core:database` to persist staged notes, coordinates, GPS accuracy, transcription text, and local audio file paths.
- Write unit and DAO integration tests in `:core:database` to verify CRUD operations, status transitions, and audio file cleanup queries.

### ✓ Step 2: Implement Hybrid Voice Capture Pipeline and Android Assistant/Quick Triggers
Users can trigger a voice note via Google Assistant / Gemini, Quick Settings Tile, Home Screen Widget, or App Shortcut, capturing GPS coordinates alongside pre-transcribed intent text or simultaneous audio recording and on-device Speech-to-Text.

- Define multiplatform `expect`/`actual` interfaces in `:core:platform` for `LocationProvider`, `VoiceCaptureEngine`, `AudioFilePlayer`, and `CaptureNotificationManager`.
- Implement the Hybrid Voice Capture pipeline in `:feature:capture` (`VoiceCaptureViewModel`, `CaptureVoiceNoteUseCase`):
  - If launched via Assistant intent with a text parameter (`Intent.EXTRA_TEXT` / App Actions parameter), immediately lock high-accuracy GPS and stage the note.
  - If launched without text (or via Quick Settings Tile, Widget, or Shortcut), display the hands-free capture overlay, lock GPS in parallel, record raw audio (`.m4a`), and stream/transcribe via `SpeechRecognizer`.
- Register Android `shortcuts.xml` (App Actions BII `actions.intent.CREATE_THING` / custom voice shortcuts), `VoiceNoteTileService` (Quick Settings Tile), and `VoiceNoteGlanceWidget` in `:androidApp`.
- Post an optional configurable notification with deep-link actions to review or discard the newly staged note.
- Add unit tests for `CaptureVoiceNoteUseCase` and `VoiceCaptureViewModel` using `FakeLocationProvider` and `FakeVoiceCaptureEngine`, plus documentation in `documentation/voice-capture.md`.

### ✓ Step 3: Implement OpenStreetMap OAuth 2.0 PKCE and OSM v0.6 Network Client
The app authenticates users with OpenStreetMap via OAuth 2.0 PKCE and communicates with the OSM API v0.6 (sandbox and production) to fetch nearby notes and upload approved notes.

- Implement `OsmAuthManager` and OAuth 2.0 Authorization Code flow with PKCE (`https://www.openstreetmap.org/oauth2/authorize` and `/oauth2/token`, plus dev sandbox support) in `:core:network` and `:feature:auth`, storing tokens in encrypted platform storage (`EncryptedSharedPreferences` / Keychain).
- Implement `OsmNotesApiClient` using Ktor in `:core:network` supporting:
  - `GET /api/0.6/notes.json?bbox=...` to query existing open/closed OSM notes near captured coordinates.
  - `POST /api/0.6/notes.json` (authenticated) to create a new OSM note with coordinates and text.
  - `POST /api/0.6/notes/{id}/comment.json` to append a comment to an existing nearby open note instead of creating a duplicate.
- Build the Login / Account screen in `:feature:auth` displaying the authenticated OSM username, active environment (Sandbox vs. Production), and logout controls.
- Write Ktor `MockEngine` unit tests for OAuth token exchange, note creation, nearby note parsing, and error handling, and document API integration in `documentation/osm-api.md`.

### ✓ Step 4: Build Interactive MapLibre Wrapper and Staged Note Review Workflow
Users can browse staged voice notes, listen to the captured audio, edit the transcribed text, adjust the note's location via a draggable MapLibre pin, and inspect nearby open OSM notes before approving.

- Implement the `expect`/`actual` `OsmMapView` composable in `:feature:map` wrapping MapLibre Native with offline tile caching, OSM attribution compliance, nearby note markers, and a draggable marker for the staged note.
- Build the Staged Notes List screen and Note Review Detail screen in `:feature:review`:
  - Audio playback bar (`AudioFilePlayer`) with play/pause/seek and waveform/progress indicator for notes with staged audio.
  - Editable transcription field with live re-transcribe option and accessibility semantics.
  - Interactive MapLibre preview showing a GPS accuracy circle, draggable pin to refine coordinates, and nearby existing OSM notes fetched via `OsmNotesApiClient`.
  - Action buttons to "Approve & Upload New Note", "Comment on Existing Nearby Note", or "Discard Note".
- Add ViewModel unit tests and Compose UI / accessibility tests verifying screen-reader labels, touch targets, coordinate adjustment, and duplicate-note warnings.

### ✓ Step 5: Implement Offline Upload Queue, Audio Purge Lifecycle, and Settings
Approved notes are uploaded immediately when online or queued for automatic background upload when connectivity returns, and raw audio files are automatically purged upon successful upload.

- Implement `NoteSyncWorker` (`WorkManager` `CoroutineWorker` on Android / background task bridge in `:core:platform`) with network connectivity constraints and exponential backoff.
- Update the approval workflow so approving a note while offline transitions it to `QUEUED_FOR_UPLOAD` and schedules `NoteSyncWorker`.
- Implement post-upload cleanup in `SyncApprovedNotesUseCase` that deletes the local `.m4a` audio file from disk once the OSM API returns the created note ID, updating the local record to `UPLOADED` with the remote OSM note URL.
- Build `:feature:settings` to configure OSM environment (Sandbox vs. Production), post-capture notification preferences, offline map tile cache size, and audio retention overrides.
- Write unit and worker integration tests verifying offline queueing, retry on HTTP 5xx/rate-limit, audio file purge after upload, and update `FEATURES.md` and `.junie/reports/`.

### ✓ Step 6: Add On-Device AI Tag Suggestion Engine, OSM Wiki Guidance, and Opt-In App Setting
Users can opt into On-Device AI Tag Suggestions in Settings (`aiTagSuggestionsEnabled = false` by default), and the app provides a hybrid on-device tag suggestion engine backed by an OSM preset schema, Android `AICore` / `Gemini Nano` + optional downloadable MediaPipe `.task` model hook, deterministic preset/attribute matching, and `wiki.openstreetmap.org` documentation links.

- Add `aiTagSuggestionsEnabled: Boolean = false` (disabled by default) and `onDeviceAiModelMode: OnDeviceAiModelMode` to `AppSettings` in `:core:model`, and expose the toggle and model status/download hook in `SettingsViewModel` and `SettingsScreen` (`:feature:settings`).
- Create `OsmTaggingModels.kt` in `:core:model` defining `OsmElementType` (`NODE`, `WAY`, `RELATION`), `OsmTag` (with `wikiUrl` and `wikiGuidanceSummary` referencing `https://wiki.openstreetmap.org/wiki/Tag:...` and `Key:...`), `TagSuggestionBundle`, `NearbyOsmElement`, `OsmRelationMember`, `TagUploadTarget` (`CreateNewNode` at point coordinates or `AttachToExistingElement` on a `Node`/`Way`/`Relation`), `TagUploadNoteDisposition` (`RESOLVE_WHOLE_NOTE`, `KEEP_LOCAL_NOTE`, `UPLOAD_REMOTE_NOTE_TOO`), and `TagChangesetUploadResult`.
- Implement `OsmPresetAndWikiCatalog` in `:core:model` providing curated OSM presets, attribute extractors (`surface`, `lit`, `wheelchair`, `backrest`, `material`, `bicycle`, `access`, `Covered`, etc.), and canonical `wiki.openstreetmap.org` documentation URLs and usage guidance.
- Define `OnDeviceTagSuggestionEngine` in `:core:platform` (`PlatformContracts.kt`, `PlatformServices.kt`) with `AndroidOnDeviceTagSuggestionEngine` (hybrid `AICore` / `Gemini Nano` + optional MediaPipe `.task` model + `OsmPresetAndWikiCatalog` fallback), `IosOnDeviceTagSuggestionEngine`, and `FakeOnDeviceTagSuggestionEngine` in `:core:testing`.
- Write unit tests in `:core:model` and `:feature:settings` verifying opt-in default (`false`), preset + attribute extraction, and `wiki.openstreetmap.org` URL generation.

### ✓ Step 7: Implement OSM API v0.6 Map Element Query (`Node`/`Way`/`Relation`) and Changeset Tag Upload
The app can query nearby existing OSM elements (`Node`, `Way`, `Relation`) and upload approved tags either by creating a new point (`Node`) or attaching tags to an existing `Node`, `Way`, or `Relation` via an OpenStreetMap API v0.6 Changeset.

- Expand `OsmEnvironment.REQUIRED_OAUTH_SCOPES` and `OsmUserProfile` with `write_api` scope support for Changeset creation and element tag updates.
- Define `OsmElementApiClient` in `:core:network` (`OsmApiContracts.kt`) and implement `KtorOsmElementApiClient` (`KtorOsmClients.kt`) supporting:
  - `fetchNearbyElements` (`GET /api/0.6/map.json?bbox=...`) parsing `node`, `way` (with `nodes` refs), and `relation` (with `members` refs) and filtering out untagged geometry-only way-nodes.
  - `uploadTagChangeset` opening a changeset (`PUT /api/0.6/changeset/create`), creating a new point (`PUT /api/0.6/node/create`) or merging tags onto an existing `node`/`way`/`relation` (`PUT /api/0.6/{type}/{id}` preserving `version`, `nd` refs, and `member` refs), and closing the changeset (`PUT /api/0.6/changeset/{id}/close`).
- Add `FakeOsmElementApiClient` in `:core:testing` and write Ktor `MockEngine` unit tests in `:core:network` verifying map element parsing, new node XML generation, existing way/relation tag merge XML generation, and mandatory `User-Agent` / `Bearer` headers.

### ✓ Step 8: Integrate AI Tagging Suggestions, Target Object Picker, Wiki Links, and Per-Note Disposition into Review Workflow
Reviewers with AI Tag Suggestions enabled can inspect suggested tags and `wiki.openstreetmap.org` guidance, pick a new point or an existing `Node`/`Way`/`Relation`, choose whether uploading tags resolves the whole note or keeps it as a local or remote note, and upload tags.

- Extend `OsmMapViewportState` (`:feature:map`) to optionally display nearby existing OSM elements (`NearbyOsmElement`) alongside the draggable pin and nearby open notes.
- Update `NoteReviewViewModel` and `NoteReviewDetailScreen` (`:feature:review`) and `App.kt` / `AppContainer` (`:composeApp`) so that when `aiTagSuggestionsEnabled` is enabled:
  - Suggested `OsmTag` chips and `TagSuggestionBundle` presets are displayed with `wiki.openstreetmap.org` guidance summaries and clickable Wiki links (`onOpenExternalUrl`), plus custom `key=value` tag addition.
  - Users can choose between **"New Point (`Node`) at Pin"** or **"Attach to Existing `Node` / `Way` / `Relation`"** from nearby map features.
  - Users can select the per-note disposition (`TagUploadNoteDisposition`):
    1. `RESOLVE_WHOLE_NOTE` (marks the voice note `UPLOADED` and purges `.m4a` audio per settings),
    2. `KEEP_LOCAL_NOTE` (uploads the tags to OSM while keeping the voice note in `STAGED_NEEDS_REVIEW` locally with its audio intact),
    3. `UPLOAD_REMOTE_NOTE_TOO` (uploads the tags to OSM AND uploads the voice note text/comment to the OSM Notes API v0.6, then marks `UPLOADED` and purges `.m4a` audio).
- Write comprehensive unit and integration tests in `:feature:review` and `:composeApp` covering all three per-note disposition modes, target selection (`Node`/`Way`/`Relation`), `wiki.openstreetmap.org` guidance links, and audio cleanup invariants; update `FEATURES.md`, `documentation/`, and `.junie/reports/`.