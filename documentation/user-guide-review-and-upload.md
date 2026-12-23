# User & Developer Guide — Staged Note Review, Map Refinement, and Offline Upload

### End-User Guide: Reviewing, Refining, and Uploading OpenStreetMap Voice Notes

#### 1. Staged Notes Queue (`StagedNotesListScreen`)
- Open **OSM Voice Notes** to see three filter tabs:
  - **Needs Review**: Notes captured in the field awaiting your verification.
  - **Upload Queue**: Notes you have approved that are queued for automatic upload once your device is online.
  - **Uploaded**: Completed notes with their permanent OpenStreetMap Note ID (`#ID`).
- **GPS Confidence Badges**:
  - **Green (`<= 10m`)**: High GPS confidence.
  - **Amber (`10–35m`)**: Moderate GPS confidence.
  - **Red (`> 35m` or Missing)**: Weak or missing GPS signal — check and adjust the pin on the map before approving.

#### 2. Interactive Map Refinement & Accessible Pin Controls (`NoteReviewDetailScreen`)
- **Draggable Map Pin**: Drag the red marker on the interactive OpenStreetMap view to place the note on the exact building, crosswalk, or trail feature you observed.
- **Accessible 5-Meter Cardinal Pin Nudges**: Tap **N 5m**, **S 5m**, **E 5m**, or **W 5m** to shift the pin by 5 meters in any cardinal direction without needing touch-drag gestures.
- **Reset Pin to Original GPS**: If you move the pin (`Offset >= 1m`), tap **Reset Pin to Original GPS Coordinates** at any time to restore the original locked capture location.

#### 3. Audio Verification & Duplicate Prevention
- **Original Audio Playback (`.m4a`)**: Tap **Play Original Audio (.m4a)** and use the scrub slider to listen back to recordings made in windy or noisy outdoor environments while editing the transcribed text.
- **Nearby Open OSM Notes Check**: The app automatically queries OpenStreetMap within 150 meters. If an open note already exists nearby, an amber warning banner lets you choose **Comment on #ID** instead of creating a duplicate note.

#### 4. Offline Queue & Automatic Audio Cleanup
- Tap **Approve & Upload New OSM Note** (or **Approve & Add Comment to OSM Note #ID**).
- If you are online, the note uploads immediately and the local `.m4a` audio file is automatically deleted from your device (unless overridden in **Settings**).
- If you are offline, the note enters the **Upload Queue** (`QUEUED_FOR_UPLOAD`) and `NoteUploadWorker` (`WorkManager`) uploads it automatically once network connectivity returns.

---

### Developer Guide: `:feature:review`, `:feature:map`, & `:feature:settings`

- `SyncApprovedNotesUseCase`:
  - `syncSingleNote(noteId, isOnline)`: Handles single-note upload or comment submission, classifies HTTP 401 (`RequiresAuthentication`) vs. HTTP 429/5xx (`RetriableFailure`), invokes `VoiceCaptureEngine.deleteAudioFile(...)` on HTTP 200 success, and schedules `BackgroundSyncScheduler.enqueuePendingUploads()` when offline or retriable.
  - `syncAllQueuedNotes(isOnline)`: Batch-processes all `QUEUED_FOR_UPLOAD` notes from `NoteUploadWorker`.
- `NoteReviewViewModel`:
  - Exposes `uiState: StateFlow<NoteReviewDetailUiState>` and actions `loadNote`, `onPinDragged`, `nudgePin`, `resetPinToOriginalGps`, `onEditedTextChanged`, `selectTargetExistingOsmNote`, `toggleAudioPlayback`, `seekAudio`, `approveAndUpload`, and `discardNote`.
