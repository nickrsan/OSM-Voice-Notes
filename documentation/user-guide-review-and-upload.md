# User & Developer Guide — Staged Note Review, Map Refinement, and Offline Upload

### End-User Guide: Reviewing, Refining, and Uploading OpenStreetMap Voice Notes

#### 0. Finding your way around
The app follows your phone's light or dark setting. Three tabs sit at the bottom:
- **Record**: the home screen. Tap the large button to record a note. **Driving mode** is coming soon.
- **Notes**: your staged, queued and uploaded notes.
- **Settings**: your OpenStreetMap account, Sandbox or Production, recording options, map and tag suggestions, and **Diagnostics**.

The chip at the top right shows **Sandbox**, or a red **Production – live** when uploads go to the public map. The system back gesture goes back one screen, and leaves the app from the Record tab. Tapping a note notification opens that note.

#### 1. Notes list (`StagedNotesListScreen`)
- Open the **Notes** tab to see three lists, each with its number of notes:
  - **To review**: Notes captured in the field awaiting your verification.
  - **Queued**: Notes you have approved that are queued for automatic upload once your device is online.
  - **Uploaded**: Completed notes with their permanent OpenStreetMap Note ID (`#ID`).
- Each card shows the GPS accuracy, when the note was recorded and how long it is, and the text, or why there is none yet.
- **GPS Confidence Badges**:
  - **Green (`<= 10m`)**: High GPS confidence.
  - **Amber (`10–35m`)**: Moderate GPS confidence.
  - **Red (`> 35m` or Missing)**: Weak or missing GPS signal — check and adjust the pin on the map before approving.

#### 2. Interactive Map Refinement & Accessible Pin Controls (`NoteReviewDetailScreen`)
Tap a note to review it. The map stays at the top of the screen while the rest scrolls, and **Discard** and **Upload** stay at the bottom.
- **Move the map under the pin**: The red pin stays in the centre of the map. Slide the map with one finger until the pin's tip is on the exact building, crosswalk, or trail feature you observed. Pinch to zoom; the pin stays where it is. North is always up.
- **GPS accuracy circle**: The shaded circle shows where the phone thought you were and how sure it was. The badge at the top right shows the same accuracy in metres.
- **Accessible 5-Meter Cardinal Pin Nudges**: The pad of arrow buttons below the map moves the pin 5 meters north, south, east or west without any map gesture.
- **Reset**: Once the pin has moved, tap **Reset** in the middle of the pad to return it to the captured GPS position. The text beside the pad shows how far the pin has moved and its coordinates.
- **No GPS fix**: The map opens zoomed out to the whole world. Zoom in and place the pin yourself; the note cannot be uploaded until you do.
- The link **© OpenStreetMap contributors** on the map opens the OpenStreetMap copyright page.

#### 3. Audio Verification & Duplicate Prevention
- **Original Audio Playback (`.m4a`)**: Tap the play button and use the scrub slider to listen back to recordings made in windy or noisy outdoor environments while editing the note text.
- **Nearby Open OSM Notes Check**: The app automatically queries OpenStreetMap within 150 meters. Open notes nearby appear as chips on the map and in the **Nearby open notes** section below the note text (titled **Tag suggestions** when tag suggestions are switched on). Tap the section to open it, then **Comment on #ID** to add your text to that note instead of creating a duplicate. The section is closed at first and its header says how many notes and tag matches it holds.

#### 4. Offline Queue & Automatic Audio Cleanup
- Tap **Upload** (or **Comment on #ID** when you chose an existing note). The button is unavailable while the note has no text or no position.
- Tap **Discard** to delete the note and its recording.
- If you are online, the note uploads immediately and the local `.m4a` audio file is automatically deleted from your device (unless overridden in **Settings**).
- If you are offline, the note moves to **Queued** (`QUEUED_FOR_UPLOAD`) and `NoteUploadWorker` (`WorkManager`) uploads it automatically once network connectivity returns.

---

### Developer Guide: `:feature:review`, `:feature:map`, & `:feature:settings`

- Navigation (`:composeApp`): `AppNavigator` holds the back stack with the Record tab at the bottom. The platform owns it, saves it with `save()` / `restore()`, and calls `openNote(noteId)` for notification taps. `PlatformBackHandler` connects it to the system back gesture.
- Screens use `OsmScreen` (top bar, system bar and keyboard insets) and Material 3 colour roles from `OsmVoiceNotesTheme` only. Red (`error`) is for recording, destructive actions and Production. Icons are local vectors in `OsmIcons`.

- `SyncApprovedNotesUseCase`:
  - `syncSingleNote(noteId, isOnline)`: Handles single-note upload or comment submission, classifies HTTP 401 (`RequiresAuthentication`) vs. HTTP 429/5xx (`RetriableFailure`), invokes `VoiceCaptureEngine.deleteAudioFile(...)` on HTTP 200 success, and schedules `BackgroundSyncScheduler.enqueuePendingUploads()` when offline or retriable.
  - `syncAllQueuedNotes(isOnline)`: Batch-processes all `QUEUED_FOR_UPLOAD` notes from `NoteUploadWorker`.
- `OsmMapView` (`:feature:map`): the pin is fixed at the centre and the map pans under it. `onPinDragged(latitude, longitude)` reports the camera target each time a user gesture ends; it is not called for camera moves the app makes itself. `PinCameraSync` decides when a state change may move the camera, so that nudges and resets move the map but never interrupt a gesture. `zoomLevel` sets the initial zoom only. On Android the `MapView` follows the screen's lifecycle (`MapViewLifecycle`), and `OsmTileRequestInterceptor` sends the required `User-Agent` on tile requests and logs failures without tile addresses.
- `NoteReviewDetailScreen` takes an optional `mapContent` slot, which UI tests replace because the native map library cannot load under Robolectric.
- `NoteReviewViewModel`:
  - Exposes `uiState: StateFlow<NoteReviewDetailUiState>` and actions `loadNote`, `onPinDragged`, `nudgePin`, `resetPinToOriginalGps`, `onEditedTextChanged`, `selectTargetExistingOsmNote`, `toggleAudioPlayback`, `seekAudio`, `approveAndUpload`, and `discardNote`.
