---
sessionId: session-261222-210134-2wzq
---

> **PLAN STATUS: NOT COMPLETE** (as of 2026-12-23)
>
> Steps 1–6 are done. **Two steps are pending:**
>
> - **Step 7 (driving mode)** has not been built. The user asked to stop before it and continue at a later time.
> - **Step 8 (require the release signing key)** is a follow-up added later, not yet implemented.
>
> To continue with step 7, read "Resuming this plan" under Step 7.
> Remove this notice, and the "Unfinished work" section of `AGENTS.md`, only when steps 7 and 8 are both done.

# Requirements

### Overview & Goals

The app installs and runs on a Pixel 8a, but recording, voice-assistant launch, diagnostics and the interface all need work. This plan covers the four items you raised plus the driving mode you added.

When the plan is done:

- Recording works without granting permissions by hand, and runs until you tap stop or stop speaking.
- Each note gets its text a few seconds after recording ends.
- A second launcher icon starts a recording immediately, so "Hey Google, open Record Note" is a hands-free path.
- A detailed log can be viewed in the app and exported as a file.
- The interface follows Material 3, with light and dark themes and bottom tabs.
- A driving mode offers a near-full-screen start and stop target.

### Decisions carried over from our discussion

| Topic | Decision |
|---|---|
| Recording pipeline | Record first, transcribe the saved audio afterwards. No live text while recording. |
| End of recording | Tap, or silence after speech. The silence timeout is adjustable and can be switched off. |
| Gemini | Open-by-name now. AppFunctions is written up as a follow-up, not built. |
| Log contents | Redacted by default, with a Settings switch for full detail. |
| Navigation | Bottom tabs: Record, Notes, Settings. |
| Theme | Follows the system light or dark setting. |
| Interface design | The Canvas mockup, approved with no changes. |

### Scope

**In scope**

- Runtime permission requests for microphone, location and notifications.
- A new recording engine lifetime, silence detection and deferred transcription.
- A diagnostic log, crash capture, an in-app viewer and export.
- A "Record Note" launcher icon, working shortcuts, and removal of the dead App Actions declarations.
- The Material 3 redesign shown in the approved Canvas mockup, including the map fixes.
- Driving mode.
- Tests, `FEATURES.md`, `README.md`, `documentation/` and a summary report in `.junie/reports/`.

**Out of scope**

- Building the AppFunctions integration, and the toolchain upgrade it needs.
- Live transcription while recording.
- Recording while the app is in the background. Leaving the screen stops and saves the note.
- Real iOS implementations. iOS gets stubs so the shared code still compiles.
- Real network detection. `isOnline = true` stays hard-coded in `App.kt`.
- Any test against production OpenStreetMap.

### User Stories

- As a mapper, I want recording to ask for the microphone itself, so that I never see "error code 9".
- As a mapper, I want a recording to last as long as I am speaking, so that long observations are not cut off.
- As a driver, I want one large target to start and stop a note, so that I barely look at the phone.
- As a mapper, I want to say "Hey Google, open Record Note", so that I can start a note by voice today.
- As a tester, I want to export a log file, so that I can attach it here when something fails.
- As a user, I want the app to match my light or dark setting and stay clear of the system bars.

### Functional Requirements

**R1. Permissions**

- The first recording attempt shows the system dialogs for microphone and location. Notifications are requested once, and are optional.
- If the microphone is denied, the Record screen shows an explanation card with an "Open app permissions" button. No recording starts.
- If only location is denied, recording proceeds and the note is staged without GPS, as today.

**R2. Recording**

- A recording ends for one of four reasons: tap, silence, no speech, or maximum length.
- Silence: 4 seconds without speech after speech was heard. Adjustable from 2 to 10 seconds, or off.
- No speech: 10 seconds from the start with nothing heard. Applies only when stop-on-silence is on.
- Maximum length: 2 minutes.
- Audio of 1 second or more is never deleted automatically. The note is staged even if no speech was detected.
- "Cancel and discard" stops the recording and deletes the partial audio file.
- Leaving the screen mid-recording stops and saves the note.
- The screen shows elapsed time and a level meter.
- A short tone and vibration mark start and stop. A Settings switch turns the tone off.

**R3. Transcription**

- A note is saved the moment recording stops, marked "Transcribing…".
- Transcription runs in the background, one note at a time. A new recording can start straight away.
- The result is one of: text added, "Audio only – no speech recognised", or "Couldn't transcribe".
- Notes still pending when the app closes are picked up at the next launch.
- The review screen offers "Transcribe again" for notes without text.
- Text typed by hand is never overwritten by a late transcription.
- Upload is blocked while a note has no text. Today the placeholder text could be uploaded to OpenStreetMap.

**R4. Diagnostics**

- The log records capture, permissions, GPS, transcription, uploads, sign-in, map loading and crashes.
- Settings gains a Diagnostics screen with the recent entries, "Share log", "Save" and "Clear log".
- The exported file starts with the app version, build type, device model, Android version and permission states.
- By default, note text is logged as a character count and coordinates are rounded to about 100 m.
- A switch includes full note text and exact coordinates.
- OAuth tokens, login codes and authorisation headers are never written, in either mode.

**R5. Launch and Gemini**

- A second launcher icon, "Record Note", opens the quick capture sheet and starts recording.
- Long-pressing either icon offers "Record note" and "Driving mode" shortcuts. They work in debug and release builds.
- The App Actions declarations are removed, with every "OK Google, capture…" claim in the app and the docs.
- A follow-up document lists what the AppFunctions route needs.

**R6. Interface**

- The app follows the approved Canvas mockup and the UI Design tab.
- All content stays clear of the status bar, camera cutout and gesture bar.
- The system back gesture goes back one screen instead of closing the app.
- Tapping a note notification opens that note even when the app is already open.
- The map renders, pans under a fixed centre pin, and shows a tappable attribution link.

**R7. Driving mode**

- Entered from the Record tab or the "Driving mode" shortcut.
- Ready state: one large area that starts a recording, plus an "Exit driving mode" button.
- Recording state: the whole screen is the stop target.
- After a stop, a "Note saved" confirmation shows for about 2 seconds. A tap during it starts the next note.
- The screen stays on while driving mode is open.
- Back exits when idle. While recording, back stops and saves.

**R8. Release signing (follow-up, not yet implemented)**

- The release workflow fails, without publishing any APK, when a signing secret is missing.
- The secrets are `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`.
- The error names the missing secrets and never prints a value.
- Pull request builds and local builds keep working without them.
- The repository documentation explains this behaviour and how to create the key.

### Non-Functional Requirements

- **Data safety**: notes already on the phone survive the database change.
- **Privacy**: the staged `.m4a` is deleted on upload, discard and cancel. Transcription creates no extra audio copies.
- **Accessibility**: every interactive element has a content description. Touch targets are at least 48 dp, and 64 dp on capture and driving screens. The N/S/E/W pin buttons remain.
- **OpenStreetMap policy**: attribution with a link on every map; the custom `User-Agent` on tile requests; Sandbox stays the default.
- **Compatibility**: `minSdk` stays 26. Transcription from a file needs Android 13 or later; older devices get audio-only notes.

# UI Design

### Mockup

You approved the design in this session's **Canvas**, "OSM Voice Notes – UI mockup for approval", with no changes. It covers the light and dark variants.

The interface stages (5 to 7) build what the mockup shows. If a screen cannot be built as drawn, I will raise it with you before changing the design. Stages 1 to 4 do not depend on the design.

**Where the mockup lives.** It is saved with the planning session in this Air task, not in the repository, and it does not depend on which model is selected. Before stage 5, the implementer reads it in full:

- From the same session: `mcp_air-task-context_read_session_canvas` with `includeContent=true`.
- From another session in the same task: find the planning session in the task's session list, then `mcp_air-task-context_read_task_session_canvas` with that `sessionId` and `includeContent=true`.
- Comments left on the mockup: `mcp_air-task-context_list_comment_threads` with `origin=canvasElement`.

If the mockup cannot be read, the implementer stops and asks, and does not build stages 5 to 7 from the tables below alone.

### Screens

| Screen | Status | Main change |
|---|---|---|
| Record tab, idle | New home screen | One large record button, GPS chip, Driving mode button |
| Record tab, recording | Replaces the capture overlay | Timer, level meter, stop button, "Cancel and discard" |
| Record tab, permission missing | New | Explanation card and per-permission status |
| Notes tab | Restyled | Material tabs for To review / Queued / Uploaded; cards show the transcription state |
| Note review | Restyled | Fixed map, 3×3 nudge pad, collapsed tag suggestions, pinned Discard / Upload bar |
| Settings tab | Restyled | Grouped list; Account moves here; new Recording group and Diagnostics row |
| Account | Restyled | Top bar with back arrow; same content |
| Diagnostics | New | Log viewer, full-detail switch, Share / Save / Clear |
| Quick capture sheet | Restyled | Bottom sheet used by the Record Note icon, tile, widget and shortcut |
| Driving mode: ready, recording, saved | New | Near-full-screen target |

### Design language

- **Colour**: one Material 3 scheme built from OSM green, in light and dark variants. Screens use colour roles only. Today several screens hard-code their own colours.
- **Red** is reserved for recording, destructive actions and Production mode.
- **Components**: bottom navigation bar, top app bar, primary tabs, segmented buttons, switches, cards and chips.
- **Buttons**: filled, tonal, outlined, text. One filled button per screen.
- **Shapes**: 12 dp cards, 8 dp chips, 28 dp sheets, pill buttons.
- **Icons** carry text labels.
- **Layout**: 16 dp margins. Rows that do not fit the Pixel 8a width wrap or scroll.

### Confirmed choices

You confirmed each of these as shown in the mockup.

| Point | Choice |
|---|---|
| Middle tab label | "Notes". |
| Sandbox / Production indicator | A chip in the top bar instead of the full-width banner. Red and "Production – live" in Production. |
| Account screen | Inside Settings. |
| Colour source | Fixed OSM-green scheme, not the wallpaper colours. |
| Start and stop tone | On for every recording, with a Settings switch. |
| Second icon label | "Record Note". It is one string, so it is easy to change after a voice test. |

# Technical Design

### Current Implementation

| Symptom | Cause | Where |
|---|---|---|
| "SpeechRecognizer error code 9" | Code 9 is `ERROR_INSUFFICIENT_PERMISSIONS`. The manifest declares the permissions, but nothing requests them at runtime. | `MainActivity.kt`, `VoiceCaptureActivity.kt` |
| Recorder failures are invisible | `MediaRecorder` start is wrapped in `runCatching { }.getOrNull()`. | `AndroidVoiceCaptureEngine.startCaptureSession` in `PlatformServices.android.kt` |
| Recording stops after about 5 s | The session closes on the recognizer's first `onResults` or `onError`. The recognizer handles one short utterance. | Same function, the `RecognitionListener` |
| Gemini cannot see the app | `shortcuts.xml` declares App Actions, which are deprecated and only ever worked for Play-published apps. | `androidApp/src/main/res/xml/shortcuts.xml` |
| Launcher shortcut broken in debug | `targetPackage` is hard-coded to `org.osm.voicenotes.android`. The debug build installs as `.debug`. | Same file, `androidApp/build.gradle.kts` |
| No logs | The code has no logging calls. Errors are swallowed in `runCatching` blocks. | Whole codebase |
| Content under system bars | `targetSdk 35` enforces edge-to-edge. No screen applies insets. | All screens |
| Dark mode unreadable | `OsmVoiceNotesTheme` defaults to light and paints no background. The window goes dark, the text stays dark. | `core/ui/ThemeAndComponents.kt` |
| Blank map | `MapView` receives `onCreate` only, never `onStart`, `onResume` or `onDestroy`. | `OsmMapView.android.kt` |
| Pin drag fights scrolling | A drag overlay sits inside a `verticalScroll` column and uses a fixed degrees-per-pixel constant. | `OsmMapView.android.kt`, `ReviewScreens.kt` |
| Clipped rows | A title plus two buttons, three chips, and four nudge buttons each sit in a non-wrapping `Row`. | `ReviewScreens.kt` |
| Back closes the app | `App()` holds one `currentDestination`. Nothing handles system back, and `onNewIntent` does not navigate. | `App.kt`, `MainActivity.kt` |
| Lists can go stale | `MainActivity`, `VoiceCaptureActivity` and `NoteUploadWorker` each build their own Room database and `PlatformServices`. A write through one instance is not seen by another instance's `Flow`. | Those three files |

Other defects found while reading:

- `AppDatabase.buildDatabase` uses `fallbackToDestructiveMigration(dropAllTables = true)`. A version bump without a migration would delete every note.
- Cancelling a capture leaves the partial `.m4a` on disk.
- The placeholder `VoiceNote.FALLBACK_AUDIO_ONLY_TEXT` can be uploaded as note text.
- Rotating the phone in `VoiceCaptureActivity` starts a second capture.
- The manifest declares no app icon.
- The attribution footer is plain text, not a link.

The cause of the 5-second stop is confirmed as far as "the session ends when the recognizer ends". Whether Android also silenced one of the two microphone clients is unconfirmed. The new design removes both possibilities.

### Key Decisions

1. **`MediaRecorder` stays, as the only microphone client.** It records 16 kHz mono AAC. `getMaxAmplitude()`, polled every 100 ms, drives the level meter and silence detection. The diagram I showed you named `AudioRecord` with a separate encoder. `MediaRecorder` gives the same result with far less code.
2. **Transcription reads the saved `.m4a`.** The file is decoded to PCM and streamed to `SpeechRecognizer` through `RecognizerIntent.EXTRA_AUDIO_SOURCE` (Android 13+). No second audio file is written, so the audio-cleanup rules stay simple, and "Transcribe again" works at any time.
3. **Transcription is decoupled from capture.** A note is staged immediately with a persisted status, and a serial queue fills in the text. Driving mode needs this to record notes back to back.
4. **The status is a new database column, with an explicit migration.** Sentinel text was the alternative. It is how the placeholder-upload defect arose.
5. **End-of-recording logic lives in shared code.** `SilenceEndpointDetector` is pure Kotlin, so it is unit-tested with synthetic levels.
6. **Audio is never discarded automatically.** This keeps the existing F-006 guarantee that an observation is not lost.
7. **One object graph per process**, held by a new `Application` class. It fixes the stale lists and gives the log, crash handler and transcription queue a home.
8. **Logging uses a facade, `AppLog`, with an installable sink.** Injecting a logger into every class would change dozens of constructors. No logging library is added.
9. **Permissions sit behind a contract**, `CapturePermissionController`, with a fake in `:core:testing`.
10. **Open-by-name uses an `<activity-alias>`.** Shortcuts become dynamic, published with `ShortcutManagerCompat`, which uses the real package name.
11. **Navigation is a small back stack inside `App()`.** No navigation library is added.
12. **Icons are local `ImageVector`s.** `material-icons-extended` would bloat the APK, because minification is off.
13. **The map pans under a fixed centre pin.** MapLibre handles the gesture, so positions are exact at any zoom and pinch-zoom works.

### Proposed Changes

**Foundation**

- `OsmVoiceNotesApplication` builds one `AndroidAppGraph`: repository, `PlatformServices`, `AppContainer`, log store and transcription queue. The two activities and the worker read from it.
- `VoiceCaptureActivity` starts a capture only when `savedInstanceState == null`.

**Diagnostics**

- `AppLog` in `:core:platform` forwards to a sink. The Android sink writes rolling files in `filesDir/diagnostics/` (2 files of 512 KB) and mirrors to Logcat.
- `LogRedaction` formats note text and coordinates according to `AppSettings.diagnosticFullDetailEnabled`.
- An uncaught-exception handler writes the stack trace, then calls the previous handler.
- `createOsmHttpClient` gains a small plugin that logs method, path and status. Query strings are redacted, because bounding boxes contain coordinates.
- Every `runCatching` that hides an error in `PlatformServices.android.kt` logs it.
- Export builds one text file in `cacheDir/diagnostics_export/`. "Share" uses a `FileProvider` that exposes only that folder. "Save" uses the system file picker, so no storage permission is needed.

**Permissions and recording**

- `VoiceCaptureViewModel.handleCaptureLaunch` asks `CapturePermissionController` before an interactive capture.
- `AndroidVoiceCaptureEngine` drops `SpeechRecognizer` entirely. It emits `AudioLevel` events and `Completed` with empty text.
- `CaptureVoiceNoteUseCase` feeds levels to `SilenceEndpointDetector` and calls `stopCaptureSession()` when it decides. It forwards a new `Recording` progress value with elapsed time and level.
- `cancelCaptureSession()` stops the recorder and deletes the partial file.
- The start tone plays before the recorder starts and the stop tone after it stops, so neither is recorded. `AndroidHapticFeedbackController` plays them when `captureSoundCuesEnabled` is on.

**Transcription**

- `CaptureVoiceNoteUseCase` stages an audio note with empty text and `PENDING`, then calls `TranscriptionScheduler.enqueue(noteId)`. Engines that supply text still stage `COMPLETED`.
- `TranscribeStagedNotesUseCase` runs one note at a time under a `Mutex`, and writes the result through the repository.
- `AndroidAudioFileSpeechTranscriber` prefers the on-device recognizer. It requests segmented mode, so the session ends when the audio ends rather than at the first pause.
- If the recognizer returns early with audio left, a new session continues with the remainder.
- A watchdog ends a session that outlasts twice the audio length plus 15 seconds.
- `VoiceNote.hasUploadableText` joins `requiresManualPinPlacement` as an upload guard in `SyncApprovedNotesUseCase.syncSingleNote`.
- The database goes to version 2 with `MIGRATION_1_2`. Old rows that still hold the placeholder text are marked `FAILED` and their text is cleared, so they can be retried.

**Launch and Gemini**

- `shortcuts.xml` and its manifest `meta-data` are removed. The application publishes two dynamic shortcuts at start.
- A `RecordNoteLauncherAlias` targets `VoiceCaptureActivity` with its own label and icon.
- `VoiceCaptureIntentParser` maps `ACTION_MAIN` to the new `CaptureSource.LAUNCHER_ICON`.
- Adaptive icons are added for both launcher entries.
- The share-text path (`ACTION_SEND` with text) stays, documented as "share text to the app".

**Interface**

- `OsmVoiceNotesTheme` reads `isSystemInDarkTheme()`, defines full light and dark schemes, shapes and extra roles, and wraps content in a `Surface`.
- Both activities call `enableEdgeToEdge()`.
- `App()` becomes a `Scaffold` with a `NavigationBar`. Inner screens get a `TopAppBar`.
- `PlatformBackHandler` is an `expect` composable: `androidx.activity.compose.BackHandler` on Android, a no-op on iOS.
- `OsmMapView.android.kt` forwards lifecycle events, removes the drag overlay, reports the camera target when the map goes idle, and sizes the accuracy circle from metres per pixel.
- The map's HTTP client sends `OsmEnvironment.OSM_USER_AGENT`.
- `App()` gains two lambdas in the style of `onOpenExternalUrl`: `onKeepScreenOnChanged` and the diagnostics share and save actions.

**Release signing (follow-up)**

- Today `.github/workflows/release-apk.yml` only prints a message when `ANDROID_KEYSTORE_BASE64` is missing. `androidApp/build.gradle.kts` then signs the release APK with the runner's debug key, so it generally cannot update an installed copy.
- The check belongs in the workflow, before the tests run. The Gradle fallback stays, so that local builds still produce an installable APK.
- The debug APK that the workflow also attaches stays signed with the runner's debug key. A consistent debug key is not part of this follow-up. If it is added later, it must be a different key from the release key, because pull request builds run unmerged code.

### Data Models / Contracts

```kotlin
// :core:model
enum class TranscriptionStatus { COMPLETED, PENDING, NO_SPEECH, FAILED }

data class VoiceNote(
    /* existing fields */
    val transcriptionStatus: TranscriptionStatus = TranscriptionStatus.COMPLETED
) {
    /** False while the text is blank or still the legacy placeholder. */
    val hasUploadableText: Boolean
}

enum class CaptureSource { /* existing */ LAUNCHER_ICON, DRIVING_MODE }

data class AppSettings(
    /* existing fields */
    val autoStopOnSilenceEnabled: Boolean = true,
    val silenceTimeoutSeconds: Int = 4,          // 2..10
    val captureSoundCuesEnabled: Boolean = true,
    val diagnosticFullDetailEnabled: Boolean = false
)
```

```kotlin
// :core:platform
sealed interface VoiceCaptureEvent {
    /* ListeningStarted, PartialTranscription, Completed, Error stay as they are */
    data class AudioLevel(val normalizedLevel: Float, val elapsedMillis: Long) : VoiceCaptureEvent
}

interface VoiceCaptureEngine {
    fun startCaptureSession(noteId: String): Flow<VoiceCaptureEvent>
    suspend fun stopCaptureSession()      // finalise the file, emit Completed
    suspend fun cancelCaptureSession()    // stop and delete the partial file
    suspend fun deleteAudioFile(audioFilePath: String): Boolean
}

sealed interface TranscriptionResult {
    data class Success(val text: String) : TranscriptionResult
    data object NoSpeech : TranscriptionResult
    data class Failed(val reason: String, val isRetryable: Boolean) : TranscriptionResult
}
interface SpeechTranscriber {
    suspend fun transcribeAudioFile(audioFilePath: String): TranscriptionResult
}
fun interface TranscriptionScheduler { fun enqueue(noteId: String) }

data class CapturePermissionStatus(
    val microphoneGranted: Boolean,
    val locationGranted: Boolean,
    val notificationsGranted: Boolean
)
interface CapturePermissionController {
    val status: StateFlow<CapturePermissionStatus>
    suspend fun requestCapturePermissions(): CapturePermissionStatus
    fun openAppPermissionSettings()
}

enum class LogLevel { DEBUG, INFO, WARN, ERROR }
data class LogEntry(val timestamp: Instant, val level: LogLevel, val tag: String, val message: String)
interface DiagnosticLogSink { fun write(entry: LogEntry) }
object AppLog {
    fun install(sink: DiagnosticLogSink)
    fun info(tag: String, message: String)
    fun warn(tag: String, message: String, error: Throwable? = null)
    fun error(tag: String, message: String, error: Throwable? = null)
}
interface DiagnosticLogStore : DiagnosticLogSink {
    suspend fun readRecentEntries(maxEntries: Int = 500): List<LogEntry>
    suspend fun exportToFile(): String    // absolute path of the export file
    suspend fun clear()
}
```

`PlatformServices` gains `speechTranscriber`, `capturePermissionController` and `diagnosticLogStore`.

```kotlin
// :feature:capture
enum class CaptureEndReason { USER_STOPPED, SILENCE_DETECTED, NO_SPEECH_TIMEOUT, MAX_DURATION_REACHED }

class SilenceEndpointDetector(
    silenceTimeoutMillis: Long?,          // null = stop-on-silence off
    noSpeechTimeoutMillis: Long = 10_000,
    maxDurationMillis: Long = 120_000
) {
    /** Tracks an adaptive noise floor. Returns a reason once the recording should end. */
    fun onAudioLevel(normalizedLevel: Float, elapsedMillis: Long): CaptureEndReason?
}

class TranscribeStagedNotesUseCase(repository, speechTranscriber, clock) {
    suspend fun transcribeNote(noteId: String): TranscriptionStatus
    suspend fun transcribeAllPending(): Int
}
```

```kotlin
// :core:database
interface VoiceNoteRepository {
    /* existing */
    suspend fun getNotesByTranscriptionStatus(status: TranscriptionStatus): List<VoiceNote>
    suspend fun applyTranscriptionResult(
        noteId: String, rawTranscription: String, status: TranscriptionStatus, updatedAt: Instant
    )   // fills editedText and hashtags only when editedText is still blank
}
// MIGRATION_1_2:
// ALTER TABLE voice_notes ADD COLUMN transcriptionStatus TEXT NOT NULL DEFAULT 'COMPLETED'
```

```kotlin
// :composeApp
sealed interface AppDestination {
    data object Record; data object StagedNotesList; data object Settings      // tabs
    data class NoteReviewDetail(val noteId: String)
    data object OsmAccount; data object Diagnostics; data object DrivingMode
}
```

`AppDestination.VoiceCaptureOverlay` is removed. The Record tab hosts recording.

### File Structure

```
androidApp/src/main/
  AndroidManifest.xml                               (modified)
  kotlin/.../android/
    OsmVoiceNotesApplication.kt                     (new)
    AndroidAppGraph.kt                              (new)
    MainActivity.kt, VoiceCaptureActivity.kt        (modified)
    intent/VoiceCaptureIntentParser.kt              (modified)
    sync/NoteUploadWorker.kt                        (modified)
    permission/ActivityCapturePermissionController.kt (new)
    diagnostics/DiagnosticLogSharing.kt             (new)
    shortcut/AppShortcutPublisher.kt                (new)
  res/xml/shortcuts.xml                             (deleted)
  res/xml/diagnostics_file_paths.xml                (new)
  res/drawable/, res/mipmap-anydpi-v26/             (new launcher icons)
  res/values/strings.xml                            (modified)
core/model/      VoiceNote.kt, NoteStatusAndSource.kt, OsmModels.kt        (modified)
core/database/   AppDatabase.kt, VoiceNoteEntity.kt, VoiceNoteDao.kt,
                 VoiceNoteRepository.kt                                    (modified)
                 Migrations.kt, schemas/.../2.json                         (new)
core/platform/   PlatformContracts.kt, PlatformServices.kt,
                 PlatformServices.android.kt, PlatformServices.ios.kt      (modified)
                 commonMain/.../AppLog.kt, LogRedaction.kt                 (new)
                 androidMain/.../FileDiagnosticLogStore.kt,
                   AndroidAudioFileSpeechTranscriber.kt, M4aPcmDecoder.kt  (new)
core/network/    KtorOsmClients.kt                                         (modified)
core/testing/    PlatformAndApiFakes.kt                                    (modified)
core/ui/         ThemeAndComponents.kt                                     (modified)
                 OsmIcons.kt                                               (new)
feature/capture/ CaptureVoiceNoteUseCase.kt, VoiceCaptureViewModel.kt,
                 VoiceCaptureOverlayScreen.kt                              (modified)
                 SilenceEndpointDetector.kt, TranscribeStagedNotesUseCase.kt,
                 RecordScreen.kt, DrivingModeScreen.kt                     (new)
feature/review/  ReviewScreens.kt, ReviewViewModels.kt,
                 SyncApprovedNotesUseCase.kt                               (modified)
feature/settings/ SettingsScreen.kt, SettingsViewModel.kt                  (modified)
                 DiagnosticsScreen.kt, DiagnosticsViewModel.kt             (new)
feature/auth/    OsmAccountScreen.kt                                       (modified)
feature/map/     OsmMapView.android.kt, OsmMapContracts.kt                 (modified)
composeApp/      App.kt, di/AppModule.kt                                   (modified)
                 AppNavigator.kt, PlatformBackHandler.kt (+ android, ios)  (new)
documentation/   diagnostics-and-log-export.md, driving-mode.md,
                 gemini-appfunctions-followup.md                           (new)
                 voice-capture.md, voice-capture-and-assistant.md,
                 user-guide-review-and-upload.md, architecture.md          (modified)
FEATURES.md, README.md                                                     (modified)
```

All edits to existing files are patches. No existing file is regenerated.

### Architecture Diagram

```mermaid
graph LR
  UI[Record tab, Driving mode, Quick sheet] --> VM[VoiceCaptureViewModel]
  VM --> Perm[CapturePermissionController]
  VM --> UC[CaptureVoiceNoteUseCase]
  UC --> Eng[VoiceCaptureEngine]
  Eng -->|AudioLevel| Det[SilenceEndpointDetector]
  Det -->|end reason| UC
  UC -->|PENDING note| Repo[VoiceNoteRepository]
  UC --> Sch[TranscriptionScheduler]
  Sch --> TU[TranscribeStagedNotesUseCase]
  TU --> ST[SpeechTranscriber]
  ST -->|PCM pipe| SR[SpeechRecognizer]
  TU --> Repo
  Repo --> Notes[Notes tab and Review]
  UC -.-> Log[AppLog]
  ST -.-> Log
  Log --> Store[DiagnosticLogStore]
  Store --> Diag[Diagnostics screen]
```

Solid lines are the capture and transcription flow. Dotted lines are logging; every component logs, and only two are drawn.

### Risks

- **The recognizer may ignore app-supplied audio or segmented mode.** Google's reference says both extras "may have no effect" depending on the recognizer. The continuation loop covers early returns. If the Pixel recognizer ignores the audio source altogether, notes stay audio-only and the log will show it. That would reopen the pipeline choice.
- **The on-device language pack may be missing.** The transcriber reports it, and the review screen says so.
- **Level-based silence detection is crude.** Road noise or a radio can hide the end of speech. The 2-minute cap and tap-to-stop bound the damage. The log records the noise floor and threshold, so the values can be tuned from your exports.
- **Database migration.** A migration test covers version 1 to 2. You approved removing `fallbackToDestructiveMigration` (step 3), so a missed migration fails loudly instead of deleting notes.
- **Gemini label matching is unverified.** I cannot test whether Gemini resolves "Record Note" to the second icon. It may confuse it with the Pixel Recorder app.
- **The AppFunctions figures in the follow-up document are as read from Google's pages in this session.** They must be rechecked before that work starts.
- **Compose test dependencies.** The semantics tests need `ui-test-junit4` and `ui-test-manifest` added to `androidApp`. You approved this change.
- **Build toolchain.** This planning container has no JDK or Android SDK on the path. The implementing session must confirm it can run `./gradlew testDebugUnitTest` before stage 1.
- **Map camera feedback.** State updates must not fight an active pan gesture. The `update` block moves the camera only when the state differs from the current target and no gesture is in progress.

# Testing

### Validation Approach

- Unit tests run with `./gradlew testDebugUnitTest`, the same command CI uses. They use the fakes in `:core:testing` and Ktor `MockEngine`. Nothing contacts OpenStreetMap.
- `./gradlew :androidApp:assembleDebug` must succeed after every stage.
- Each stage adds its tests and runs the full suite before it is called done.
- Several behaviours exist only on a real phone. The agent cannot verify them. They are listed under "Checks on your Pixel 8a", and the log export from stage 1 is how failures come back here.

### Test Changes

**New fakes in `:core:testing`**: `FakeSpeechTranscriber`, `FakeTranscriptionScheduler`, `FakeCapturePermissionController`, `RecordingDiagnosticLogStore`. `FakeVoiceCaptureEngine` and `InMemoryVoiceNoteRepository` gain the new members.

| Area | Tests |
|---|---|
| Logging | `AppLog` forwards to the installed sink. `LogRedaction` hides text and rounds coordinates by default, and shows both in full-detail mode. Tokens never appear. The Ktor plugin logs method, path and status without query or headers (MockEngine). |
| Log store | Rolling at the size limit; export header contents; clear. Robolectric, in `androidApp`. |
| Permissions | Microphone denied: no capture starts and the state shows the card. Location denied: the capture runs and the note has no GPS. |
| Endpoint detector | Silence after speech; no-speech timeout; maximum length; stop-on-silence off; a steady noise floor does not count as speech. |
| Capture use case | Stops on each end reason. Stages `PENDING` with empty text and enqueues transcription. Text from the engine still stages `COMPLETED`. Cancel deletes the audio file. |
| Transcription | Success fills text and hashtags. No speech and failure set their statuses. Hand-typed text is kept. A missing audio file or discarded note is skipped. Two notes run one after the other. |
| Database | Migration 1 to 2 keeps existing rows and defaults the status. Placeholder rows become `FAILED` with empty text. |
| Upload | A note without text is refused. Existing upload, discard and audio-deletion tests still pass, with one added for a note uploaded while `PENDING`. |
| Intent parsing | `ACTION_MAIN` gives `LAUNCHER_ICON`. The existing cases are unchanged. |
| Manifest | The alias exists with a launcher filter. No `actions.intent` capability remains. Robolectric. |
| Navigation | Tab switches, push and pop, back at the root, notification deep link while open. |
| Driving mode | Ready, recording, saved and back to ready. A tap during "saved" starts a new note. Back while recording stops and saves. |
| Semantics | Record, quick sheet and driving screens: every clickable node has a content description and meets 48 dp or 64 dp. Review keeps the four "Move Pin" buttons. Robolectric Compose. |
| Docs guard | `CiWorkflowAndReadmeVerificationTest` still passes after the README edits. |

**Existing tests to patch**

- `VoiceCapturePipelineTest`: the audio-only case now expects empty text and a transcription status instead of the placeholder string.
- `EndToEndVoiceNoteWorkflowTest`: add a record, transcribe, review, upload flow, ending with the audio file deleted.
- `NoteReviewAndSyncTest` and `SettingsViewModelTest`: new fields and guards.

### Key Scenarios

1. Record 20 seconds with pauses shorter than the timeout. One note, full length, status `PENDING` then `COMPLETED`.
2. Stop speaking. The recording ends after the configured silence.
3. Three notes in a row in driving mode. Three notes staged, transcribed in order.
4. Kill the app during transcription. The next launch finishes it.
5. Deny the microphone. The card appears, and "Open app permissions" is offered.
6. Export the log after a failure. The file holds the error code and no tokens.

### Edge Cases

- Recording shorter than 1 second: aborted, audio deleted.
- Tap stop during the start tone.
- Rotate the phone during a quick capture: no second recording starts.
- Discard a note while it is transcribing.
- A device below Android 13: the note stays audio-only, with a clear message.
- Upgrade from the installed version with staged notes present: none are lost.

### Checks on your Pixel 8a

I will give you a short checklist after each stage. The full set:

- The permission dialogs appear on first record.
- A recording runs past 5 seconds and ends on silence.
- Transcription from the file returns the whole note, not just the first phrase.
- "Hey Google, open Record Note" starts a recording.
- Both launcher icons and both long-press shortcuts work in the debug build.
- The map shows tiles, pans, and keeps the pin in the centre.
- Light and dark themes are readable, and nothing sits under the system bars.
- Driving mode keeps the screen on and the tones are audible.
- "Share log" and "Save" produce a file you can attach here.

# Delivery Steps

### ✓ Step 1: Add the app-wide object graph and diagnostic logging with export
The app has one shared object graph, writes a redacted diagnostic log, captures crashes, and can show and export the log from Settings.

- Confirm the toolchain first: `./gradlew testDebugUnitTest` must run in the implementing environment.
- Add `OsmVoiceNotesApplication` and `AndroidAppGraph`; register the application in `AndroidManifest.xml`.
- Change `MainActivity`, `VoiceCaptureActivity` and `NoteUploadWorker` to read the repository, `PlatformServices` and `AppContainer` from the graph.
- Add `AppLog`, `LogEntry`, `DiagnosticLogSink`, `DiagnosticLogStore` and `LogRedaction` to `:core:platform`.
- Add `FileDiagnosticLogStore` (rolling files in `filesDir/diagnostics/`, Logcat mirror) and the uncaught-exception handler.
- Add `AppSettings.diagnosticFullDetailEnabled` and its `SettingsViewModel` setter.
- Log the existing silent failures in `PlatformServices.android.kt`, the OAuth flow, uploads, and capture intents. Never log tokens, codes or headers.
- Add the request-logging plugin to `createOsmHttpClient` in `KtorOsmClients.kt`.
- Add `DiagnosticsScreen` and `DiagnosticsViewModel` to `:feature:settings`, reached from a new row in the current Settings screen.
- Add the `FileProvider`, `diagnostics_file_paths.xml`, and the share and save actions in `MainActivity`.
- Add `RecordingDiagnosticLogStore` to `:core:testing`.
- Tests: facade, redaction, HTTP plugin with MockEngine, log store rolling and export, view model.
- Write `documentation/diagnostics-and-log-export.md`; add the feature to `FEATURES.md`.

### ✓ Step 2: Request permissions and make recording run until tap or silence
Recording asks for its permissions and continues until the user taps stop, stops speaking, or reaches the maximum length.

- Add `CapturePermissionStatus` and `CapturePermissionController` to `PlatformContracts.kt`, and expose the controller on `PlatformServices` (Android, plus an iOS stub).
- Add `ActivityCapturePermissionController` in `:androidApp` and attach it in both activities.
- Call it from `VoiceCaptureViewModel.handleCaptureLaunch`; add the permission state to `VoiceCaptureUiState`.
- Add `VoiceCaptureEvent.AudioLevel` and `VoiceCaptureEngine.cancelCaptureSession()`.
- Patch `AndroidVoiceCaptureEngine`: remove `SpeechRecognizer`, record 16 kHz mono AAC, poll `getMaxAmplitude()`, log start failures, delete the partial file on cancel.
- Add `SilenceEndpointDetector` and `CaptureEndReason` to `:feature:capture`.
- Patch `CaptureVoiceNoteUseCase` to drive the detector, forward a `Recording` progress value, and add `cancelInteractiveCapture()`.
- Add `autoStopOnSilenceEnabled`, `silenceTimeoutSeconds` and `captureSoundCuesEnabled` to `AppSettings`, with setters and rows in the current Settings screen.
- Play the start and stop tones from `AndroidHapticFeedbackController`.
- Patch the current `VoiceCaptureOverlayScreen` to show the timer, the level meter, the permission card and "Cancel and discard".
- Stop and save when the capture screen leaves the foreground; guard `VoiceCaptureActivity` against restarting capture on rotation.
- Update `FakeVoiceCaptureEngine`; add `FakeCapturePermissionController`.
- Tests: detector, permission branches, each end reason, cancel deletes audio.
- Update `documentation/voice-capture.md` and `FEATURES.md` (F-005, F-006).

### ✓ Step 3: Transcribe saved audio in the background
Each recorded note is staged at once as "Transcribing…" and receives its text from a background queue that reads the saved audio file.

- Add `TranscriptionStatus`, `VoiceNote.transcriptionStatus` and `VoiceNote.hasUploadableText` to `:core:model`.
- Add the column to `VoiceNoteEntity`, bump `AppDatabase` to version 2, add `MIGRATION_1_2` in `Migrations.kt`, and export schema `2.json`.
- Remove `fallbackToDestructiveMigration` from `AppDatabase.buildDatabase` (approved).
- Add `getNotesByTranscriptionStatus` and `applyTranscriptionResult` to `VoiceNoteDao`, `VoiceNoteRepository` and `InMemoryVoiceNoteRepository`.
- Add `SpeechTranscriber`, `TranscriptionResult` and `TranscriptionScheduler` to `PlatformContracts.kt`.
- Add `M4aPcmDecoder` and `AndroidAudioFileSpeechTranscriber`: on-device recognizer preferred, PCM pipe through `EXTRA_AUDIO_SOURCE`, segmented session, continuation loop, watchdog, every callback logged.
- Add `TranscribeStagedNotesUseCase` to `:feature:capture`; wire the scheduler and a launch-time `transcribeAllPending()` in `AndroidAppGraph`.
- Patch `CaptureVoiceNoteUseCase` to stage `PENDING` notes with empty text and enqueue them.
- Add the text guard to `SyncApprovedNotesUseCase.syncSingleNote`, and disable Upload in `NoteReviewViewModel` when it applies.
- Show the status on `StagedNoteCard` and add "Transcribe again" to the review screen.
- Give the staged-note notification a sensible text when the note has none.
- Add `FakeSpeechTranscriber` and `FakeTranscriptionScheduler`.
- Tests: migration, repository, use case, upload guard, an end-to-end record, transcribe, upload flow that ends with the `.m4a` deleted.
- Patch `VoiceCapturePipelineTest` for the new audio-only expectation.
- Update `documentation/voice-capture.md`, `documentation/architecture.md` and `FEATURES.md`.
- Pause here and ask for a test on the Pixel 8a before step 4, because only a real device shows whether the recognizer accepts the saved audio.

### ✓ Step 4: Add the Record Note launcher icon and replace the App Actions declarations
A second launcher icon starts a recording immediately, shortcuts work in debug and release builds, and nothing in the app or docs claims an Assistant integration that does not exist.

- Add `RecordNoteLauncherAlias` to `AndroidManifest.xml`, targeting `VoiceCaptureActivity`, with its own label and icon.
- Add adaptive launcher icons for both entries, and set `android:icon` on the application.
- Delete `res/xml/shortcuts.xml` and its `meta-data`; add `AppShortcutPublisher`, which publishes "Record note" and "Driving mode" with `ShortcutManagerCompat` at application start.
- Add `CaptureSource.LAUNCHER_ICON` and `CaptureSource.DRIVING_MODE`; map `ACTION_MAIN` in `VoiceCaptureIntentParser`.
- Remove the "OK Google, capture…" text from `ReviewScreens.kt`.
- Rewrite the Assistant sections of `README.md`, `documentation/voice-capture.md` and `documentation/voice-capture-and-assistant.md` around "Hey Google, open Record Note". Keep the strings `CiWorkflowAndReadmeVerificationTest` requires.
- Write `documentation/gemini-appfunctions-followup.md`: preview access, Play testing track, toolchain upgrade, and a note to recheck Google's current requirements.
- Tests: intent parser cases, a Robolectric manifest check for the alias and the removed capabilities.
- Update `FEATURES.md` (F-007).

### ✓ Step 5: Apply the Material 3 theme and the tabbed navigation shell
The app follows the system light or dark setting, stays clear of the system bars, and is organised as Record, Notes and Settings tabs with working back navigation.

- Read the approved Canvas mockup in full first, as described in the UI Design tab. Stop and ask if it cannot be read.
- Add the approved Compose test dependencies to `androidApp`.
- Patch `ThemeAndComponents.kt`: full light and dark schemes, shapes, extra colour roles, `isSystemInDarkTheme()` default, background `Surface`.
- Add `OsmIcons.kt`; add the environment chip; make `GpsConfidenceBadge` and `OsmAttributionFooter` use theme roles, with the footer a tappable link.
- Call `enableEdgeToEdge()` in both activities and remove the forced `darkTheme` arguments.
- Add `AppNavigator` and `PlatformBackHandler`; patch `App.kt` to a `Scaffold` with a `NavigationBar` and the new destinations.
- Handle `onNewIntent` in `MainActivity`, so a notification tap opens its note.
- Add `RecordScreen` to `:feature:capture`, sharing a recording panel with the restyled quick capture sheet.
- Restyle `StagedNotesListScreen` with tabs and the new cards; remove its header buttons and capture button.
- Restyle `SettingsScreen` as a grouped list, `DiagnosticsScreen`, and `OsmAccountScreen`.
- Tests: navigator, Robolectric Compose semantics and touch-target checks for the Record screen and quick sheet.
- Update `documentation/user-guide-review-and-upload.md` and `FEATURES.md` (F-011, F-014).

### ✓ Step 6: Rebuild the note review screen and fix the map
The review screen shows a working map that pans under a centred pin, with the redesigned layout and a pinned Discard and Upload bar.

- Patch `OsmMapView.android.kt`: forward lifecycle events to `MapView`, remove the drag overlay, report the camera target on idle through `onPinDragged`, size the accuracy circle from metres per pixel, and log style or tile failures.
- Send `OsmEnvironment.OSM_USER_AGENT` from the map's HTTP client.
- Guard the `update` block so that state changes do not fight an active gesture.
- Update the `OsmMapView` contract comment in `OsmMapContracts.kt`, and keep the iOS stub compiling.
- Patch `NoteReviewDetailScreen`: top bar with back, fixed map above a scrolling area, 3×3 nudge pad with the existing "Move Pin" descriptions, audio player, text field, collapsible tag suggestions, bottom action bar.
- Build the layout from the "Note review" screen of the Canvas mockup.
- Keep every existing callback and view-model behaviour of the review screen.
- Tests: Robolectric Compose check for the four nudge buttons and the action bar; existing review tests still pass, including audio deletion on upload and discard.
- Update `documentation/user-guide-review-and-upload.md` and `FEATURES.md` (F-010, F-011).

###   Step 7: Add driving mode
A driving mode offers a near-full-screen target to start and stop notes, a small exit button, and keeps the screen on.

- Add `DrivingModeScreen` to `:feature:capture` with the ready, recording and saved states from the Canvas mockup.
- Add the driving-mode state to `VoiceCaptureViewModel`: session note count, the 2-second saved confirmation, a tap during it starting the next note.
- Record with `CaptureSource.DRIVING_MODE`.
- Wire `AppDestination.DrivingMode` in `App.kt` without the bottom bar; back exits when idle and stops and saves while recording.
- Add `onKeepScreenOnChanged` to `App()`, and set `FLAG_KEEP_SCREEN_ON` from `MainActivity`.
- Open driving mode from the Record tab button and from the "Driving mode" shortcut intent.
- Tests: state machine, back handling, Robolectric Compose check for 64 dp targets and content descriptions.
- Write `documentation/driving-mode.md`; update `README.md` and `FEATURES.md`.
- Check every `FEATURES.md` entry against the code, run the full test suite and `:androidApp:assembleDebug`.
- Write the summary report to `.junie/reports/summary_<date>_<time>.md`, and give you the full Pixel 8a checklist.

#### Resuming this plan

**Mockup.** A copy is in the repository: `.junie/plans/fix-recording-logs-and-redesign-ui-mockup.html`. Read its "Driving mode" screens (ready, recording, saved). Use this copy if the Canvas of the planning session cannot be read.

**Already in place for step 7**

- `CaptureSource.DRIVING_MODE`.
- `AppDestination.DrivingMode` and `AppNavigator.openDrivingMode()`. It is not a tab, so there is no bottom bar, and back already leaves it.
- The "Driving mode" long-press shortcut (`AppShortcutPublisher`) and its routing (`ScreenRequestRouter`).
- The Driving mode button on the Record tab (`RecordScreen.onDrivingModeClick`).
- Start and stop tones, vibration, and their Settings switch.

**Temporary pieces to replace**

- `DrivingModeComingSoonScreen` in `:feature:capture` is a "Coming soon" placeholder, added at the user's request. Delete it with its test in `CaptureScreenSemanticsTest`.
- In `App.kt`, the effect that stops and saves on leaving a screen treats driving mode as "leaving". Change its condition back to `destination != AppDestination.Record && destination != AppDestination.DrivingMode`, or driving mode will stop its own recordings.
- Remove the "coming soon" wording from `AGENTS.md`, `FEATURES.md` (F-007, F-021), `documentation/user-guide-review-and-upload.md` and `documentation/voice-capture.md`.

**Still missing**

- The driving mode screen and its view model state.
- `onKeepScreenOnChanged` on `App()` and `FLAG_KEEP_SCREEN_ON` in `MainActivity`.
- Back while recording must stop and save.
- Tests, `documentation/driving-mode.md`, `README.md`.

**Build environment.** JDK 21 and the Android SDK (`/opt/android-sdk`) were installed by hand and may be missing in a new workspace. `.junie/investigations/` holds the environment scripts, and `.junie/reports/summary_2026-12-22_23-10.md` has details. The user wants this to be part of the environment in future; no setup script has been added yet.

```
ANDROID_HOME=/opt/android-sdk ./gradlew testDebugUnitTest :androidApp:assembleDebug
```

Baseline when work stopped: 202 tests passed and the debug APK built.

**Not yet checked on a phone.** Steps 4–6 (launcher icons, shortcuts, theme and tabs, review screen, map) have automated tests only.

###   Step 8: Require the release signing key and document it
The release workflow fails when a signing secret is missing, and the repository says so. This is a follow-up that does not depend on step 7.

- Patch the keystore step in `.github/workflows/release-apk.yml`: check all four `ANDROID_KEY*` secrets, report the missing names without values, and exit with an error before the tests and the build.
- Rename that step, which currently calls the keystore "Optional".
- Keep the debug-key fallback in `androidApp/build.gradle.kts` for local builds, and update its comment to say that the release workflow requires the key.
- Leave `.github/workflows/pr-build-and-test.yml` without the release key.
- Update `documentation/ci-cd-and-releases.md`:
  - The release workflow does not run to completion without the four secrets.
  - How to create the key with `keytool`, encode it with `base64`, and add the secrets.
  - Back up the keystore and password; never commit the file. Losing them means installed copies cannot be updated.
  - The release and debug apps install side by side with separate notes, and debug APKs built on GitHub generally cannot update one another.
- Correct any statement in `README.md` or elsewhere that says a release builds without the secrets, and update `FEATURES.md` if it describes release signing.
- Test: extend `CiWorkflowAndReadmeVerificationTest` to assert that the release workflow fails on missing signing secrets and that the documentation names all four.
- Run the full test suite and write the summary report to `.junie/reports/`.